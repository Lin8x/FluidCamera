import QtQuick
import FluidCamera
import QtQuick.Templates as T

// A choice from a short list. `options` is [[value, text], …].
Tap {
    id: p
    property var options: []
    property var value
    signal picked(var v)
    readonly property string text: (options.find(o => o[0] === value) || ["", ""])[1]
    implicitWidth: Math.min(220, t.implicitWidth + 46)
    implicitHeight: 40
    radius: 8
    fill: Theme.card
    edge: 1
    edgeColor: Theme.line
    Accessible.role: Accessible.ComboBox
    Accessible.description: text
    onTapped: pop.open()
    Keys.onDownPressed: pop.open()
    Text { id: t; text: p.text; color: Theme.ink; font.pixelSize: 14; elide: Text.ElideRight; anchors { left: parent.left; leftMargin: 12; right: parent.right; rightMargin: 30; verticalCenter: parent.verticalCenter } }
    Text { text: "▾"; color: Theme.mut; font.pixelSize: 14; anchors { right: parent.right; rightMargin: 12; verticalCenter: parent.verticalCenter } }
    T.Popup {
        id: pop
        margins: 8
        y: p.height + 4
        x: p.width - width
        width: Math.max(p.width, 180)
        height: Math.min(p.options.length * 46 + 12, p.Window.height - 16)
        padding: 6
        focus: true
        closePolicy: T.Popup.CloseOnEscape | T.Popup.CloseOnPressOutside
        background: Rectangle { color: Theme.card; radius: 10; border { width: 1; color: Theme.line } }
        contentItem: ListView {
            id: list
            clip: true
            focus: true
            model: p.options
            boundsBehavior: Flickable.StopAtBounds
            keyNavigationEnabled: true
            delegate: Opt {
                required property var modelData
                required property int index
                width: ListView.view.width
                label: modelData[1]
                onCamera: false
                on: modelData[0] === p.value
                onTapped: { pop.close(); p.picked(modelData[0]) }
            }
        }
        onOpened: { list.currentIndex = Math.max(0, p.options.findIndex(o => o[0] === p.value)); if (list.currentItem) list.currentItem.forceActiveFocus() }
        onClosed: p.forceActiveFocus()
    }
}
