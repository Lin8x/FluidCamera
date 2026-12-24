import QtQuick
import FluidCamera

Column {
    id: l
    property bool onCamera: true
    readonly property color head: onCamera ? Theme.cam : Theme.acc
    Repeater {
        model: Store.cameras
        Opt {
            required property var modelData
            width: l.width
            onCamera: l.onCamera
            icon: "videocam"
            label: modelData.name
            sub: modelData.detail
            on: modelData.id === Store.camera
            enabled: !Store.rec
            onTapped: Store.set({ camera: modelData.id })
        }
    }
    Label { visible: !Store.cameras.length; width: parent.width; leftPadding: 10; text: qsTr("No camera is connected."); color: l.onCamera ? "#e6eeed" : Theme.mut }
    Label { visible: !!Store.cam; text: qsTr("Quality"); color: l.head; font.weight: Font.Bold; topPadding: 16; bottomPadding: 4 }
    Repeater {
        model: Store.cam ? Store.cam.qualities : []
        Opt {
            required property var modelData
            width: l.width
            onCamera: l.onCamera
            icon: "high_quality"
            label: modelData.label
            on: modelData.label === Store.quality
            enabled: !Store.rec && Store.mode !== "slow"
            onTapped: Store.set({ quality: modelData.label })
        }
    }
}
