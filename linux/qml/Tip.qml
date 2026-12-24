pragma Singleton
import QtQuick

// The one tooltip. Main.qml draws it.
QtObject {
    property Item over: null
    property string text
    function show(item, t) { text = t; over = item }
    function hide(item) { if (over === item) over = null }
}
