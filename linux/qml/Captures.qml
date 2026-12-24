import QtQuick
import FluidCamera
import FluidCamera.Native
import "Layout.js" as Layout

Rectangle {
    id: g
    property string tab: "all"
    // The chosen capture, by its file, so it stays chosen when the list changes.
    property string path
    property bool open: false
    signal back()
    signal say(string text)
    signal edit(var item)
    color: Theme.bg
    readonly property var shape: Layout.shape(width, height)
    readonly property var list: Store.captures.filter(c => tab === "all" ? c.kind !== "bg" : c.kind === tab)
    readonly property var item: list.find(c => c.path === path) || null
    readonly property bool viewing: !!item && (shape.two || open)
    readonly property bool solo: !shape.two && viewing
    onViewingChanged: stage.reset()
    onListChanged: Qt.callLater(choose)
    onTabChanged: { stage.reset(); open = false; Qt.callLater(choose) }
    // After a change of the list: the first one when nothing that is still there is chosen.
    function choose() {
        if (list.some(c => c.path === path)) return
        open = false
        path = shape.two && list.length ? list[0].path : ""
    }
    onPathChanged: { stage.reset(); sharp.wanted = false; player.playing = false; player.on = false; Store.call("unplay") }
    Component.onCompleted: if (!Store.locked) Store.refresh()
    Component.onDestruction: Store.call("unplay")

    function show(c) { tab = c.kind === "bg" ? "bg" : "all"; path = c.path; open = true }
    function step(n) {
        const i = list.findIndex(c => c.path === path) + n
        if (list[i]) { path = list[i].path; grid.positionViewAtIndex(i, GridView.Contain) }
    }
    // Esc looks at the whole picture first, then goes back.
    function stepBack() { if (viewing && stage.zoomed) stage.fit(); else leave() }
    readonly property alias zoomer: stage
    readonly property alias playing: player.playing
    readonly property alias canSharpen: sharp.more
    readonly property bool sharper: sharp.status === Image.Ready
    readonly property bool pillClear: !bar.visible || stage.pillGap >= stage.height - bar.y + 10
    function leave() { if (solo) open = false; else back() }
    function trash() {
        if (!item) return
        const i = list.findIndex(c => c.path === path), next = list[i + 1] || list[i - 1]
        const r = Store.call("trash", [path])
        if (r && r.error) return say(Store.windows ? qsTr("Couldn’t move it to the Recycle Bin") : qsTr("Couldn’t move it to the trash"))
        if (next && shape.two) path = next.path
        else open = false
        Store.refresh()
        say(Store.windows ? qsTr("Moved to the Recycle Bin") : qsTr("Moved to the trash"))
    }
    function move(paths) {
        const r = Store.call("move", paths)
        Store.refresh()
        say(r && r.error ? qsTr("Couldn’t move it: %1").arg(r.error) : qsTr("Moved to %1").arg(Store.tidy(Store.settings.videos).replace(/\/FluidCamera$/, "")))
    }

    Header {
        id: head
        low: g.shape.short
        title: g.solo ? Store.when(g.item.time) : qsTr("Captures")
        onBack: g.leave()
        Btn {
            readonly property var all: Store.captures.filter(c => c.kind === "bg")
            visible: g.tab === "bg" && !g.solo && all.length > 0
            quiet: true
            label: qsTr("Move all to Videos")
            onTapped: g.move(all.map(c => c.path))
        }
    }

    LockPane {
        visible: Store.locked
        anchors { fill: parent; topMargin: head.height }
        onOpened: Store.refresh()
    }

    ListView {
        id: tabs
        visible: !Store.locked && !g.solo
        orientation: ListView.Horizontal
        x: 10
        y: head.height
        width: parent.width - 20
        height: 44
        spacing: 4
        clip: true
        model: [["all", qsTr("All")], ["photo", qsTr("Photos")], ["video", qsTr("Videos")], ["scan", qsTr("Scans")], ["bg", qsTr("Background")]]
        delegate: Tap {
            required property var modelData
            label: modelData[1]
            on: g.tab === modelData[0]
            width: tt.implicitWidth + 28
            height: 36
            radius: 18
            fill: on ? Theme.accbg : "transparent"
            edge: 1
            edgeColor: on ? Theme.acc : Theme.line
            onTapped: g.tab = modelData[0]
            Text { id: tt; anchors.centerIn: parent; text: parent.label; color: Theme.ink; font { pixelSize: 14; weight: parent.on ? Font.DemiBold : Font.Normal } }
        }
    }

    GridView {
        id: grid
        visible: !Store.locked && !g.solo
        x: 10
        y: tabs.y + tabs.height
        width: g.shape.two && g.viewing ? Math.min(g.width * 0.38, 420) - 10 : g.width - 20
        height: parent.height - y
        clip: true
        boundsBehavior: Flickable.StopAtBounds
        readonly property int across: Math.max(1, Math.floor(width / (g.shape.two ? 116 : 138)))
        cellWidth: Math.floor(width / across)
        cellHeight: Math.round((cellWidth - 6) * 10 / 16) + 6
        model: g.list
        reuseItems: true
        cacheBuffer: 400
        delegate: Tap {
            required property var modelData
            width: grid.cellWidth - 6
            height: grid.cellHeight - 6
            radius: 6
            on: g.shape.two && modelData.path === g.path
            label: ({ photo: qsTr("Photo"), video: qsTr("Video"), scan: qsTr("Scan"), bg: qsTr("Background capture") })[modelData.kind] + ", " + Store.when(modelData.time)
            onTapped: { g.path = modelData.path; g.open = true }
            Thumb { anchors.fill: parent; item: parent.modelData }
            Rectangle { anchors.fill: parent; visible: parent.on; color: "transparent"; border { width: 3; color: Theme.acc } }
        }
    }
    Label { visible: grid.visible && !g.list.length; anchors.centerIn: parent; text: qsTr("Nothing here yet."); color: Theme.mut }

    // ---- the chosen one ----
    Rectangle {
        id: view
        visible: !Store.locked && g.viewing
        color: "black"
        x: g.shape.two ? grid.x + grid.width + 6 : 0
        y: g.solo ? head.height : grid.y
        width: parent.width - x - (info.visible ? info.width : 0)
        height: parent.height - y
        Zoomer {
            id: stage
            anchors { left: parent.left; right: parent.right; top: parent.top; bottom: acts.top }
            video: !!g.item && g.item.video
            usable: player.on || big.status === Image.Ready
            pillGap: player.on ? 36 : 8
            property real shown: 16 / 9
            ratio: player.on ? player.ratio : shown
            onClicked: if (video) play.toggle()
            Image {
                id: big
                anchors.fill: parent
                visible: !player.on
                readonly property string file: !g.item ? "" : g.item.thumb ? g.item.thumb : g.item.pdf || g.item.video ? "" : g.item.path
                // Sized for the screen, not the window, so that resizing never loads it again.
                readonly property int most: Math.min(2560, Math.ceil(Math.max(Screen.width, Screen.height) * Screen.devicePixelRatio))
                source: file && g.viewing ? Host.url(file) : ""
                asynchronous: true
                autoTransform: true
                cache: false
                fillMode: Image.PreserveAspectFit
                sourceSize: Qt.size(most, most)
                onStatusChanged: if (status === Image.Ready && implicitHeight > 0) stage.shown = implicitWidth / implicitHeight
            }
            // All the detail there is, loaded on top once someone looks closer. The other picture stays below until this one
            // is ready, so nothing flashes. 4096 pixels keep it under 64 MB; it is dropped again at Fit.
            Image {
                id: sharp
                property bool wanted: false
                readonly property bool more: Math.max(big.implicitWidth, big.implicitHeight) >= big.most
                anchors.fill: parent
                visible: big.visible && status === Image.Ready
                source: wanted && more && big.status === Image.Ready ? big.source : ""
                asynchronous: true
                autoTransform: true
                cache: false
                fillMode: Image.PreserveAspectFit
                sourceSize: Qt.size(4096, 4096)
            }
            Timer { running: stage.by > 1.2 && !player.on && !sharp.wanted; interval: 200; onTriggered: sharp.wanted = true }
            Connections { target: stage; function onZoomedChanged() { if (!stage.zoomed) sharp.wanted = false } }
            VideoView {
                id: player
                property bool on: false
                property bool playing: false
                visible: on
                source: 2
                fit: true
                anchors.fill: parent
                Connections { target: Store; function onPlayed() { player.playing = false } }
            }
        }
        // What lies over the picture and doesn't zoom with it.
        Item {
            anchors.fill: stage
            Icon { anchors.centerIn: parent; visible: !!g.item && g.item.pdf && !big.source.toString(); name: "picture_as_pdf"; size: 72; color: "#9db0ae" }
            // The mouse goes through to the picture, which tells a click from a drag; this is for the keyboard and screen readers.
            Tap {
                id: play
                visible: !!g.item && g.item.video
                anchors.centerIn: parent
                width: 56
                height: 56
                radius: 28
                hover: "transparent"
                mouse: false
                label: player.playing ? qsTr("Pause") : qsTr("Play")
                opacity: !player.playing ? 1 : stage.hovered || activeFocus ? 0.6 : 0
                fill: "#aa000000"
                onTapped: toggle()
                function toggle() {
                    if (!player.on) {
                        player.on = true
                        player.playing = true
                        const r = Store.call("play", g.path)
                        if (r && r.error) { player.on = false; g.say(qsTr("This video can’t be played here")) }
                    } else {
                        player.playing = !player.playing
                        Store.call("playing", player.playing)
                    }
                }
                Icon { anchors.centerIn: parent; name: player.playing ? "pause" : "play_arrow"; size: 30 }
            }
            Rectangle {
                id: bar
                visible: player.on
                property real at: 0
                property real length: 1
                anchors { left: parent.left; right: parent.right; bottom: parent.bottom; margins: 12 }
                height: 6
                radius: 3
                color: "#55ffffff"
                Rectangle { height: parent.height; radius: 3; color: Theme.cam; width: parent.width * Math.min(1, bar.at / bar.length) }
                Timer { interval: 200; repeat: true; triggeredOnStart: true; running: player.on && player.playing && view.visible; onTriggered: { const p = Store.call("position"); if (p) { bar.at = p.at; bar.length = Math.max(0.1, p.length) } } }
                Connections { target: Store; function onPlayed() { bar.at = bar.length } }
                MouseArea { anchors { fill: parent; margins: -10 } cursorShape: Qt.PointingHandCursor; onPressed: m => seek(m.x - 10); onPositionChanged: m => seek(m.x - 10); function seek(x) { bar.at = Math.max(0, Math.min(1, x / bar.width)) * bar.length; Store.call("seek", bar.at) } }
            }
        }
        Row {
            id: acts
            anchors { bottom: parent.bottom; bottomMargin: 6; horizontalCenter: parent.horizontalCenter }
            height: g.shape.short ? 46 : 58
            spacing: 2
            Repeater {
                model: !g.item ? [] : [
                    ...(g.item.kind === "bg" ? [["move", "drive_file_move", qsTr("Move")]] : []),
                    g.item.pdf ? ["open", "open_in_new", qsTr("Open")] : ["edit", "edit", qsTr("Edit")],
                    ["copy", "content_copy", qsTr("Copy")],
                    ["folder", "folder_open", qsTr("Folder")],
                    ["trash", "delete", Store.windows ? qsTr("Delete") : qsTr("Trash")]
                ]
                Tap {
                    required property var modelData
                    label: modelData[2]
                    tip: g.shape.short ? label : ""
                    width: Math.min(66, (view.width - 12) / 5)
                    height: parent.height - 4
                    onTapped: {
                        const p = g.path
                        switch (modelData[0]) {
                        case "move": g.move([p]); break
                        case "open": Store.call("open", p); break
                        case "edit": g.edit(g.item); break
                        case "copy": Host.copyFile(p); g.say(qsTr("Copied. Paste it into any app")); break
                        case "folder": Store.call("folder", p); break
                        case "trash": g.trash(); break
                        }
                    }
                    Icon { name: parent.modelData[1]; anchors { horizontalCenter: parent.horizontalCenter; top: parent.top; topMargin: g.shape.short ? 9 : 6 } }
                    Text { visible: !g.shape.short; text: parent.label; color: "white"; font.pixelSize: 13; anchors { horizontalCenter: parent.horizontalCenter; bottom: parent.bottom; bottomMargin: 5 } }
                }
            }
        }
    }
    Scroller {
        id: info
        visible: view.visible && g.shape.details
        x: parent.width - width
        y: view.y
        width: visible ? 260 : 0
        height: view.height
        pad: 16
        Repeater {
            model: !g.item ? [] : [
                [qsTr("Name"), g.item.name],
                [qsTr("Taken"), Store.when(g.item.time)],
                [qsTr("Saved in"), Store.tidy(g.item.path.slice(0, Store.slashes(g.item.path).lastIndexOf("/")))],
                ...(g.item.length ? [[qsTr("Length"), Store.duration(Math.round(g.item.length))]] : []),
                [qsTr("Location"), qsTr("Not saved")]
            ]
            Column {
                required property var modelData
                width: parent.width
                Label { text: parent.modelData[0]; size: 13; color: Theme.mut; topPadding: 12 }
                Label { width: parent.width; text: parent.modelData[1]; wrapMode: Text.WrapAnywhere }
            }
        }
    }
}
