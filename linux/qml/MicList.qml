import QtQuick
import FluidCamera

Column {
    id: l
    property bool onCamera: true
    // Shows how loud it is, which opens the microphone: only in a panel that was opened for that.
    property bool meter: false
    readonly property bool listening: meter && visible && Store.mic !== "off" && Store.mics.length > 0 && !Store.rec
    onListeningChanged: Store.call("meter", listening)
    Component.onCompleted: if (listening) Store.call("meter", true)
    Component.onDestruction: if (listening) Store.call("meter", false)
    function pick(id) { Store.setting("mic", id); if (listening) Store.call("meter", true) }
    Opt { width: l.width; onCamera: l.onCamera; icon: "mic"; label: qsTr("Default microphone"); visible: Store.mics.length > 0; on: Store.mic === ""; onTapped: l.pick("") }
    Repeater {
        model: Store.mics
        Opt {
            required property var modelData
            width: l.width
            onCamera: l.onCamera
            icon: "mic"
            label: modelData.name
            on: Store.mic === modelData.id
            onTapped: l.pick(modelData.id)
        }
    }
    Opt { width: l.width; onCamera: l.onCamera; icon: "mic_off"; label: qsTr("No microphone"); on: Store.mic === "off" || !Store.mics.length; onTapped: l.pick("off") }
    Item {
        width: l.width
        height: 18
        visible: (l.meter || (!!Store.rec && l.onCamera)) && Store.mic !== "off" && Store.mics.length > 0
        Accessible.role: Accessible.ProgressBar
        Accessible.name: qsTr("Microphone level")
        Rectangle {
            anchors { left: parent.left; right: parent.right; margins: 10; verticalCenter: parent.verticalCenter }
            height: 6
            radius: 3
            color: l.onCamera ? "#2a3536" : Theme.card2
            Rectangle { height: 6; radius: 3; color: Theme.cam; width: parent.width * Store.level; Behavior on width { NumberAnimation { duration: Theme.calm ? 100 : 0 } } }
        }
    }
}
