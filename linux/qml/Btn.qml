import QtQuick
import FluidCamera

Tap {
    id: b
    property bool quiet: false
    property bool onCamera: false
    property string icon
    readonly property color ink: onCamera ? (quiet ? "white" : "#00312f") : quiet ? Theme.ink : Theme.onacc
    fill: onCamera ? (quiet ? "#2b3637" : Theme.cam) : quiet ? Theme.card2 : Theme.acc
    radius: height / 2
    implicitHeight: 40
    implicitWidth: r.implicitWidth + 32
    Row {
        id: r
        anchors.centerIn: parent
        spacing: 7
        Icon { visible: b.icon !== ""; name: b.icon; size: 18; color: b.ink; anchors.verticalCenter: parent.verticalCenter }
        Text {
            text: b.label
            color: b.ink
            font { pixelSize: 14; weight: Font.DemiBold }
            elide: Text.ElideRight
            width: Math.min(implicitWidth, b.width - 24 - (b.icon ? 25 : 0))
            anchors.verticalCenter: parent.verticalCenter
        }
    }
}
