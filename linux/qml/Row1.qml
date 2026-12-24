import QtQuick
import FluidCamera

// One line on a settings page: a text, a smaller text, and a control at the end.
Item {
    id: r
    property string label
    property string sub
    default property alias control: end.data
    width: parent ? parent.width : 0
    implicitHeight: Math.max(54, col.implicitHeight + 16)
    Column {
        id: col
        anchors { left: parent.left; leftMargin: 6; right: end.left; rightMargin: 14; verticalCenter: parent.verticalCenter }
        Label { width: parent.width; text: r.label; size: 15 }
        Label { width: parent.width; visible: r.sub !== ""; text: r.sub; size: 13; color: Theme.mut }
    }
    Item { id: end; width: childrenRect.width; height: childrenRect.height; anchors { right: parent.right; rightMargin: 6; verticalCenter: parent.verticalCenter } }
    Rectangle { width: parent.width; height: 1; color: Theme.line; anchors.bottom: parent.bottom }
}
