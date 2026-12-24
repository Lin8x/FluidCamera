import QtQuick
import FluidCamera.Native
import "Layout.js" as Layout

// The scanned pages before they are saved.
Rectangle {
    id: d
    property int at: 0
    property bool corners: false
    signal back()
    signal save()
    signal say(string text)
    color: Theme.bg
    readonly property var shape: Layout.shape(width, height)
    readonly property bool stack: shape.name === "stack" || shape.name === "mid" && width < 700
    readonly property var pages: Store.pages
    readonly property var page: pages[at] || null
    onPagesChanged: if (at >= pages.length) at = Math.max(0, pages.length - 1)
    property int had: 0
    Connections { target: Store; function onPageText(t) { if (t) { Host.copyText(t); d.say(qsTr("The page’s text is copied")) } else d.say(qsTr("No text found on this page")) } }
    function leave() { if (corners) corners = false; else back() }

    Header {
        id: head
        low: d.shape.short
        title: d.corners ? qsTr("Drag the corners onto the page") : d.pages.length ? qsTr("Scan · page %1 of %2").arg(d.at + 1).arg(d.pages.length) : qsTr("Scan")
        onBack: d.leave()
        Btn { visible: d.pages.length > 0; label: d.corners ? qsTr("Done") : qsTr("Save"); onTapped: if (d.corners) edge.apply(); else d.save() }
    }
    Label { visible: !d.pages.length; anchors.centerIn: parent; text: qsTr("No pages. Go back to scan one."); color: Theme.mut }

    Rectangle {
        id: paper
        visible: d.pages.length > 0
        color: Theme.card2
        y: head.height
        width: d.corners ? parent.width : d.stack ? parent.width : parent.width - 270
        height: d.corners ? parent.height - y : d.stack ? (parent.height - y) * 0.48 : parent.height - y
        Image {
            visible: !d.corners
            anchors { fill: parent; margins: 14 }
            asynchronous: true
            cache: false
            fillMode: Image.PreserveAspectFit
            source: d.page ? Host.url(d.page.file) : ""
            retainWhileLoading: true
        }
        Item {
            id: edge
            visible: d.corners
            anchors { fill: parent; margins: 24 }
            property var quad: []
            property string file
            function start() {
                const s = Store.call("page", { at: d.at, shot: true })
                if (!s || s.error) return
                quad = s.quad
                file = s.file
                shot.source = ""
                shot.source = Host.url(file)
                d.corners = true
            }
            function apply() {
                const r = Store.call("page", { at: d.at, quad: quad })
                if (r && r.error) d.say(qsTr("The corners cross. Move them apart"))
                else d.corners = false
            }
            Image {
                id: shot
                cache: false
                fillMode: Image.PreserveAspectFit
                anchors.fill: parent
                readonly property real px: (width - paintedWidth) / 2
                readonly property real py: (height - paintedHeight) / 2
                Canvas {
                    id: lines
                    anchors.fill: parent
                    Connections { target: edge; function onQuadChanged() { lines.requestPaint() } }
                    Connections { target: shot; function onPaintedGeometryChanged() { lines.requestPaint() } }
                    onPaint: {
                        const c = getContext("2d")
                        c.reset()
                        if (edge.quad.length !== 4) return
                        c.beginPath()
                        edge.quad.forEach((q, i) => c[i ? "lineTo" : "moveTo"](shot.px + q[0] * shot.paintedWidth, shot.py + q[1] * shot.paintedHeight))
                        c.closePath()
                        c.fillStyle = "rgba(95,212,208,.22)"
                        c.strokeStyle = "#5fd4d0"
                        c.lineWidth = 3
                        c.fill()
                        c.stroke()
                    }
                }
                Repeater {
                    model: 4
                    Rectangle {
                        id: knob
                        required property int index
                        readonly property var q: edge.quad[index] || [0, 0]
                        function put(x, y) {
                            const l = edge.quad.map(v => v.slice())
                            l[index] = [Math.max(0, Math.min(1, x)), Math.max(0, Math.min(1, y))]
                            edge.quad = l
                        }
                        width: 28; height: 28; radius: 14
                        color: m.pressed ? "#ccffffff" : "#665fd4d0"
                        border { width: activeFocus ? 4 : 3; color: activeFocus ? "white" : Theme.cam }
                        x: shot.px + q[0] * shot.paintedWidth - 14
                        y: shot.py + q[1] * shot.paintedHeight - 14
                        activeFocusOnTab: d.corners
                        Accessible.role: Accessible.Slider
                        Accessible.name: [qsTr("Top left corner"), qsTr("Top right corner"), qsTr("Bottom right corner"), qsTr("Bottom left corner")][index]
                        Keys.onPressed: e => {
                            const s = { [Qt.Key_Left]: [-1, 0], [Qt.Key_Right]: [1, 0], [Qt.Key_Up]: [0, -1], [Qt.Key_Down]: [0, 1] }[e.key]
                            if (s) { put(q[0] + s[0] * 0.005, q[1] + s[1] * 0.005); e.accepted = true }
                        }
                        MouseArea { id: m; anchors { fill: parent; margins: -8 } cursorShape: Qt.SizeAllCursor; preventStealing: true; onPositionChanged: e => { const p = mapToItem(shot, e.x, e.y); knob.put((p.x - shot.px) / shot.paintedWidth, (p.y - shot.py) / shot.paintedHeight) } }
                    }
                }
            }
        }
    }

    Scroller {
        visible: d.pages.length > 0 && !d.corners
        x: d.stack ? 0 : paper.width
        y: d.stack ? paper.y + paper.height : head.height
        width: d.stack ? parent.width : 270
        height: parent.height - y
        pad: 16
        component Head: Label { font.bold: true; bottomPadding: 6; topPadding: 6 }
        component Set: Flow { width: parent.width; spacing: 6; bottomPadding: 8 }
        Head { text: qsTr("Pages") }
        Set {
            Repeater { model: d.pages.length; Btn { required property int index; quiet: index !== d.at; label: String(index + 1); Accessible.name: qsTr("Page %1").arg(index + 1); onTapped: d.at = index } }
            Btn { quiet: true; icon: "add"; label: qsTr("Add"); onTapped: d.back() }
        }
        Head { text: qsTr("Look") }
        Set {
            Repeater {
                model: [["orig", qsTr("Original")], ["auto", qsTr("Auto")], ["gray", qsTr("Grey")], ["bw", qsTr("Black and white")]]
                Btn { required property var modelData; quiet: !d.page || d.page.style !== modelData[0]; label: modelData[1]; onTapped: Store.call("page", { at: d.at, style: modelData[0] }) }
            }
        }
        Head { text: qsTr("This page") }
        Set {
            Btn { quiet: true; icon: "rotate_right"; label: qsTr("Rotate"); onTapped: Store.call("page", { at: d.at, turn: true }) }
            Btn { quiet: true; icon: "crop"; label: qsTr("Corners"); onTapped: edge.start() }
            Btn { quiet: true; visible: Store.can.text; icon: "text_fields"; label: qsTr("Copy text"); onTapped: { d.say(qsTr("Reading the page…")); Store.call("page", { at: d.at, text: true }) } }
            Btn { quiet: true; icon: "delete"; label: qsTr("Delete"); onTapped: Store.call("page", { at: d.at, "delete": true }) }
        }
    }
}
