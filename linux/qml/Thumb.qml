import QtQuick
import FluidCamera
import FluidCamera.Native

// The small picture of a capture.
Item {
    id: t
    property var item
    property int pixels: 280
    clip: true
    readonly property string file: !item ? "" : item.thumb ? item.thumb : item.video || item.pdf ? "" : item.path
    Rectangle { anchors.fill: parent; color: "#222222" }
    Image {
        id: img
        anchors.fill: parent
        asynchronous: true
        autoTransform: true
        fillMode: Image.PreserveAspectCrop
        sourceSize.height: t.pixels
        source: t.file ? Host.url(t.file) : ""
    }
    Icon {
        anchors.centerIn: parent
        visible: img.status !== Image.Ready
        name: !t.item ? "photo_library" : t.item.pdf ? "picture_as_pdf" : t.item.video ? "videocam" : "photo_camera"
        size: Math.min(28, t.height * 0.6)
        color: "#9db0ae"
    }
    Rectangle {
        readonly property string text: !t.item ? "" : t.item.pdf ? "PDF" : t.item.length ? Store.duration(Math.round(t.item.length)) : ""
        visible: text !== "" && t.width > 60
        anchors { right: parent.right; bottom: parent.bottom; margins: 5 }
        width: l.implicitWidth + 12
        height: 18
        radius: 5
        color: "#bb000000"
        Text { id: l; anchors.centerIn: parent; text: parent.text; color: "white"; font.pixelSize: 12 }
    }
}
