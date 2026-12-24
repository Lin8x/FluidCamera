import QtQuick
import FluidCamera

// A sheet from the bottom in narrow windows, a panel beside the tools elsewhere.
Item {
    id: p
    property string what
    property var shape
    signal close()
    signal open(string what)
    signal say(string text)
    property var tools: []
    anchors.fill: parent
    visible: what !== ""
    readonly property bool stack: shape.name === "stack"

    Rectangle {
        anchors.fill: parent
        color: p.what === "controls" && !p.stack ? "transparent" : "#73000000"
        MouseArea { anchors.fill: parent; onClicked: p.close(); onWheel: e => e.accepted = true }
    }
    Rectangle {
        id: sheet
        color: "#182122"
        radius: p.stack ? 20 : 16
        readonly property real room: p.stack ? Math.min(p.height * 0.78, 560) : p.height - 16
        x: p.stack ? 0 : p.shape.labels ? 184 : 62
        width: p.stack ? p.width : Math.min(360, p.width - x - 12)
        height: Math.min(room, (body.item ? body.item.implicitHeight : 0) + (p.stack ? 44 : 32))
        y: p.height - height - (p.stack ? 0 : 8)
        Accessible.role: Accessible.Dialog
        MouseArea { anchors.fill: parent; hoverEnabled: true; onWheel: e => e.accepted = true }
        Rectangle { visible: p.stack; color: parent.color; width: parent.width; height: 20; anchors.bottom: parent.bottom }
        Scroller {
            anchors { fill: parent; margins: 16; bottomMargin: p.stack ? 8 : 16 }
            Loader {
                id: body
                width: parent.width
                sourceComponent: ({ controls: controls, cameras: cameras, mic: mics, modes: modes, more: more, frames: frames, every: every })[p.what] || null
            }
        }
        transform: Translate { id: slide }
        NumberAnimation { id: up; target: slide; property: "y"; from: 8; to: 0; duration: Theme.calm; easing.type: Easing.OutQuad }
    }
    onWhatChanged: if (what) { up.restart(); body.forceActiveFocus() }

    component Title: Label { size: 18; font.bold: true; color: "#e6eeed"; bottomPadding: 6 }
    component Head: Label { color: Theme.cam; font.weight: Font.Bold; topPadding: 16; bottomPadding: 4 }
    Component { id: controls; Controls { zoom: p.shape.short } }
    Component { id: cameras; Column { Title { text: qsTr("Camera") } CameraList { width: parent.width } } }
    Component { id: mics; Column { Title { text: qsTr("Microphone") } MicList { width: parent.width; meter: true } } }
    Component { id: frames; FramePicker { onSay: t => p.say(t) } }
    Component {
        id: every
        Column {
            Title { text: Store.video ? qsTr("A frame every") : qsTr("Take a photo every") }
            Repeater {
                model: [1, 5, 10, 30, 60]
                Opt {
                    required property int modelData
                    width: parent.width
                    icon: "schedule"
                    label: modelData === 60 ? qsTr("1 min") : qsTr("%1 s").arg(modelData)
                    on: Store.settings.every === modelData
                    onTapped: { Store.setting("every", modelData); p.close() }
                }
            }
        }
    }
    Component {
        id: modes
        Column {
            Title { text: qsTr("Mode") }
            Head { text: qsTr("Photo"); topPadding: 0 }
            Repeater { model: p.modeList("photo"); ModeOpt {} }
            Head { text: qsTr("Video") }
            Repeater { model: p.modeList("video"); ModeOpt {} }
            Head { text: qsTr("Zoom") }
            Row {
                spacing: 6
                Repeater { model: [1, 2, 5]; Btn { required property int modelData; onCamera: true; quiet: Math.abs(Store.zoom - modelData) > 0.06; label: modelData + "×"; onTapped: Store.set({ zoom: modelData }) } }
            }
        }
    }
    component ModeOpt: Opt {
        required property var modelData
        width: parent.width
        icon: modelData[0] === "photo" ? "photo_camera" : "videocam"
        label: modelData[2]
        on: Store.category === modelData[0] && Store.mode === modelData[1]
        onTapped: { Store.set({ category: modelData[0], mode: modelData[1] }); p.close() }
    }
    function modeList(c) {
        const cam = Store.cam || {}
        return c === "photo"
            ? [["photo", "photo", qsTr("Normal")], ["photo", "night", qsTr("Night")], ["photo", "doc", qsTr("Document")], ["photo", "pro", qsTr("Pro")], ["photo", "burst", qsTr("Burst")], ["photo", "bg", qsTr("Background")]].filter(m => m[1] !== "pro" || cam.manual)
            : [["video", "video", qsTr("Normal")], ["video", "slow", qsTr("Slow motion")], ["video", "lapse", qsTr("Timelapse")], ["video", "bg", qsTr("Background")]].filter(m => m[1] !== "slow" || cam.fast)
    }
    Component {
        id: more
        Column {
            Title { text: qsTr("More") }
            Repeater {
                model: p.tools
                Opt {
                    required property var modelData
                    width: parent.width
                    icon: modelData.icon
                    label: modelData.text
                    sub: modelData.value || ""
                    on: modelData.on
                    enabled: !modelData.locked
                    onTapped: p.open(modelData.id)
                }
            }
        }
    }
}
