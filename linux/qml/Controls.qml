import QtQuick
import FluidCamera

// Camera controls: docked at the side of very wide windows, a panel elsewhere.
Column {
    id: c
    property bool docked: false
    // Short windows have no room for the zoom buttons beside the shutter.
    property bool zoom: false
    readonly property var names: ({ exposure: qsTr("Exposure"), gain: qsTr("Gain"), focus: qsTr("Focus") })
    component Head: Label { color: Theme.cam; font.weight: Font.Bold; topPadding: 16; bottomPadding: 4 }
    Label { text: qsTr("Camera controls"); size: 18; font.bold: true; color: "#e6eeed"; bottomPadding: 6 }
    Row {
        visible: c.zoom
        spacing: 6
        bottomPadding: 10
        Repeater { model: [1, 2, 5]; Btn { required property int modelData; onCamera: true; quiet: Math.abs(Store.zoom - modelData) > 0.06; label: modelData + "×"; onTapped: Store.set({ zoom: modelData }) } }
    }
    CameraList { width: parent.width }
    Head { visible: Store.video; text: qsTr("Microphone") }
    MicList { visible: Store.video; width: parent.width; meter: !c.docked }
    Head { text: qsTr("Picture") }
    SliderRow { width: parent.width; label: qsTr("Brightness"); value: Store.adjust.brightness; onMoved: v => Store.set({ brightness: v }) }
    SliderRow { width: parent.width; label: qsTr("Contrast"); value: Store.adjust.contrast; onMoved: v => Store.set({ contrast: v }) }
    SliderRow { width: parent.width; label: qsTr("Warmth"); value: Store.adjust.warmth; onMoved: v => Store.set({ warmth: v }) }
    Head { visible: Store.mode === "pro"; text: qsTr("Manual") }
    Repeater {
        model: Store.mode === "pro" ? ["exposure", "gain", "focus"].filter(k => Store.controls[k] !== undefined) : []
        SliderRow {
            required property string modelData
            width: c.width
            label: c.names[modelData]
            value: Store.controls[modelData]
            onMoved: v => Store.call("control", { name: modelData, value: v })
        }
    }
    Label { visible: Store.mode === "pro"; width: parent.width; text: qsTr("Only the controls this camera offers are shown."); size: 13; color: "#e6eeed"; opacity: 0.75; topPadding: 4 }
    Item { width: 1; height: 10 }
    Btn { onCamera: true; quiet: true; label: qsTr("Reset to automatic"); onTapped: Store.call("automatic") }
}
