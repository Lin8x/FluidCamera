// Photo frames. The same drawing is used over the live picture and for the saved photo.
#pragma once
#include <QtQuick/QQuickPaintedItem>

class FrameArt : public QQuickPaintedItem {
    Q_OBJECT
    Q_PROPERTY(QString frame MEMBER m_frame NOTIFY changed)
public:
    explicit FrameArt(QQuickItem *parent = nullptr);
    void paint(QPainter *p) override;
    static void draw(QPainter *p, const QString &id, QSizeF size);
signals:
    void changed();
private:
    QString m_frame;
};
