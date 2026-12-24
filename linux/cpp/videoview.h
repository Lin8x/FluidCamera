// Shows a camera's newest picture, cropped and zoomed to fill the item. The colours are converted and the
// picture scaled by the GPU; the only work left for the processor is handing over the bytes.
#pragma once
#include <QtQuick/QQuickItem>

class VideoView : public QQuickItem {
    Q_OBJECT
    Q_PROPERTY(int source MEMBER m_source NOTIFY changed)
    Q_PROPERTY(qreal zoom MEMBER m_zoom NOTIFY changed)
    Q_PROPERTY(bool mirror MEMBER m_mirror NOTIFY changed)
    Q_PROPERTY(bool fit MEMBER m_fit NOTIFY changed)
    // False until the first picture, and again after the camera closed.
    Q_PROPERTY(bool live READ live NOTIFY liveChanged)
    Q_PROPERTY(qreal ratio READ ratio NOTIFY ratioChanged)
public:
    explicit VideoView(QQuickItem *parent = nullptr);
    ~VideoView() override;
    bool live() const { return m_live; }
    qreal ratio() const { return m_ratio; }
    // From any thread: view n has a new picture.
    static void poke(int view);
signals:
    void changed();
    void liveChanged();
    void ratioChanged();
protected:
    QSGNode *updatePaintNode(QSGNode *old, UpdatePaintNodeData *) override;
private:
    void fresh();
    int m_source = 0;
    qreal m_zoom = 1, m_ratio = 16.0 / 9.0;
    bool m_mirror = false, m_fit = false, m_live = false;
    std::atomic<bool> m_told{false};
};
