import QtQuick
import FluidCamera

// A column that scrolls when it has to, with a thin bar to show it.
Flickable {
    id: f
    default property alias items: col.data
    property real pad: 0
    property real gap: 0
    readonly property alias column: col
    contentWidth: width
    contentHeight: col.implicitHeight + 2 * pad
    clip: true
    boundsBehavior: Flickable.StopAtBounds
    flickableDirection: Flickable.VerticalFlick
    interactive: contentHeight > height
    Column { id: col; x: f.pad; y: f.pad; width: f.width - 2 * f.pad; spacing: f.gap }
    Rectangle {
        parent: f
        z: 5
        visible: f.interactive
        anchors { right: parent.right; rightMargin: 2 }
        width: 4
        radius: 2
        color: Theme.hover
        height: Math.max(24, f.height * f.visibleArea.heightRatio)
        y: f.visibleArea.yPosition * f.height
    }
    WheelHandler {
        acceptedDevices: PointerDevice.Mouse | PointerDevice.TouchPad
        onWheel: e => f.contentY = Math.max(0, Math.min(f.contentHeight - f.height, f.contentY - (e.pixelDelta.y || e.angleDelta.y / 2)))
    }
    // Keeps a control in view when it is reached with the Tab key.
    readonly property Item focused: Window.activeFocusItem
    onFocusedChanged: {
        for (let p = focused; p; p = p.parent) {
            if (p !== col)
                continue
            const y = focused.mapToItem(col, 0, 0).y + pad
            if (y < contentY) contentY = Math.max(0, y - 12)
            else if (y + focused.height > contentY + height) contentY = Math.min(contentHeight - height, y + focused.height - height + 12)
        }
    }
}
