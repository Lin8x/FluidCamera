import QtQuick
import FluidCamera

// The picture as large as it fits, with the camera's name and quality below or over it, or the reason there is none.
Item {
    id: v
    property var shape
    property int count: 0
    signal open(string what)
    signal codeTapped()
    readonly property bool stack: shape.name === "stack"
    readonly property bool showPills: !shape.veryShort && !Store.rec && !Store.trouble
    readonly property real below: stack && showPills ? pills.height + 20 : 0
    readonly property real maxW: Store.light ? width * 0.82 : stack ? width : width - 8
    readonly property real maxH: Store.light ? (height - below) * 0.84 : stack ? height - below : height - 16
    clip: true

    Preview {
        id: preview
        count: v.count
        visible: !Store.trouble
        width: Math.round(Math.min(v.maxW, v.maxH * ratio))
        height: Math.round(width / ratio)
        x: Math.round((v.width - width) / 2)
        y: Math.round((v.height - v.below - height) / 2)
        onCodeTapped: v.codeTapped()
    }

    component Pill: Tap {
        id: pill
        property string icon
        height: 34
        radius: 17
        width: Math.min(220, v.width - 20, t.implicitWidth + 48)
        fill: v.stack ? "#1d2526" : "#c7101617"
        hover: "#662b3637"
        Icon { id: i; name: pill.icon; size: 18; x: 12; anchors.verticalCenter: parent.verticalCenter }
        Text { id: t; text: pill.label; textFormat: Text.PlainText; color: "white"; elide: Text.ElideRight; font { pixelSize: 13; weight: Font.DemiBold } anchors { left: i.right; leftMargin: 6; right: parent.right; rightMargin: 12; verticalCenter: parent.verticalCenter } }
    }
    readonly property string every: Store.settings.every >= 60 ? qsTr("%1 min").arg(Store.settings.every / 60) : qsTr("%1 s").arg(Store.settings.every)
    Flow {
        id: pills
        visible: v.showPills && !!Store.cam
        width: Math.min(v.width - 12, implicitRow)
        // The width all pills need on one line; a Flow only says it after wrapping.
        readonly property real implicitRow: {
            let w = 0
            for (let i = 0; i < children.length; i++)
                if (children[i].visible) w += children[i].width + spacing
            return w
        }
        spacing: 6
        x: Math.round((v.width - width) / 2)
        y: v.stack ? preview.y + preview.height + 10 : v.height - height - 8
        Pill { icon: "videocam"; label: Store.cam ? Store.cam.name : ""; onTapped: v.open("cameras") }
        Pill { icon: "high_quality"; visible: !Store.bg; label: Store.quality || ""; onTapped: v.open("cameras") }
        Pill { icon: "timelapse"; visible: Store.mode === "lapse"; label: qsTr("A frame every %1").arg(v.every); onTapped: v.open("every") }
        Pill { icon: "schedule"; visible: Store.bg && !Store.video; label: qsTr("Every %1").arg(v.every); onTapped: v.open("every") }
        Pill { icon: Store.mic === "off" || !Store.mics.length ? "mic_off" : "mic"; visible: Store.bg && Store.video; label: Store.micName; onTapped: v.open("mic") }
        Pill { icon: "tune"; visible: Store.bg; label: qsTr("Background settings"); onTapped: v.open("background") }
        Pill { icon: "add_photo_alternate"; visible: Store.doc; label: qsTr("Import images"); onTapped: v.open("import") }
    }

    Column {
        id: why
        readonly property var texts: ({
            none: ["videocam_off", qsTr("No camera found"), qsTr("Plug in a webcam, or check that a laptop shutter or camera key isn’t turned off. It appears here by itself.")],
            busy: ["videocam", qsTr("Another app is using this camera"), qsTr("Another app has %1 open. Close it there, or use another camera. FluidCamera keeps trying.").arg(Store.cam ? Store.cam.name : "")],
            perm: ["shield", qsTr("FluidCamera needs the camera"), qsTr("It’s used only to take photos and videos on this computer. Your system doesn’t let this account open the camera right now.")],
            failed: ["error", qsTr("The camera doesn’t answer"), qsTr("Unplug it and plug it in again, or pick a smaller quality. FluidCamera keeps trying.")]
        })
        readonly property var now: texts[Store.trouble] || ["", "", ""]
        visible: !!Store.trouble
        anchors.centerIn: parent
        width: Math.min(400, parent.width - 24)
        spacing: 6
        readonly property color ink: Store.light ? "#1b2223" : "white"
        Icon { visible: !v.shape.short; name: why.now[0]; size: 48; color: Store.light ? "#00696a" : Theme.cam; anchors.horizontalCenter: parent.horizontalCenter }
        Label { width: parent.width; horizontalAlignment: Text.AlignHCenter; text: why.now[1]; size: 19; font.bold: true; color: why.ink }
        Label { width: parent.width; horizontalAlignment: Text.AlignHCenter; text: why.now[2]; size: v.shape.short ? 13 : 15; color: why.ink; opacity: 0.8 }
        Item { width: 1; height: 4 }
        Btn {
            readonly property var other: Store.cameras.find(c => c.id !== Store.camera)
            visible: !!other && Store.trouble !== "none"
            anchors.horizontalCenter: parent.horizontalCenter
            onCamera: true
            label: other ? qsTr("Use %1").arg(other.name) : ""
            onTapped: Store.set({ camera: other.id })
        }
        Btn {
            visible: Store.trouble === "perm"
            anchors.horizontalCenter: parent.horizontalCenter
            onCamera: true
            label: qsTr("Try again")
            onTapped: { Store.call("show", false); Store.call("show", true) }
        }
    }

    WheelHandler {
        acceptedDevices: PointerDevice.Mouse | PointerDevice.TouchPad
        onWheel: e => Store.set({ zoom: Store.zoom * Math.exp((e.pixelDelta.y || e.angleDelta.y) / 480) })
    }
    PinchHandler {
        target: null
        property real from: 1
        onActiveChanged: if (active) from = Store.zoom
        onActiveScaleChanged: if (active) Store.set({ zoom: from * activeScale })
    }
}
