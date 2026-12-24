// What a Qt Quick window needs from C++ and QML can't do itself.
#pragma once
#include <QtCore/QObject>
#include <QtCore/QUrl>

class Host : public QObject {
    Q_OBJECT
    // Whether this desktop lets an app keep a small window above the others (Wayland doesn't).
    Q_PROPERTY(bool canFloat READ canFloat CONSTANT)
    Q_PROPERTY(bool dark READ dark NOTIFY darkChanged)
    // Reduce motion: the desktop's animations are switched off.
    Q_PROPERTY(bool calm READ calm CONSTANT)
    Q_PROPERTY(QString home READ home CONSTANT)
    Q_PROPERTY(QString frameFolder READ frameFolder CONSTANT)
public:
    explicit Host(QObject *parent = nullptr);
    bool canFloat() const;
    bool dark() const;
    bool calm() const;
    QString home() const;
    QString frameFolder() const;
    Q_INVOKABLE void copyText(const QString &text) const;
    // A capture as picture and as file, so it can be pasted into a chat or a folder.
    Q_INVOKABLE void copyFile(const QString &path) const;
    Q_INVOKABLE QString path(const QUrl &url) const { return url.toLocalFile(); }
    Q_INVOKABLE QUrl url(const QString &path) const { return QUrl::fromLocalFile(path); }
    // Copies a PNG into the person's own frames; empty if it has no see-through part.
    Q_INVOKABLE QString addFrame(const QUrl &png) const;
    Q_INVOKABLE QStringList frames() const;
    Q_INVOKABLE void removeFrame(const QString &path) const;
signals:
    void darkChanged();
};
