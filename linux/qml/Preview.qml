import QtQuick
import QtQuick.Shapes
import FluidCamera.Native
import "Layout.js" as Layout

// The live picture with everything that is drawn over it.
Item {
    id: p
    property int count: 0
    readonly property real ratio: Store.doc ? main.ratio : Layout.RATIOS[Store.shape][1]
    readonly property bool side: Store.dual === 2 && !Store.doc
    signal codeTapped()

    Rectangle { anchors.fill: parent; color: "#111111"; radius: 4 }
    VideoView {
        id: main
        source: 0
        width: p.side ? parent.width / 2 - 1 : parent.width
        height: parent.height
        zoom: Store.zoom
        mirror: !!Store.settings.mirror && !Store.doc
        Behavior on zoom { NumberAnimation { duration: Theme.calm; easing.type: Easing.OutQuad } }
    }
    Rectangle {
        visible: Store.dual > 0 && !Store.doc && second.live
        color: p.side ? "transparent" : "white"
        radius: p.side ? 0 : 2
        x: p.side ? parent.width / 2 + 1 : parent.width * 0.7 - 2
        y: p.side ? 0 : parent.height * 0.05 - 2
        width: p.side ? parent.width / 2 - 1 : parent.width * 0.27 + 4
        height: p.side ? parent.height : parent.width * 0.27 * 9 / 16 + 4
        VideoView { id: second; source: 1; anchors { fill: parent; margins: p.side ? 0 : 2 } }
    }
    FrameArt { anchors.fill: parent; visible: frame !== "" && !Store.bg && !Store.doc; frame: Store.frame }

    Item {
        anchors.fill: parent
        visible: !!Store.settings.grid
        Repeater {
            model: 4
            Rectangle {
                required property int index
                readonly property bool down: index < 2
                color: "#88ffffff"
                x: down ? parent.width * (index + 1) / 3 : 0
                y: down ? 0 : parent.height * (index - 1) / 3
                width: down ? 1 : parent.width
                height: down ? parent.height : 1
            }
        }
    }

    // The page's outline. Its corners are in the whole picture's measure, so zoom moves them outwards.
    Shape {
        anchors.fill: parent
        visible: Store.doc && !!Store.page
        preferredRendererType: Shape.CurveRenderer
        ShapePath {
            strokeColor: Theme.cam
            strokeWidth: 4
            joinStyle: ShapePath.RoundJoin
            fillColor: "#445fd4d0"
            PathPolyline {
                path: {
                    if (!Store.page) return []
                    const l = Store.page.map(c => Qt.point(((c[0] - 0.5) * Store.zoom + 0.5) * p.width, ((c[1] - 0.5) * Store.zoom + 0.5) * p.height))
                    return l.concat([l[0]])
                }
            }
        }
    }

    Rectangle {
        id: badge
        readonly property string text: Store.rec ? Store.recText
            : Store.doc ? (Store.page ? qsTr("Page found") : qsTr("Looking for the edges…"))
            : Store.mode === "night" ? qsTr("Hold still: 8 shots become one")
            : Store.mode === "slow" && Store.cam ? qsTr("%1 fps · plays %2× slower").arg(120).arg(4) : ""
        visible: text !== ""
        anchors { top: parent.top; topMargin: 10; horizontalCenter: parent.horizontalCenter }
        color: Store.rec ? "#c62a20" : "#a6000000"
        radius: 14
        height: 28
        width: Math.min(parent.width - 8, r.implicitWidth + 24)
        clip: true
        Row {
            id: r
            anchors.centerIn: parent
            spacing: 7
            Rectangle {
                visible: !!Store.rec
                width: 8; height: 8; radius: 4
                anchors.verticalCenter: parent.verticalCenter
                opacity: Store.rec && Store.rec.paused ? 0.3 : Store.seconds % 2 ? 0.5 : 1
            }
            Text { text: badge.text; color: "white"; font { pixelSize: 13; weight: Font.DemiBold; features: { "tnum": 1 } } }
        }
        Accessible.role: Accessible.StaticText
        Accessible.name: text
    }
    Tap {
        visible: !Store.rec && !!Store.code && Store.mode === "photo"
        anchors { top: parent.top; topMargin: 10; horizontalCenter: parent.horizontalCenter }
        label: (Store.code || "").replace(/^https?:\/\//, "")
        fill: "#c7101617"
        radius: 17
        height: 34
        width: Math.min(260, parent.width - 16, code.implicitWidth + 48)
        onTapped: p.codeTapped()
        Icon { id: qi; name: "qr_code_2"; size: 18; x: 12; anchors.verticalCenter: parent.verticalCenter }
        Text { id: code; text: parent.label; textFormat: Text.PlainText; color: "white"; elide: Text.ElideRight; maximumLineCount: 1; font { pixelSize: 13; weight: Font.DemiBold } anchors { left: qi.right; leftMargin: 6; right: parent.right; rightMargin: 12; verticalCenter: parent.verticalCenter } }
    }

    Text {
        anchors.centerIn: parent
        visible: p.count > 0
        text: p.count
        color: "white"
        style: Text.Outline
        styleColor: "#66000000"
        font.pixelSize: Math.min(96, parent.height * 0.5)
        Accessible.role: Accessible.AlertMessage
        Accessible.name: text
    }
    Rectangle {
        id: flash
        anchors.fill: parent
        color: "white"
        opacity: 0
        NumberAnimation { id: fade; target: flash; property: "opacity"; from: 0.9; to: 0; duration: 220 }
        Connections { target: Store; function onFlash() { if (Theme.calm) fade.restart() } }
    }
    readonly property alias live: main.live
}
