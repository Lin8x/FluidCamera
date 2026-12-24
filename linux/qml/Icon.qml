import QtQuick
import "Icons.js" as Icons

Text {
    property string name
    property real size: 24
    text: Icons.map[name] || ""
    font.family: "Material Symbols Rounded"
    font.pixelSize: size
    width: size
    height: size
    horizontalAlignment: Text.AlignHCenter
    verticalAlignment: Text.AlignVCenter
    color: "white"
    Accessible.ignored: true
}
