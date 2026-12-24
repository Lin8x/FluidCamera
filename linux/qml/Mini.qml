import QtQuick
import FluidCamera
import FluidCamera.Native
import "Layout.js" as Layout

// The tiny live view above other windows while a background capture runs.
Window {
    id: m
    signal restore()
    signal hide()
    flags: Qt.Tool | Qt.FramelessWindowHint | Qt.WindowStaysOnTopHint | Qt.WindowDoesNotAcceptFocus
    title: qsTr("FluidCamera mini preview")
    color: "white"
    readonly property real ratio: Layout.RATIOS[Store.shape][1]
    width: ratio >= 1 ? 212 : 120
    height: Math.round((width - 4) / ratio) + 4
    x: Screen.virtualX + Screen.width - width - 24
    y: Screen.virtualY + 24
    VideoView { id: v; source: 0; zoom: Store.zoom; mirror: !!Store.settings.mirror; anchors { fill: parent; margins: 2 } }
    Rectangle {
        x: 8; y: 8
        height: 20
        width: t.implicitWidth + 16
        radius: 10
        color: "#c62a20"
        Text { id: t; anchors.centerIn: parent; text: Store.recText; color: "white"; font { pixelSize: 12; weight: Font.DemiBold } }
    }
    MouseArea {
        anchors.fill: parent
        cursorShape: Qt.OpenHandCursor
        property point from
        onPressed: e => from = Qt.point(e.x, e.y)
        onPositionChanged: e => { if (pressed && Math.abs(e.x - from.x) + Math.abs(e.y - from.y) > 6) m.startSystemMove() }
        onDoubleClicked: m.restore()
        onClicked: m.restore()
    }
    RoundButton { anchors { right: parent.right; top: parent.top; margins: 4 } width: 26; height: 26; iconSize: 16; fill: "#aa000000"; icon: "close"; label: qsTr("Hide preview"); tip: ""; onTapped: m.hide() }
}
