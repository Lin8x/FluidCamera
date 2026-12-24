import QtQuick
import FluidCamera
import "Zoom.js" as Zoom

// Lets a picture or video be looked at closely: wheel, touchpad, two fingers, buttons and dragging.
// What is shown goes inside and fills `pane`.
Item {
    id: s
    property real ratio: 16 / 9
    property bool video: false
    property bool usable: true
    // Room for the video's progress bar.
    property real pillGap: 8
    readonly property var size: Zoom.fit(ratio > 0 ? ratio : 1, Math.max(1, width), Math.max(1, height))
    property real by: 1
    property real px: 0
    property real py: 0
    readonly property bool zoomed: by > 1
    readonly property alias hovered: hand.containsMouse
    default property alias content: pane.data
    signal clicked()
    clip: true

    Item {
        id: pane
        width: s.size.w * s.by
        height: s.size.h * s.by
        x: (s.width - width) / 2 + s.px * s.size.w
        y: (s.height - height) / 2 + s.py * s.size.h
    }

    function now() { return { z: by, x: px, y: py } }
    function put(v) { by = v.z; px = v.x; py = v.y }
    function centred(x, y) { return Qt.point(x - width / 2, y - height / 2) }
    // The next picture starts here, at once.
    function reset() { glide.stop(); put({ z: 1, x: 0, y: 0 }) }
    function settle() { glide.complete(); put(Zoom.limit(now(), size, width, height)) }
    onSizeChanged: settle()
    onWidthChanged: settle()
    onHeightChanged: settle()

    /** Zooms around a point (from the centre); `soft` glides there. */
    function to(value, point, soft) {
        if (!usable) return
        glide.complete()
        const v = Zoom.at(now(), value, point, point, size, width, height)
        if (!soft || !Theme.calm) return put(v)
        gz.to = v.z; gx.to = v.x; gy.to = v.y
        glide.start()
    }
    function closer() { to(by * Zoom.STEP, Qt.point(0, 0), true) }
    function further() { to(by / Zoom.STEP, Qt.point(0, 0), true) }
    function fit() { to(1, Qt.point(0, 0), true) }
    ParallelAnimation {
        id: glide
        NumberAnimation { id: gz; target: s; property: "by"; duration: Theme.calm; easing.type: Easing.OutQuad }
        NumberAnimation { id: gx; target: s; property: "px"; duration: Theme.calm; easing.type: Easing.OutQuad }
        NumberAnimation { id: gy; target: s; property: "py"; duration: Theme.calm; easing.type: Easing.OutQuad }
    }

    MouseArea {
        id: hand
        property point from
        property var start
        property bool dragged: false
        anchors.fill: parent
        hoverEnabled: true
        acceptedButtons: Qt.LeftButton | Qt.MiddleButton
        cursorShape: s.zoomed ? (pressed ? Qt.ClosedHandCursor : Qt.OpenHandCursor) : s.video ? Qt.PointingHandCursor : Qt.ArrowCursor
        onPressed: e => {
            dragged = false
            if (e.button === Qt.MiddleButton) return s.fit()
            glide.complete()
            from = Qt.point(e.x, e.y)
            start = s.now()
        }
        onPositionChanged: e => {
            if (!(pressedButtons & Qt.LeftButton) || pinch.active) return
            const dx = e.x - from.x, dy = e.y - from.y
            if (Math.abs(dx) + Math.abs(dy) > 6) dragged = true
            if (dragged && s.zoomed)
                s.put(Zoom.limit({ z: s.by, x: start.x + dx / s.size.w, y: start.y + dy / s.size.h }, s.size, s.width, s.height))
        }
        onClicked: e => { if (e.button === Qt.LeftButton && !dragged) s.clicked() }
        onDoubleClicked: e => {
            if (e.button !== Qt.LeftButton) return
            if (s.video) s.clicked()
            else if (s.zoomed) s.fit()
            else s.to(Zoom.DOUBLE, s.centred(e.x, e.y), true)
        }
    }
    WheelHandler {
        acceptedDevices: PointerDevice.Mouse | PointerDevice.TouchPad
        onWheel: e => s.to(s.by * Math.exp((e.pixelDelta.y || e.angleDelta.y) / 480), s.centred(e.x, e.y), false)
    }
    PinchHandler {
        id: pinch
        property var start
        property point from
        target: null
        function follow() {
            if (active && start && s.usable)
                s.put(Zoom.at(start, start.z * activeScale, from, s.centred(centroid.position.x, centroid.position.y), s.size, s.width, s.height))
        }
        onActiveChanged: {
            hand.dragged = true
            if (!active) return start = null
            glide.complete()
            from = s.centred(centroid.position.x, centroid.position.y)
            start = s.now()
        }
        onActiveScaleChanged: follow()
        onCentroidChanged: follow()
    }

    Rectangle {
        id: pill
        visible: s.usable
        z: 3
        anchors { right: parent.right; rightMargin: 10; bottom: parent.bottom; bottomMargin: s.pillGap }
        width: row.width
        height: 38
        radius: 19
        color: "#cc101617"
        Row {
            id: row
            component Part: Tap {
                property string mark
                height: 38
                width: 38
                radius: 19
                tip: label
                Text { anchors.centerIn: parent; text: parent.mark; color: "white"; font { pixelSize: parent.width > 40 ? 13 : 20; weight: Font.DemiBold } }
            }
            Part { mark: "−"; label: qsTr("Zoom out"); tip: label + " (−)"; enabled: s.zoomed; onTapped: s.further() }
            Part { width: 50; mark: Zoom.text(s.by, qsTr("Fit")); label: qsTr("Fit to window"); tip: label + " (0)"; Accessible.description: mark; onTapped: s.fit() }
            Part { mark: "+"; label: qsTr("Zoom in"); tip: label + " (+)"; enabled: s.by < Zoom.MAX; onTapped: s.closer() }
        }
    }
}
