import QtQuick
import FluidCamera

// Asks for the PIN or password.
Item {
    id: l
    property bool off: false
    property int wait: 0
    property bool checking: false
    property string note
    signal opened()
    readonly property bool pin: Store.lock !== "password"
    onVisibleChanged: if (visible) { f.text = ""; note = ""; f.forceActiveFocus() }
    function go() {
        if (!f.text || wait > 0 || checking) return
        checking = true
        Store.call("unlock", { secret: f.text, off: l.off })
        f.text = ""
    }
    Connections {
        target: Store
        enabled: l.checking
        function onLockAnswer(v) {
            l.checking = false
            if (v.right) { l.note = ""; l.opened() }
            else if (v.wait) { l.wait = v.wait; l.note = "" }
            else l.note = v.left === 1 ? qsTr("Wrong. 1 more try before you have to wait") : qsTr("Wrong. %1 more tries before you have to wait").arg(v.left)
        }
    }
    Timer { running: l.wait > 0; repeat: true; interval: 1000; onTriggered: l.wait-- }
    Scroller {
        anchors.centerIn: parent
        width: Math.min(340, parent.width - 24)
        height: Math.min(parent.height, contentHeight)
        gap: 10
        Icon { visible: l.height > 260; name: "lock"; color: Theme.ink; anchors.horizontalCenter: parent.horizontalCenter }
        Label { width: parent.width; horizontalAlignment: Text.AlignHCenter; size: 17; font.bold: true; text: l.off ? (l.pin ? qsTr("Enter your PIN to turn the lock off") : qsTr("Enter your password to turn the lock off")) : l.pin ? qsTr("Enter your PIN") : qsTr("Enter your password") }
        Field { id: f; width: parent.width; secret: true; enabled: l.wait === 0; maximumLength: l.pin ? 12 : 64; horizontalAlignment: Text.AlignHCenter; Accessible.name: l.pin ? qsTr("PIN") : qsTr("Password"); inputMethodHints: l.pin ? Qt.ImhDigitsOnly | Qt.ImhSensitiveData : Qt.ImhSensitiveData; onAccepted: l.go(); onTextEdited: l.note = "" }
        Label { width: parent.width; horizontalAlignment: Text.AlignHCenter; color: Theme.mut; text: l.wait > 0 ? qsTr("Too many tries. Wait %1").arg(Store.duration(l.wait)) : l.checking ? qsTr("Checking…") : l.note || rules.counter(f.text, l.pin) }
        Btn { anchors.horizontalCenter: parent.horizontalCenter; enabled: f.text !== "" && l.wait === 0 && !l.checking; label: l.off ? qsTr("Turn off") : qsTr("Unlock"); onTapped: l.go() }
    }
    LockRules { id: rules }
}
