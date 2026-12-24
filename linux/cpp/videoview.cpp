#include "videoview.h"
#include "core.h"
#include <QtCore/QMutex>
#ifdef Q_OS_WIN
#include "planes_d3d11.h"
#else
#include <QtGui/QOpenGLContext>
#include <QtGui/QOpenGLFunctions>
#endif
#include <QtQuick/QQuickWindow>
#include <QtQuick/QSGGeometryNode>
#include <QtQuick/QSGImageNode>
#include <QtQuick/QSGMaterial>
#include <QtQuick/QSGRendererInterface>
#include <QtQuick/QSGTexture>
#include <QtQuick/qsgtexture_platform.h>
#include <cstring>
#include <memory>

namespace {
QMutex viewsLock;
QList<VideoView *> views;

#ifndef Q_OS_WIN
struct Planes {
    static constexpr auto api = QSGRendererInterface::OpenGL;
    GLuint id[3] = {0, 0, 0};
    std::unique_ptr<QSGTexture> tex[3];
    QSize size;
    uint64_t serial = 0;
    float colour[12] = {};

    ~Planes() {
        if (auto *c = QOpenGLContext::currentContext(); c && id[0])
            c->functions()->glDeleteTextures(3, id);
    }
    // Called with the scene graph's context current.
    void upload(const FcFrame &f, QQuickWindow *w) {
        auto *gl = QOpenGLContext::currentContext()->functions();
        const QSize now(f.width, f.height);
        if (now != size) {
            if (id[0])
                gl->glDeleteTextures(3, id);
            gl->glGenTextures(3, id);
        }
        gl->glActiveTexture(GL_TEXTURE0);
        gl->glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
        for (int p = 0; p < 3; ++p) {
            const int pw = p ? (f.width + 1) / 2 : f.width, ph = p ? (f.height + 1) / 2 : f.height;
            gl->glBindTexture(GL_TEXTURE_2D, id[p]);
            gl->glPixelStorei(0x0CF2 /* GL_UNPACK_ROW_LENGTH */, f.stride[p]);
            if (now != size) {
                gl->glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
                gl->glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
                gl->glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
                gl->glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
                gl->glTexImage2D(GL_TEXTURE_2D, 0, 0x8229 /* GL_R8 */, pw, ph, 0, 0x1903 /* GL_RED */, GL_UNSIGNED_BYTE, f.plane[p]);
                tex[p].reset(QNativeInterface::QSGOpenGLTexture::fromNative(id[p], w, QSize(pw, ph)));
                tex[p]->setFiltering(QSGTexture::Linear);
            } else {
                gl->glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, pw, ph, 0x1903, GL_UNSIGNED_BYTE, f.plane[p]);
            }
        }
        // Qt expects these as it left them.
        gl->glPixelStorei(0x0CF2, 0);
        gl->glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
        gl->glBindTexture(GL_TEXTURE_2D, 0);
        size = now;
        serial = f.serial;
        std::memcpy(colour, f.colour, sizeof colour);
    }
    bool ready() const { return id[0] != 0; }
};
#endif

class Material : public QSGMaterial {
public:
    Planes planes;
    QSGMaterialType *type() const override {
        static QSGMaterialType t;
        return &t;
    }
    int compare(const QSGMaterial *o) const override { return this < o ? -1 : this > o; }
    QSGMaterialShader *createShader(QSGRendererInterface::RenderMode) const override;
};

class Shader : public QSGMaterialShader {
public:
    Shader() {
        setShaderFileName(VertexStage, QStringLiteral(":/fc/video.vert.qsb"));
        setShaderFileName(FragmentStage, QStringLiteral(":/fc/video.frag.qsb"));
    }
    bool updateUniformData(RenderState &s, QSGMaterial *m, QSGMaterial *) override {
        char *b = s.uniformData()->data();
        if (s.isMatrixDirty())
            std::memcpy(b, s.combinedMatrix().constData(), 64);
        const float *c = static_cast<Material *>(m)->planes.colour;
        const QMatrix4x4 colour(c[0], c[1], c[2], c[3], c[4], c[5], c[6], c[7], c[8], c[9], c[10], c[11], 0, 0, 0, 1);
        std::memcpy(b + 64, colour.constData(), 64);
        const float o = s.opacity();
        std::memcpy(b + 128, &o, 4);
        return true;
    }
    void updateSampledImage(RenderState &, int binding, QSGTexture **t, QSGMaterial *m, QSGMaterial *) override {
        if (binding >= 1 && binding <= 3)
            *t = static_cast<Material *>(m)->planes.tex[binding - 1].get();
    }
};
QSGMaterialShader *Material::createShader(QSGRendererInterface::RenderMode) const { return new Shader; }

class GpuNode : public QSGGeometryNode {
public:
    GpuNode() : m_geometry(QSGGeometry::defaultAttributes_TexturedPoint2D(), 4) {
        setGeometry(&m_geometry);
        setMaterial(&material);
    }
    Material material;
private:
    QSGGeometry m_geometry;
};

// The part of a w×h picture that fills an item of this shape at this zoom, 0..1.
QRectF part(QSizeF pic, QSizeF item, qreal zoom, bool fit) {
    if (fit || pic.isEmpty() || item.isEmpty())
        return QRectF(0, 0, 1, 1);
    const qreal a = pic.width() / pic.height(), b = item.width() / item.height();
    const qreal z = qBound<qreal>(1, zoom, 200);
    const qreal w = (a > b ? b / a : 1) / z, h = (a > b ? 1 : a / b) / z;
    return QRectF((1 - w) / 2, (1 - h) / 2, w, h);
}
} // namespace

VideoView::VideoView(QQuickItem *parent) : QQuickItem(parent) {
    setFlag(ItemHasContents);
    connect(this, &VideoView::changed, this, [this] { fresh(); });
    QMutexLocker l(&viewsLock);
    views << this;
}
VideoView::~VideoView() {
    QMutexLocker l(&viewsLock);
    views.removeAll(this);
}

void VideoView::poke(int view) {
    QMutexLocker l(&viewsLock);
    for (auto *v : std::as_const(views)) {
        // At most one waiting call per view, however fast the camera is.
        if (v->m_source == view && !v->m_told.exchange(true))
            QMetaObject::invokeMethod(v, [v] { v->fresh(); }, Qt::QueuedConnection);
    }
}

void VideoView::fresh() {
    m_told = false;
    int32_t w = 0, h = 0;
    const bool live = fc_frame_size(m_source, &w, &h);
    if (live && h > 0 && !qFuzzyCompare(m_ratio, qreal(w) / h)) {
        m_ratio = qreal(w) / h;
        emit ratioChanged();
    }
    if (live != m_live) {
        m_live = live;
        emit liveChanged();
    }
    if (isVisible())
        update();
}

QSGNode *VideoView::updatePaintNode(QSGNode *old, UpdatePaintNodeData *) {
    const QRectF box = boundingRect();
    if (box.isEmpty() || !m_live) {
        delete old;
        return nullptr;
    }
    const auto api = window()->rendererInterface()->graphicsApi();
    if (api == Planes::api) {
        auto *n = static_cast<GpuNode *>(old);
        FcFrame f;
        if (fc_frame_acquire(m_source, n ? n->material.planes.serial : 0, &f)) {
            if (!n)
                n = new GpuNode;
            n->material.planes.upload(f, window());
            fc_frame_release(f.keep);
            n->markDirty(QSGNode::DirtyMaterial);
        }
        if (!n)
            return nullptr;
        if (!n->material.planes.ready()) {
            delete n;
            return nullptr;
        }
        QRectF uv = part(n->material.planes.size, box.size(), m_zoom, m_fit);
        if (m_mirror)
            uv = QRectF(uv.right(), uv.y(), -uv.width(), uv.height());
        QSGGeometry::updateTexturedRectGeometry(n->geometry(), box, uv);
        n->markDirty(QSGNode::DirtyGeometry);
        return n;
    }
    // No GPU: only as many pixels as are shown, since every one is drawn by the processor.
    int32_t w = 0, h = 0;
    if (!fc_frame_size(m_source, &w, &h))
        return old;
    QImage img(w, h, QImage::Format_RGB32);
    if (!fc_frame_rgb(m_source, img.bits(), int(img.bytesPerLine()), w, h))
        return old;
    auto *n = static_cast<QSGImageNode *>(old);
    if (!n) {
        n = window()->createImageNode();
        n->setOwnsTexture(true);
        n->setFiltering(QSGTexture::Linear);
    }
    const QRectF uv = part(QSizeF(w, h), box.size(), m_zoom, m_fit);
    n->setTexture(window()->createTextureFromImage(img, QQuickWindow::TextureIsOpaque));
    n->setRect(box);
    n->setSourceRect(QRectF(uv.x() * w, uv.y() * h, uv.width() * w, uv.height() * h));
    n->setTextureCoordinatesTransform(m_mirror ? QSGImageNode::MirrorHorizontally : QSGImageNode::NoTransform);
    return n;
}
