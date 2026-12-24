import QtQuick
import FluidCamera

Item {
    id: h
    property string title
    property bool low: false
    default property alias extra: end.data
    signal back()
    width: parent ? parent.width : 0
    height: low ? 44 : 52
    RoundButton { id: b; x: 8; anchors.verticalCenter: parent.verticalCenter; icon: "arrow_back"; ink: Theme.ink; label: qsTr("Back"); tip: label + " (Esc)"; onTapped: h.back() }
    Label { text: h.title; size: 19; font.bold: true; elide: Text.ElideRight; maximumLineCount: 1; wrapMode: Text.NoWrap; anchors { left: b.right; leftMargin: 6; right: end.left; rightMargin: 8; verticalCenter: parent.verticalCenter } Accessible.role: Accessible.Heading; Accessible.name: text }
    Row { id: end; spacing: 6; anchors { right: parent.right; rightMargin: 8; verticalCenter: parent.verticalCenter } }
}
