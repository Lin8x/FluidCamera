#include "host.h"
#include "core.h"
#include "frameart.h"
#include "videoview.h"
#include <QtCore/QDir>
#include <QtCore/QFile>
#include <QtCore/QMimeData>
#include <QtCore/QStandardPaths>
#include <QtCore/QUuid>
#include <QtGui/QClipboard>
#include <QtGui/QFontDatabase>
#include <QtGui/QGuiApplication>
#include <QtGui/QIcon>
#include <QtGui/QImageReader>
#include <QtGui/QOpenGLContext>
#include <QtGui/QPainter>
#include <QtGui/QPalette>
#include <QtGui/QStyleHints>
#include <QtQml/QQmlApplicationEngine>
#include <QtQml/QQmlContext>
#include <QtQuick/QQuickWindow>
#ifdef Q_OS_WIN
#include <windows.h>
#endif
#ifdef FC_TESTING
#include <QtCore/QSocketNotifier>
#include <thread>
#include <QtQml/QQmlExpression>
#include <QtTest/QTest>
#include <QtTest/qtesttouch.h>
#endif

Host::Host(QObject *parent) : QObject(parent) {
#if QT_VERSION >= QT_VERSION_CHECK(6, 5, 0)
    connect(QGuiApplication::styleHints(), &QStyleHints::colorSchemeChanged, this, &Host::darkChanged);
#else
    connect(qGuiApp, &QGuiApplication::paletteChanged, this, &Host::darkChanged);
#endif
}
bool Host::canFloat() const { return QGuiApplication::platformName() == QLatin1String("xcb") || QGuiApplication::platformName() == QLatin1String("windows") || qEnvironmentVariableIsSet("FLUIDCAMERA_FLOAT"); }
bool Host::dark() const {
#if QT_VERSION >= QT_VERSION_CHECK(6, 5, 0)
    return QGuiApplication::styleHints()->colorScheme() == Qt::ColorScheme::Dark;
#else
    return QGuiApplication::palette().window().color().lightness() < 128;
#endif
}
bool Host::calm() const {
    // Plasma's animation speed (0 is off), or a plain wish through the environment.
    if (qEnvironmentVariableIsSet("FLUIDCAMERA_REDUCE_MOTION"))
        return true;
#ifdef Q_OS_WIN
    // Settings > Accessibility > Visual effects > Animation effects.
    BOOL on = TRUE;
    return SystemParametersInfoW(SPI_GETCLIENTAREAANIMATION, 0, &on, 0) && !on;
#else
    QFile f(QStandardPaths::locate(QStandardPaths::GenericConfigLocation, QStringLiteral("kdeglobals")));
    if (!f.fileName().isEmpty() && f.open(QIODevice::ReadOnly)) {
        for (const auto &l : f.readAll().split('\n'))
            if (l.startsWith("AnimationDurationFactor="))
                return l.mid(24).trimmed().toDouble() == 0;
    }
    return false;
#endif
}
void Host::copyText(const QString &t) const { QGuiApplication::clipboard()->setText(t); }
void Host::copyFile(const QString &path) const {
    auto *d = new QMimeData;
    d->setUrls({QUrl::fromLocalFile(path)});
    QImageReader r(path);
    r.setAutoTransform(true);
    if (const QImage i = r.read(); !i.isNull())
        d->setImageData(i);
    QGuiApplication::clipboard()->setMimeData(d);
}
QString Host::home() const { return QDir::homePath(); }
QString Host::frameFolder() const {
#ifdef Q_OS_WIN
    // The tests keep everything in a folder of their own.
    if (const QString h = qEnvironmentVariable("FLUIDCAMERA_HOME"); !h.isEmpty())
        return QDir::fromNativeSeparators(h) + QStringLiteral("/d/fluidcamera/frames");
#endif
    return QStandardPaths::writableLocation(QStandardPaths::GenericDataLocation) + QStringLiteral("/fluidcamera/frames");
}
void Host::removeFrame(const QString &path) const {
    if (QFileInfo(path).absolutePath() == frameFolder())
        QFile::remove(path);
}
QString Host::addFrame(const QUrl &png) const {
    const QString folder = frameFolder();
    const QImage i(png.toLocalFile());
    if (i.isNull() || !i.hasAlphaChannel() || qAlpha(i.pixel(i.width() / 2, i.height() / 2)) > 200)
        return {};
    QDir().mkpath(folder);
    const QString to = QDir(folder).filePath(QUuid::createUuid().toString(QUuid::Id128).left(12) + QStringLiteral(".png"));
    return i.save(to) ? to : QString();
}
QStringList Host::frames() const {
    QStringList l;
    for (const auto &f : QDir(frameFolder()).entryInfoList({QStringLiteral("*.png")}, QDir::Files, QDir::Time | QDir::Reversed))
        l << f.absoluteFilePath();
    return l;
}

extern "C" {
void fc_poke(int32_t view) { VideoView::poke(view); }

// Draws a photo frame at a photo's size. From any thread.
bool fc_draw_frame(const char *id, int32_t w, int32_t h, uint8_t *rgba) {
    QImage img(rgba, w, h, w * 4, QImage::Format_RGBA8888);
    img.fill(Qt::transparent);
    QPainter p(&img);
    FrameArt::draw(&p, QString::fromUtf8(id), QSizeF(w, h));
    return p.end();
}

int32_t fc_run(int argc, char **argv, const char *version) {
    QCoreApplication::setApplicationName(QStringLiteral("FluidCamera"));
    QCoreApplication::setApplicationVersion(QString::fromUtf8(version));
    QGuiApplication::setDesktopFileName(QStringLiteral("io.github.lin8x.fluidcamera"));
#ifdef Q_OS_WIN
    // Every Windows has this one; without a graphics card the processor draws.
    QQuickWindow::setGraphicsApi(QSGRendererInterface::Direct3D11);
    QGuiApplication app(argc, argv);
#else
    // One thread less, and the picture is drawn as soon as it is ready.
    QQuickWindow::setGraphicsApi(QSGRendererInterface::OpenGL);
    QGuiApplication app(argc, argv);
    {
        QOpenGLContext gl;
        if (!gl.create())
            QQuickWindow::setGraphicsApi(QSGRendererInterface::Software);
    }
#endif
    app.setWindowIcon(QIcon::fromTheme(QStringLiteral("io.github.lin8x.fluidcamera"), QIcon(QStringLiteral(":/fc/logo.svg"))));
    QFontDatabase::addApplicationFont(QStringLiteral(":/fc/icons.ttf"));
    qmlRegisterType<VideoView>("FluidCamera.Native", 1, 0, "VideoView");
    qmlRegisterType<FrameArt>("FluidCamera.Native", 1, 0, "FrameArt");
    qmlRegisterSingletonType<Host>("FluidCamera.Native", 1, 0, "Host", [](QQmlEngine *, QJSEngine *) -> QObject * { return new Host; });
    QQmlApplicationEngine engine;
    QObject::connect(&engine, &QQmlApplicationEngine::objectCreationFailed, &app, [] { QCoreApplication::exit(1); }, Qt::QueuedConnection);
    engine.addImportPath(QStringLiteral("qrc:/qt/qml"));
    engine.load(QUrl(QStringLiteral("qrc:/qt/qml/FluidCamera/qml/Main.qml")));
#ifdef FC_TESTING
    // Tests send lines of JavaScript, run in the window's own scope; the answer goes to standard output.
    const auto answer = [&](const char *line, int n) {
        auto *win = qobject_cast<QQuickWindow *>(engine.rootObjects().value(0));
        QString code = QString::fromUtf8(line, n).trimmed(), out;
        if (code.startsWith(QLatin1String("shot "))) {
            const bool ok = win->grabWindow().save(code.mid(5));
            out = ok ? QStringLiteral("ok") : QStringLiteral("failed");
        } else if (code.startsWith(QLatin1String("pinch "))) {
            // pinch <centre x> <y> <finger distance before> <after> <centre moves by x> <y>
            static auto *pad = QTest::createTouchDevice();
            QList<qreal> v;
            for (const auto &n : code.mid(6).split(QLatin1Char(' ')))
                v << n.toDouble();
            auto at = [&](qreal t, int side) {
                const qreal d = v[2] + (v[3] - v[2]) * t;
                return QPoint(qRound(v[0] + v[4] * t + side * d / 2), qRound(v[1] + v[5] * t));
            };
            QTest::touchEvent(win, pad).press(1, at(0, -1), win).press(2, at(0, 1), win);
            for (int i = 1; i <= 20; ++i) {
                QTest::touchEvent(win, pad).move(1, at(i / 20.0, -1), win).move(2, at(i / 20.0, 1), win);
                QTest::qWait(5);
            }
            QTest::touchEvent(win, pad).release(1, at(1, -1), win).release(2, at(1, 1), win);
            out = QStringLiteral("ok");
        } else {
            QQmlExpression e(qmlContext(win), win, code);
            bool undefined = false;
            const QVariant v = e.evaluate(&undefined);
            out = e.hasError() ? QStringLiteral("error: ") + e.error().toString() : v.toString();
        }
        printf("> %s\n", out.replace(QLatin1Char('\n'), QLatin1Char(' ')).toUtf8().constData());
        fflush(stdout);
    };
    static char line[65536];
#ifdef Q_OS_WIN
    // Windows can't tell when a pipe has something to read, so a thread waits for it.
    std::thread([&] {
        for (int n; (n = fc_test_line(line, sizeof line)) >= 0;)
            QMetaObject::invokeMethod(&app, [&] { answer(line, n); }, Qt::BlockingQueuedConnection);
        QMetaObject::invokeMethod(&app, [] { QCoreApplication::quit(); }, Qt::QueuedConnection);
    }).detach();
#else
    QSocketNotifier in(0, QSocketNotifier::Read);
    QObject::connect(&in, &QSocketNotifier::activated, &app, [&] {
        const int n = fc_test_line(line, sizeof line);
        if (n >= 0)
            return answer(line, n);
        in.setEnabled(false);
        QCoreApplication::quit();
    });
#endif
#endif
    return app.exec();
}
}
