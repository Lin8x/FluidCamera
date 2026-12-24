pragma Singleton
import QtQuick
import FluidCamera.Native

// The mockup's colours. The camera is always black; other screens follow the desktop's light or dark.
QtObject {
    readonly property bool dark: Host.dark
    readonly property color bg: dark ? "#0c1112" : "#eef3f2"
    readonly property color ink: dark ? "#e2ebea" : "#0f1615"
    readonly property color mut: dark ? "#9db0ae" : "#4a5958"
    readonly property color card: dark ? "#172021" : "#ffffff"
    readonly property color card2: dark ? "#1f2a2b" : "#e3ecea"
    readonly property color line: dark ? "#2a3536" : "#d3dedc"
    readonly property color acc: dark ? "#5fd4d0" : "#00696a"
    readonly property color onacc: dark ? "#00312f" : "#ffffff"
    readonly property color accbg: dark ? "#11403e" : "#c4ecea"
    readonly property color cam: "#5fd4d0"
    readonly property color rec: "#ff4b3e"
    readonly property color hover: Qt.rgba(0.5, 0.59, 0.59, 0.22)
    readonly property int calm: Host.calm ? 0 : 160
}
