import QtQuick
import FluidCamera

// One line in a list of choices.
Tap {
    id: o
    property string icon
    property string sub
    property bool onCamera: true
    property bool mark: true
    property color ink: onCamera ? "#e6eeed" : Theme.ink
    implicitHeight: Math.max(46, col.implicitHeight + 10)
    fill: on ? (onCamera ? Qt.rgba(0.37, 0.83, 0.82, 0.17) : Theme.accbg) : "transparent"
    Icon { id: i; visible: o.icon !== ""; name: o.icon; color: o.ink; anchors { left: parent.left; leftMargin: 10; verticalCenter: parent.verticalCenter } }
    Column {
        id: col
        anchors { left: o.icon ? i.right : parent.left; leftMargin: o.icon ? 12 : 10; right: c.visible ? c.left : parent.right; rightMargin: 10; verticalCenter: parent.verticalCenter }
        Label { width: parent.width; text: o.label; color: o.ink; font.weight: o.on && !o.onCamera ? Font.DemiBold : Font.Normal; elide: Text.ElideRight; maximumLineCount: 2 }
        Label { width: parent.width; visible: o.sub !== ""; text: o.sub; size: 13; color: o.ink; opacity: 0.72 }
    }
    Icon { id: c; visible: o.on && o.mark; name: "check"; size: 18; color: o.ink; anchors { right: parent.right; rightMargin: 10; verticalCenter: parent.verticalCenter } }
}
