import QtQuick
import FluidCamera

// A settings line that is on or off.
Tap {
    id: s
    property string sub
    signal toggled(bool on)
    width: parent ? parent.width : 0
    implicitHeight: line.implicitHeight
    radius: 6
    hover: Theme.card2
    checkable: true
    onTapped: toggled(!on)
    Row1 {
        id: line
        width: parent.width
        label: s.label
        sub: s.sub
        Rectangle {
            width: 44
            height: 26
            radius: 13
            color: s.on ? Theme.acc : Theme.card2
            border { width: 2; color: s.on ? Theme.acc : Theme.mut }
            Rectangle {
                width: 16
                height: 16
                radius: 8
                y: 5
                x: s.on ? 23 : 5
                color: s.on ? Theme.onacc : Theme.mut
                Behavior on x { NumberAnimation { duration: Theme.calm } }
            }
        }
    }
}
