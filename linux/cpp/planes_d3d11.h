// A picture's three planes as Direct3D 11 textures, for Windows. videoview.cpp has the OpenGL ones.
#pragma once
#include "core.h"
#include <QtCore/QSize>
#include <QtQuick/QQuickWindow>
#include <QtQuick/QSGRendererInterface>
#include <QtQuick/QSGTexture>
#include <cstring>
#include <d3d11.h>
#include <memory>
#include <rhi/qrhi.h>

// Qt's own way to wrap a texture takes every one for four colours a pixel, and shows nothing for these, which have one.
class PlaneTexture : public QSGTexture {
public:
    PlaneTexture(QRhi *rhi, ID3D11Texture2D *raw, QSize size) : m_tex(rhi->newTexture(QRhiTexture::R8, size)), m_size(size) {
        m_good = m_tex->createFrom({quint64(raw), 0});
        setFiltering(Linear);
    }
    bool good() const { return m_good; }
    qint64 comparisonKey() const override { return qint64(m_tex.get()); }
    QRhiTexture *rhiTexture() const override { return m_tex.get(); }
    QSize textureSize() const override { return m_size; }
    bool hasAlphaChannel() const override { return false; }
    bool hasMipmaps() const override { return false; }

private:
    std::unique_ptr<QRhiTexture> m_tex;
    QSize m_size;
    bool m_good = false;
};

struct Planes {
    static constexpr auto api = QSGRendererInterface::Direct3D11;
    ID3D11Texture2D *raw[3] = {};
    std::unique_ptr<PlaneTexture> tex[3];
    QSize size;
    uint64_t serial = 0;
    float colour[12] = {};

    ~Planes() { drop(); }
    void drop() {
        for (int p = 0; p < 3; ++p) {
            tex[p].reset();
            if (raw[p])
                raw[p]->Release();
            raw[p] = nullptr;
        }
    }
    // Called on the render thread, before the frame is drawn.
    void upload(const FcFrame &f, QQuickWindow *w) {
        auto *ri = w->rendererInterface();
        auto *device = static_cast<ID3D11Device *>(ri->getResource(w, QSGRendererInterface::DeviceResource));
        auto *context = static_cast<ID3D11DeviceContext *>(ri->getResource(w, QSGRendererInterface::DeviceContextResource));
        auto *rhi = static_cast<QRhi *>(ri->getResource(w, QSGRendererInterface::RhiResource));
        if (!device || !context || !rhi)
            return;
        const QSize now(f.width, f.height);
        if (now != size) {
            drop();
            size = QSize();
            for (int p = 0; p < 3; ++p) {
                D3D11_TEXTURE2D_DESC d = {};
                d.Width = p ? (f.width + 1) / 2 : f.width;
                d.Height = p ? (f.height + 1) / 2 : f.height;
                d.MipLevels = d.ArraySize = d.SampleDesc.Count = 1;
                d.Format = DXGI_FORMAT_R8_UNORM;
                d.Usage = D3D11_USAGE_DEFAULT;
                d.BindFlags = D3D11_BIND_SHADER_RESOURCE;
                if (FAILED(device->CreateTexture2D(&d, nullptr, &raw[p])))
                    return drop();
                tex[p] = std::make_unique<PlaneTexture>(rhi, raw[p], QSize(int(d.Width), int(d.Height)));
                if (!tex[p]->good())
                    return drop();
            }
            size = now;
        }
        for (int p = 0; p < 3; ++p)
            context->UpdateSubresource(raw[p], 0, nullptr, f.plane[p], f.stride[p], 0);
        serial = f.serial;
        std::memcpy(colour, f.colour, sizeof colour);
    }
    bool ready() const { return !size.isEmpty(); }
};
