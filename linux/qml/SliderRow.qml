import QtQuick
import FluidCamera
import QtQuick.Templates as T

Item {
    id: r
    property string label
    property alias value: s.value
    signal moved(int v)
    implicitHeight: 38
    Label { id: l; text: r.label; color: "#e6eeed"; width: 88; elide: Text.ElideRight; wrapMode: Text.NoWrap; anchors.verticalCenter: parent.verticalCenter }
    T.Slider {
        id: s
        anchors { left: l.right; leftMargin: 8; right: n.left; rightMargin: 8; verticalCenter: parent.verticalCenter }
        height: 28
        from: 0
        to: 100
        stepSize: 1
        Accessible.name: r.label
        onMoved: r.moved(Math.round(value))
        background: Rectangle {
            y: s.height / 2 - 2
            width: s.width
            height: 4
            radius: 2
            color: "#2a3536"
            Rectangle { width: s.visualPosition * parent.width; height: 4; radius: 2; color: Theme.cam }
        }
        handle: Rectangle {
            x: s.visualPosition * (s.width - width)
            y: (s.height - height) / 2
            width: 18
            height: 18
            radius: 9
            color: s.pressed ? "white" : Theme.cam
            border { width: s.activeFocus ? 2 : 0; color: "white" }
        }
    }
    Label { id: n; text: Math.round(s.value); color: "#e6eeed"; width: 28; horizontalAlignment: Text.AlignRight; anchors { right: parent.right; verticalCenter: parent.verticalCenter } }
}
