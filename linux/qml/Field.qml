import QtQuick
import FluidCamera
import QtQuick.Templates as T

T.TextField {
    id: f
    property bool secret: false
    implicitHeight: 46
    leftPadding: 14
    rightPadding: 14
    verticalAlignment: Text.AlignVCenter
    echoMode: secret ? TextInput.Password : TextInput.Normal
    inputMethodHints: secret ? Qt.ImhSensitiveData | Qt.ImhNoPredictiveText : Qt.ImhNone
    color: Theme.ink
    selectionColor: Theme.acc
    selectedTextColor: Theme.onacc
    font.pixelSize: 16
    background: Rectangle { radius: 10; color: Theme.bg; border { width: f.activeFocus ? 2 : 1; color: f.activeFocus ? Theme.acc : Theme.mut } }
}
