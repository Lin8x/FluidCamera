import QtQuick
import FluidCamera
import "Layout.js" as Layout

// The tools: a row above the picture in narrow windows, a column beside it otherwise.
Item {
    id: rail
    property var shape
    property real screenW
    property real screenH
    property color ink: "white"
    property string sheet
    signal open(string what)
    readonly property bool row: shape.name === "stack"

    readonly property var tools: {
        const s = Store, t = []
        if (s.video && !["slow", "lapse"].includes(s.mode))
            t.push({ id: "mic", icon: s.mic === "off" || !s.mics.length ? "mic_off" : "mic", text: qsTr("Microphone"), on: s.mic !== "off" && s.mics.length > 0 })
        t.push({ id: "light", icon: "light_mode", text: qsTr("Screen light"), on: s.light })
        if (!s.doc && s.canDual)
            t.push({ id: "dual", icon: "picture_in_picture", text: qsTr("Dual camera"), on: s.dual > 0, value: s.dual === 2 ? "2" : "" })
        if (!s.doc && !s.bg)
            t.push({ id: "timer", icon: "timer", text: qsTr("Timer"), on: s.timer > 0, value: s.timer ? String(s.timer) : "" })
        if (!s.doc)
            t.push({ id: "shape", icon: "aspect_ratio", text: qsTr("Shape"), on: s.shape > 0, value: Layout.RATIOS[s.shape][0], locked: !!s.rec })
        t.push({ id: "grid", icon: "grid_on", text: qsTr("Grid"), on: !!s.settings.grid })
        if (!s.doc)
            t.push({ id: "mirror", icon: "flip", text: qsTr("Mirror preview"), on: !!s.settings.mirror })
        if (!s.doc && !s.bg)
            t.push({ id: "frames", icon: "filter_frames", text: qsTr("Frames"), on: s.frame !== "", locked: !!s.rec })
        if (!s.video && !s.doc && !s.bg)
            t.push({ id: "enhance", icon: "auto_awesome", text: qsTr("Enhance"), on: !!s.settings.enhance })
        return t
    }
    readonly property int room: Layout.toolRoom(screenW, screenH, shape)
    readonly property bool over: tools.length > room
    readonly property var shown: over ? tools.slice(0, Math.max(0, room - 1)) : tools

    component Tool: Tap {
        id: t
        property var what
        readonly property color tone: what.on ? (Store.light ? "#00696a" : Theme.cam) : rail.ink
        label: what.text
        on: what.on
        checkable: true
        enabled: !what.locked
        tip: rail.shape.labels ? "" : what.text
        width: rail.shape.labels ? 160 : 44
        height: 44
        radius: rail.shape.labels ? 10 : 22
        Icon { id: ic; name: t.what.icon; color: t.tone; x: 10; y: 10 }
        Text { visible: rail.shape.labels; text: t.what.text; color: t.tone; font.pixelSize: 14; elide: Text.ElideRight; anchors { left: ic.right; leftMargin: 12; right: parent.right; rightMargin: t.what.value ? 44 : 6; verticalCenter: parent.verticalCenter } }
        Rectangle {
            visible: !!t.what.value
            anchors { right: parent.right; rightMargin: rail.shape.labels ? 8 : 1; bottom: rail.shape.labels ? undefined : parent.bottom; bottomMargin: 1; verticalCenter: rail.shape.labels ? parent.verticalCenter : undefined }
            width: v.implicitWidth + 4
            height: 13
            radius: 4
            color: rail.shape.labels ? "transparent" : Store.light ? "#fffaf0" : "black"
            Text { id: v; anchors.centerIn: parent; text: t.what.value || ""; color: t.tone; font { pixelSize: rail.shape.labels ? 12 : 11; bold: true } }
        }
        onTapped: rail.open(what.id)
    }

    // One set of buttons that is moved, not rebuilt, when the window changes shape.
    readonly property int fixed: shape.dock ? 1 : 2
    readonly property int all: shown.length + (over ? 1 : 0)
    readonly property real step: row ? width / (all + fixed) : 44
    function place(i, end) {
        if (row) return Qt.point(step * i + (step - 44) / 2, 2)
        const x = shape.labels ? 8 : (width - 44) / 2
        return end ? Qt.point(x, height - 8 - 44 * (all + fixed - i)) : Qt.point(x, 8 + 44 * i)
    }
    Repeater {
        model: rail.all
        Tool {
            required property int index
            x: rail.place(index, false).x
            y: rail.place(index, false).y
            what: rail.shown[index] || { id: "more", icon: "more_horiz", text: qsTr("More"), on: rail.sheet === "more" }
        }
    }
    Tool {
        visible: !rail.shape.dock
        x: rail.place(rail.all, true).x
        y: rail.place(rail.all, true).y
        what: ({ id: "controls", icon: "tune", text: qsTr("Camera controls"), on: rail.sheet === "controls" })
    }
    Tool {
        x: rail.place(rail.all + rail.fixed - 1, true).x
        y: rail.place(rail.all + rail.fixed - 1, true).y
        checkable: false
        what: ({ id: "settings", icon: "settings", text: qsTr("Settings"), on: false })
    }
}
