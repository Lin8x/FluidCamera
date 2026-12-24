import QtQuick
import FluidCamera

// Everything that can be pressed: by mouse, touch, keyboard and screen reader.
Item {
    id: tap
    property string label
    property string tip
    property bool on: false
    property bool checkable: false
    property color fill: "transparent"
    property color hover: Theme.hover
    property real radius: 10
    property real edge: 0
    property color edgeColor: "transparent"
    readonly property alias pressed: area.pressed
    readonly property alias hovered: area.containsMouse
    // False when something above or below handles the mouse.
    property alias mouse: area.enabled
    signal tapped()

    activeFocusOnTab: true
    opacity: enabled ? 1 : 0.35
    Accessible.role: checkable ? Accessible.CheckBox : Accessible.Button
    Accessible.name: label
    Accessible.checkable: checkable
    Accessible.checked: on
    Accessible.onPressAction: tapped()
    Keys.onReturnPressed: tapped()
    Keys.onEnterPressed: tapped()
    Keys.onSpacePressed: tapped()
    // A focused button gets the space bar; otherwise it is the shutter.
    Keys.onShortcutOverride: e => { if (e.key === Qt.Key_Space) e.accepted = true }

    Rectangle {
        anchors.fill: parent
        radius: tap.radius
        color: tap.fill
        border { width: tap.edge; color: tap.edgeColor }
    }
    Rectangle {
        anchors.fill: parent
        radius: tap.radius
        color: tap.hover
        visible: area.containsMouse && tap.enabled
    }
    Rectangle {
        anchors { fill: parent; margins: -3 }
        radius: tap.radius + 3
        color: "transparent"
        border { width: 2; color: Theme.cam }
        visible: tap.activeFocus
        z: 9
    }
    MouseArea {
        id: area
        anchors.fill: parent
        hoverEnabled: true
        cursorShape: Qt.PointingHandCursor
        onClicked: tap.tapped()
    }
    Timer {
        running: area.containsMouse && !area.pressed && tap.tip !== ""
        interval: 700
        onTriggered: Tip.show(tap, tap.tip)
    }
    onHoveredChanged: if (!hovered) Tip.hide(tap)
    onTapped: Tip.hide(tap)
    Component.onDestruction: Tip.hide(tap)
}
