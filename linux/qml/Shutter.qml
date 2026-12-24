import QtQuick
import FluidCamera

// The controls beside or below the picture: zoom, modes, the Photo and Video switch, and the shutter.
Item {
    id: c
    property var shape
    property color ink: "white"
    property int count: 0
    signal open(string what)
    signal shoot()
    readonly property bool side: shape.name === "side"
    readonly property bool shortSide: side && shape.short && !shape.veryShort
    readonly property bool tiny: side && shape.veryShort
    readonly property bool tall: side && !shape.short
    readonly property bool busy: !!Store.rec
    readonly property color soft: Qt.rgba(0.5, 0.59, 0.59, 0.22)
    readonly property color softer: Qt.rgba(0.5, 0.59, 0.59, 0.34)

    readonly property var modes: Store.video
        ? [["video", qsTr("Normal")], ["slow", qsTr("Slow motion")], ["lapse", qsTr("Timelapse")], ["bg", qsTr("Background")]].filter(m => m[0] !== "slow" || (Store.cam && Store.cam.fast))
        : [["photo", qsTr("Normal")], ["night", qsTr("Night")], ["doc", qsTr("Document")], ["pro", qsTr("Pro")], ["burst", qsTr("Burst")], ["bg", qsTr("Background")]].filter(m => m[0] !== "pro" || c.canPro)
    // Pro needs a camera with at least one control of its own.
    readonly property bool canPro: Store.cam !== null && Store.cam.manual === true

    // In the tall side column the space between the four groups is shared out evenly.
    readonly property real modesH: Math.min(modes.length * 38, height - 28 - 38 - 42 - 132 - 24)
    readonly property real air: Math.max(8, (height - 28 - 38 - 42 - 132 - modesH) / 3)

    Row {
        id: zoom
        visible: !c.shape.short || !c.side
        readonly property var near: [1, 2, 5].find(z => Math.abs(z - Store.zoom) < 0.06)
        spacing: 4
        anchors.horizontalCenter: parent.horizontalCenter
        y: c.side ? 14 : 8
        Repeater {
            model: [1, 2, 5]
            Tap {
                required property int modelData
                label: modelData + "×"
                on: zoom.near === modelData
                width: 38; height: 38; radius: 19
                fill: on ? c.softer : c.soft
                onTapped: Store.set({ zoom: modelData })
                Text { anchors.centerIn: parent; text: parent.label; color: parent.on ? (Store.light ? "#00585a" : Theme.cam) : c.ink; font { pixelSize: 13; weight: Font.DemiBold } }
            }
        }
        Tap {
            visible: zoom.near === undefined
            label: (Store.zoom < 10 ? Store.zoom.toFixed(1) : Math.round(Store.zoom)) + "×"
            tip: qsTr("Back to 1×")
            width: zt.implicitWidth + 16; height: 38; radius: 19
            fill: c.softer
            onTapped: Store.set({ zoom: 1 })
            Text { id: zt; anchors.centerIn: parent; text: parent.label; color: Store.light ? "#00585a" : Theme.cam; font { pixelSize: 13; weight: Font.DemiBold } }
        }
    }

    ListView {
        id: list
        visible: !c.tiny
        enabled: !c.busy
        clip: true
        spacing: 2
        boundsBehavior: Flickable.StopAtBounds
        orientation: c.side ? ListView.Vertical : ListView.Horizontal
        model: c.modes
        x: c.side ? (c.shortSide ? 8 : 10) : Math.max(4, (c.width - contentWidth) / 2)
        y: c.tall ? zoom.y + 38 + c.air : c.shortSide ? 58 : 54
        width: c.tall ? c.width - 20 : c.shortSide ? c.width - 98 : Math.min(c.width - 8, contentWidth)
        height: c.tall ? c.modesH : c.shortSide ? c.height - 66 : 40
        currentIndex: c.modes.findIndex(m => m[0] === Store.mode)
        onCurrentIndexChanged: Qt.callLater(() => positionViewAtIndex(currentIndex, ListView.Contain))
        onWidthChanged: Qt.callLater(() => positionViewAtIndex(currentIndex, ListView.Contain))
        delegate: Tap {
            required property var modelData
            label: modelData[1]
            on: modelData[0] === Store.mode
            width: c.side ? ListView.view.width : mt.implicitWidth + 26
            height: 36
            y: c.side ? 0 : 2
            radius: 18
            fill: on ? Qt.rgba(0.5, 0.59, 0.59, 0.28) : "transparent"
            onTapped: Store.set({ mode: modelData[0] })
            Text { id: mt; anchors.centerIn: parent; text: parent.label; color: c.ink; opacity: parent.on || parent.hovered ? 1 : 0.78; elide: Text.ElideRight; width: Math.min(implicitWidth, parent.width - 12); font { pixelSize: 14; weight: parent.on ? Font.DemiBold : Font.Normal } }
        }
        WheelHandler {
            enabled: !c.side
            onWheel: e => list.contentX = Math.max(0, Math.min(list.contentWidth - list.width, list.contentX - (e.angleDelta.y || e.angleDelta.x) / 2))
        }
    }

    Rectangle {
        id: sw
        visible: !c.tiny
        enabled: !c.busy
        radius: 21
        color: c.soft
        height: 42
        width: c.side ? c.width - (c.shortSide ? 16 : 20) : 156
        x: (c.width - width) / 2
        y: c.tall ? list.y + c.modesH + c.air : c.shortSide ? 8 : 102
        Repeater {
            model: [["photo", qsTr("Photo")], ["video", qsTr("Video")]]
            Tap {
                required property var modelData
                required property int index
                label: modelData[1]
                on: Store.category === modelData[0]
                x: 3 + index * width
                y: 3
                width: (sw.width - 6) / 2
                height: 36
                radius: 18
                fill: !on ? "transparent" : Store.light ? "#1b2223" : "white"
                hover: on ? "transparent" : Theme.hover
                onTapped: if (!on) Store.set({ category: modelData[0], mode: Store.bg ? "bg" : modelData[0] })
                Text { anchors.centerIn: parent; text: parent.label; color: parent.on ? (Store.light ? "white" : "#111111") : c.ink; font { pixelSize: 14; weight: Font.DemiBold } }
            }
        }
    }

    // ---- the shutter and its neighbours ----
    readonly property real big: tiny ? 54 : shortSide ? 64 : 72
    readonly property real small: tiny ? 40 : shape.short ? 44 : 48
    // Centre points, per arrangement.
    readonly property var spots: {
        if (tiny) {
            const all = 3 * 40 + 54 + 18, x = width / 2
            let y = (height - all) / 2
            return { mode: [x, y + 20], left: [x, y + 66], shut: [x, y + 119], right: [x, y + 172] }
        }
        if (shortSide) {
            const x = width - 44, y = 50 + (height - 50) / 2
            return { mode: [-99, -99], left: [x, y - 64], shut: [x, y], right: [x, y + 64] }
        }
        if (side) {
            const x = width / 2, y = height - 14 - 132
            return { mode: [-99, -99], shut: [x, y + 36], left: [x - 38, y + 108], right: [x + 38, y + 108] }
        }
        const y = 152 + 36
        return { mode: [-99, -99], left: [width / 2 - 94, y], shut: [width / 2, y], right: [width / 2 + 94, y] }
    }
    component Small: Tap {
        property var at
        property string icon
        width: c.small; height: c.small; radius: c.small / 2
        x: at[0] - width / 2
        y: at[1] - height / 2
        fill: c.soft
        tip: label
        Icon { anchors.centerIn: parent; name: parent.icon; color: c.ink; visible: parent.icon !== "" }
    }
    Small { visible: c.tiny; at: c.spots.mode; icon: Store.video ? "videocam" : "photo_camera"; label: qsTr("Mode"); enabled: !c.busy; onTapped: c.open("modes") }
    Small {
        visible: !c.busy
        at: c.spots.left
        label: qsTr("Captures")
        icon: Store.locked ? "lock" : Store.latest.length ? "" : "photo_library"
        onTapped: c.open("captures")
        Thumb { visible: parent.icon === ""; item: Store.latest[0] || null; pixels: 96; anchors { fill: parent; margins: 1 } }
        // A thick ring in the background's colour makes the square picture round.
        Item {
            visible: parent.icon === ""
            anchors.fill: parent
            clip: true
            Rectangle { anchors { fill: parent; margins: -11 } radius: width / 2; color: "transparent"; border { width: 12; color: Store.light ? "#fffaf0" : "black" } }
        }
        Rectangle { visible: parent.icon === ""; anchors.fill: parent; radius: width / 2; color: "transparent"; border { width: 2; color: c.ink } }
    }
    Small {
        visible: c.busy
        at: c.spots.left
        label: Store.rec && Store.rec.paused ? qsTr("Go on") : qsTr("Pause")
        icon: Store.rec && Store.rec.paused ? "play_arrow" : "pause"
        onTapped: Store.call("pause")
    }
    Tap {
        id: shut
        readonly property bool red: Store.video || Store.bg
        x: c.spots.shut[0] - width / 2
        y: c.spots.shut[1] - height / 2
        width: c.big; height: c.big; radius: c.big / 2
        edge: 4
        edgeColor: c.ink
        hover: "transparent"
        enabled: !Store.trouble || c.busy
        label: c.busy ? qsTr("Stop") : c.count ? qsTr("Cancel the timer") : red ? qsTr("Start") : qsTr("Take photo")
        tip: label + " (" + qsTr("Space") + ")"
        onTapped: c.shoot()
        Rectangle {
            anchors.centerIn: parent
            readonly property real full: c.big - 16
            width: c.busy ? full / 2 : full
            height: width
            radius: c.busy ? 7 : width / 2
            color: shut.red || c.busy ? Theme.rec : c.ink
            scale: shut.pressed ? 0.88 : 1
            Behavior on width { NumberAnimation { duration: Theme.calm } }
            Behavior on scale { NumberAnimation { duration: Theme.calm / 2 } }
            Icon { anchors.centerIn: parent; visible: Store.bg && !c.busy; name: "hide_source" }
        }
    }
    Small { visible: !c.busy && Store.cameras.length > 1; at: c.spots.right; icon: "cameraswitch"; label: qsTr("Next camera"); tip: label + " (C)"; onTapped: c.open("next") }
    Small {
        visible: c.busy && Store.rec.kind === "video"
        at: c.spots.right
        label: qsTr("Take a photo without stopping")
        fill: "transparent"
        edge: 3
        edgeColor: c.ink
        onTapped: Store.call("photo", {})
        Rectangle { anchors.centerIn: parent; width: parent.width - 16; height: width; radius: width / 2; color: c.ink }
    }
    Small { visible: c.busy && Store.rec.kind === "photo"; at: c.spots.right; icon: "minimize"; label: qsTr("Minimise"); onTapped: c.open("minimise") }
}
