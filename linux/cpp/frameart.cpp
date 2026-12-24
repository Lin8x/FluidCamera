#include "frameart.h"
#include <QtCore/QDir>
#include <QtCore/QCoreApplication>
#include <QtCore/QDate>
#include <QtCore/QFileInfo>
#include <QtCore/QLocale>
#include <QtCore/QMutex>
#include <QtGui/QImage>
#include <QtGui/QPainter>

FrameArt::FrameArt(QQuickItem *parent) : QQuickPaintedItem(parent) {
    setAntialiasing(true);
    connect(this, &FrameArt::changed, this, [this] { update(); });
}
void FrameArt::paint(QPainter *p) { draw(p, m_frame, QSizeF(width(), height())); }

// Measures are in percent of the width (u) or height (v), as in the mockup's cqw and cqh.
void FrameArt::draw(QPainter *p, const QString &id, QSizeF s) {
    const qreal w = s.width(), h = s.height(), u = w / 100, v = h / 100;
    if (w < 8 || h < 8 || id.isEmpty())
        return;
    p->setRenderHints(QPainter::Antialiasing | QPainter::TextAntialiasing | QPainter::SmoothPixmapTransform);
    auto band = [&](qreal x, qreal y, qreal bw, qreal bh, QColor c) { p->fillRect(QRectF(x, y, bw, bh), c); };
    auto border = [&](qreal side, qreal bottom, QColor c) {
        band(0, 0, w, side, c);
        band(0, h - bottom, w, bottom, c);
        band(0, 0, side, h, c);
        band(w - side, 0, side, h, c);
    };
    auto font = [&](qreal size) {
        QFont f(QStringLiteral("Noto Sans"));
        f.setPixelSize(qMax(1, qRound(size)));
        f.setBold(true);
        p->setFont(f);
    };
    if (id == QLatin1String("instant")) {
        border(3 * v, 14 * v, Qt::white);
        font(5 * v);
        p->setPen(QColor(0x22, 0x22, 0x22));
        p->drawText(QRectF(0, h - 14 * v, w, 14 * v), Qt::AlignCenter, QLocale().toString(QDate::currentDate(), QStringLiteral("MMM d")));
    } else if (id == QLatin1String("film")) {
        const QColor film(0x11, 0x11, 0x11), hole(0xee, 0xee, 0xee);
        band(0, 0, w, 9 * v, film);
        band(0, h - 9 * v, w, 9 * v, film);
        for (qreal x = 0; x < w; x += 4.4 * u) {
            band(x, 2.5 * v, 2.2 * u, 4 * v, hole);
            band(x, h - 6.5 * v, 2.2 * u, 4 * v, hole);
        }
    } else if (id == QLatin1String("postcard")) {
        border(4 * v, 4 * v, QColor(0xfd, 0xf4, 0xe0));
        p->setPen(QPen(QColor(0xc2, 0x54, 0x3c), 0.6 * v));
        p->setBrush(Qt::NoBrush);
        p->drawRect(QRectF(4.3 * v, 4.3 * v, w - 8.6 * v, h - 8.6 * v));
        const QString text = QCoreApplication::translate("FrameArt", "Greetings from\nHERE!");
        font(9 * v);
        const QRectF box(4 * v + 3 * u, h - 40 * v, w, 33 * v);
        p->setPen(QColor(0, 0, 0, 120));
        p->drawText(box.translated(0, 0.5 * v), Qt::AlignLeft | Qt::AlignBottom, text);
        p->setPen(Qt::white);
        p->drawText(box, Qt::AlignLeft | Qt::AlignBottom, text);
    } else if (QDir::isAbsolutePath(id)) {
        // The person's own PNG, read once.
        static QMutex lock;
        static QString path;
        static QImage image;
        QMutexLocker l(&lock);
        if (path != id) {
            path = id;
            image = QImage(id);
        }
        if (!image.isNull())
            p->drawImage(QRectF(0, 0, w, h), image);
    }
}
