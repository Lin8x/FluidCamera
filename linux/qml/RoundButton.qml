import QtQuick
import FluidCamera

// An icon on the camera screen or in a header.
Tap {
    id: b
    property string icon
    property string value
    property color ink: "white"
    property real iconSize: 24
    implicitWidth: 44
    implicitHeight: 44
    radius: height / 2
    tip: label
    Icon { anchors.centerIn: parent; name: b.icon; size: b.iconSize; color: b.ink }
    Rectangle {
        visible: b.value !== ""
        anchors { right: parent.right; bottom: parent.bottom; rightMargin: 1; bottomMargin: 1 }
        width: v.implicitWidth + 4
        height: 13
        radius: 4
        color: Store.light ? "#fffaf0" : "black"
        Text { id: v; anchors.centerIn: parent; text: b.value; color: b.ink; font { pixelSize: 11; bold: true } }
    }
}
