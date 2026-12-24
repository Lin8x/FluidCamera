import QtQuick
import QtQuick.Dialogs
import FluidCamera
import FluidCamera.Native
import "Zoom.js" as Zoom

Window {
    id: win
    property string screen: "cam"
    property string ask
    property string section
    property int count: 0
    property bool ready: false
    property bool quitting: false
    // Started from the taskbar to do one thing: stays out of the way.
    readonly property bool quiet: Qt.application.arguments.some(a => ["--photo", "--bg-video", "--bg-photos"].includes(a))
    readonly property bool away: visibility === Window.Minimized || visibility === Window.Hidden || !visible
    readonly property bool typing: activeFocusItem !== null && activeFocusItem.echoMode !== undefined

    title: Store.rec ? Store.recText + " · FluidCamera" : "FluidCamera"
    color: screen === "cam" ? (Store.light ? "#fffaf0" : "black") : Theme.bg
    minimumWidth: 360
    minimumHeight: 270
    width: 1080
    height: 648

    Component.onCompleted: {
        Core.listen()
        const s = Store.call("state") // answers with an event; the size is asked for directly
        const z = Store.call("window")
        if (z) { width = Math.max(360, Math.min(z.width, Screen.desktopAvailableWidth)); height = Math.max(270, Math.min(z.height, Screen.desktopAvailableHeight)) }
        visibility = quiet ? Window.Minimized : Window.Windowed
        ready = true
        showing()
    }
    // The camera is on only while its picture can be seen, or something records.
    function showing() { if (ready) Store.call("show", !away && screen === "cam") }
    onAwayChanged: { showing(); if (!away) { Store.call("clear-note"); miniHidden = false } else note() }
    onScreenChanged: {
        showing()
        panel = ""
        if (screen !== "gal") Store.call("relock")
    }
    property alias panel: camera.sheet

    function say(t, action, run) { snack.text = t; snack.action = action || ""; snack.run = run || null; snack.show = true; snackEnd.restart() }
    function bring() { if (win.visibility === Window.Minimized || !win.visible) win.showNormal(); win.raise(); win.requestActivate() }

    // ---- taking pictures ----
    function shoot() {
        if (screen !== "cam") return
        if (Store.rec) return void Store.call("stop")
        if (count) { count = 0; return }
        if (Store.trouble) return
        if (Store.timer && !Store.doc && !Store.bg) count = Store.timer
        else go()
    }
    function go() {
        if (Store.doc) Store.call("scan")
        else if (Store.bg || Store.video) { panel = ""; Store.call("record", { background: Store.bg }) }
        else Store.call("photo", {})
    }
    Timer { running: win.count > 0; repeat: true; interval: 1000; onTriggered: { win.count--; if (!win.count) win.go() } }

    function wish(w) {
        switch (w) {
        case "open": bring(); break
        case "photo":
            if (Store.rec && Store.rec.kind === "photo") return
            quickPhoto = away
            Store.call("photo", { once: true })
            break
        case "bg-video":
        case "bg-photos":
            if (Store.rec) {
                if (Store.rec.background) Store.call("stop")
                else tell(qsTr("Already recording a video"), "", [])
                return
            }
            screen = "cam"
            Store.set({ category: w === "bg-video" ? "video" : "photo", mode: "bg" })
            Store.call("record", { background: true })
            break
        case "stop": Store.call("stop"); break
        case "mini": miniHidden = !miniHidden; break
        case "captures": bring(); screen = "gal"; break
        }
    }
    property bool quickPhoto: false

    // ---- telling the desktop while the window is away ----
    function tell(title, body, buttons, stay) { Store.call("notify", { title: title, body: body, buttons: buttons, stay: !!stay }) }
    function note() {
        if (!away || !Store.rec) return
        const photo = Store.rec.kind === "photo"
        const title = Store.rec.background ? (photo ? qsTr("Background photos running") : qsTr("Background video running")) : qsTr("Video running")
        const since = new Date(Date.now() - (photo ? 0 : Store.seconds * 1000)).toLocaleTimeString(Qt.locale(), Locale.ShortFormat)
        tell(title, qsTr("Since %1").arg(since) + (Store.cam ? " · " + Store.cam.name : ""), [["stop", qsTr("Stop")], ...(photo ? [] : [["photo", qsTr("Take photo")]]), ["default", qsTr("Open")]], true)
    }
    readonly property var reasons: ({
        space: qsTr("The disk is almost full, so FluidCamera stopped and saved it"),
        time: qsTr("The time you set is over"),
        sleep: qsTr("The computer went to sleep, so FluidCamera stopped and saved it"),
        camera: qsTr("The camera was disconnected. What was recorded is saved"),
        failed: qsTr("Recording stopped working. What was recorded is saved")
    })
    readonly property var problems: ({
        "no-space": qsTr("The disk is almost full. Free some space first"),
        "record-failed": qsTr("Couldn’t record"),
        "photo-failed": qsTr("Couldn’t save the photo"),
        "no-picture": qsTr("The camera gives no picture"),
        "no-microphone": qsTr("The microphone doesn’t work. The video has no sound"),
        "second-camera": qsTr("The second camera doesn’t work right now"),
        "no-page": qsTr("No page in view. Hold the camera above it"),
        "import": qsTr("That picture can’t be opened"),
        "scan-failed": qsTr("Couldn’t save the scan"),
        "page-text": qsTr("Couldn’t read the text"),
        "settings": qsTr("Couldn’t save the settings"),
        "open": qsTr("Couldn’t open it"),
        "lock": qsTr("Couldn’t change the lock"),
        "page": qsTr("Couldn’t change the page")
    })
    Connections {
        target: Store
        function onWish(w) { win.wish(w) }
        function onSaved(v) {
            if (v.background) return
            if (win.away && (win.quickPhoto || !Store.rec)) win.tell(qsTr("Photo saved"), qsTr("Click to see it."), [["default", qsTr("Open")], ["captures", qsTr("Captures")]])
            else if (Store.rec) win.say(qsTr("Photo saved, still recording"))
            win.quickPhoto = false
            if (win.screen === "gal") Store.refresh()
        }
        function onStarted(v) {
            if (v.background && Store.settings.minimise && !win.away) win.showMinimized()
            else win.note()
        }
        function onStopped(v) {
            if (win.quitting) return
            const why = win.reasons[v.why] || ""
            const done = v.background ? qsTr("Saved to Background captures") : qsTr("Video saved")
            if (win.away) win.tell(v.background ? qsTr("Background capture saved") : qsTr("Video saved"), why || qsTr("Click to see it."), [["captures", qsTr("Open")]])
            else win.say(why || done)
            if (win.screen === "gal") Store.refresh()
        }
        function onLowSpace() {
            const t = qsTr("Less than 1 GB is left. Recording stops at 100 MB")
            if (win.away) win.tell(qsTr("The disk is getting full"), t, [["stop", qsTr("Stop")], ["default", qsTr("Open")]], true)
            else win.say(t)
        }
        function onProblem(code, text) {
            const t = win.problems[code] || text
            if (win.away) win.tell("FluidCamera", t, [])
            else win.say(t)
        }
        function onPageAdded() { scanLoader.active = true; win.screen = "doc"; scanLoader.item.at = Store.pages.length - 1 }
        function onScanSaved() { win.screen = "cam"; win.say(qsTr("Scan saved to %1").arg(Store.tidy(Store.settings.photos))) }
    }

    // ---- closing: nothing keeps running afterwards ----
    onClosing: e => {
        if (Store.rec && !quitting) {
            e.accepted = false
            if (away) bring()
            ask = "close"
            return
        }
        Store.call("window", { width: visibility === Window.Windowed ? width : 0, height: height })
        Qt.quit()
    }

    // ---- screens ----
    CameraScreen {
        id: camera
        anchors.fill: parent
        visible: win.screen === "cam"
        count: win.count
        onShoot: win.shoot()
        onSay: t => win.say(t)
        onShow: c => { win.screen = "gal"; captures.item.show(c) }
        onCodeTapped: {
            const t = Store.code, link = Store.link
            Host.copyText(t)
            if (link) win.say(qsTr("Copied"), qsTr("Open the link"), () => Store.call("open", link))
            else win.say(qsTr("Copied"))
        }
        onOpen: w => win.tool(w)
    }
    function tool(w) {
        const s = Store, toggle = x => panel = panel === x ? "" : x
        const quietly = panel === "more"
        switch (w) {
        case "light": s.light = !s.light; break
        case "dual": s.set({ dual: (s.dual + 1) % 3 }); say([qsTr("Dual camera off"), qsTr("Picture-in-picture"), qsTr("Side by side")][s.dual === 2 ? 0 : s.dual + 1]); break
        case "timer": s.timer = { 0: 3, 3: 10, 10: 0 }[s.timer]; break
        case "shape": s.set({ shape: (s.shape + 1) % 4 }); break
        case "grid": s.setting("grid", !s.settings.grid); break
        case "mirror": s.setting("mirror", !s.settings.mirror); break
        case "enhance": s.setting("enhance", !s.settings.enhance); say(s.settings.enhance ? qsTr("Enhance off") : qsTr("Enhance on")); break
        case "settings": section = ""; screen = "set"; break
        case "background": section = "background"; screen = "set"; break
        case "captures": if (!s.rec || s.rec.background) screen = "gal"; break
        case "next": { const l = s.cameras, i = l.findIndex(c => c.id === s.camera); if (l.length > 1 && !s.rec) s.set({ camera: l[(i + 1) % l.length].id }); break }
        case "minimise": win.showMinimized(); break
        case "import": picker.open(); break
        default: toggle(w)
        }
    }
    FileDialog { id: picker; title: qsTr("Import images as pages"); fileMode: FileDialog.OpenFiles; nameFilters: [qsTr("Images (*.jpg *.jpeg *.png)")]; onAccepted: Store.call("import", selectedFiles.map(f => Host.path(f))) }

    Loader {
        id: captures
        anchors.fill: parent
        active: win.screen === "gal"
        sourceComponent: Captures {
            onBack: win.screen = "cam"
            onSay: t => win.say(t)
            onEdit: c => {
                const app = Store.settings.editor
                if (app && !c.video && (Store.call("editors", false) || []).some(e => e.id === app)) dialog.open(c, app)
                else { dialog.item = c; win.ask = "edit" }
            }
        }
    }
    Loader {
        id: scanLoader
        anchors.fill: parent
        active: win.screen === "doc"
        visible: win.screen === "doc"
        sourceComponent: Scan { onBack: win.screen = "cam"; onSave: win.ask = "save"; onSay: t => win.say(t); Component.onCompleted: Store.can = Store.call("can") }
    }
    Loader {
        id: settings
        anchors.fill: parent
        active: win.screen === "set"
        sourceComponent: Settings { section: win.section; onSectionChanged: win.section = section; onBack: win.screen = "cam"; onSay: t => win.say(t); onDialog: w => win.ask = w }
    }
    // Pages that aren't saved yet stay until they are; the camera screen shows the way back to them.
    Btn {
        visible: win.screen === "cam" && Store.doc && Store.pages.length > 0
        onCamera: true
        label: Store.pages.length === 1 ? qsTr("1 page, not saved yet") : qsTr("%1 pages, not saved yet").arg(Store.pages.length)
        x: (parent.width - width) / 2
        y: camera.at.view.y + 46
        onTapped: win.screen = "doc"
    }

    Ask {
        id: dialog
        what: win.ask
        onClose: win.ask = ""
        onSay: t => win.say(t)
        onKeepRecording: { win.ask = ""; win.showMinimized() }
        onStopAndQuit: { win.quitting = true; win.hide(); Qt.quit() }
    }

    Rectangle {
        id: snack
        property string text
        property string action
        property var run: null
        property bool show: false
        visible: show
        z: 40
        y: 12
        x: (parent.width - width) / 2
        width: Math.min(parent.width - 24, st.implicitWidth + 28 + (action ? sa.width + 8 : 0))
        height: st.implicitHeight + 18
        radius: 10
        color: "#e2ebea"
        border { width: 1; color: "#33000000" }
        Text { id: st; text: snack.text; textFormat: Text.PlainText; color: "#13201f"; font.pixelSize: 14; wrapMode: Text.Wrap; x: 14; width: parent.width - 28 - (snack.action ? sa.width + 8 : 0); anchors.verticalCenter: parent.verticalCenter; Accessible.role: Accessible.AlertMessage; Accessible.name: text }
        Tap { id: sa; visible: snack.action !== ""; label: snack.action; width: at.implicitWidth + 16; height: 30; radius: 8; anchors { right: parent.right; rightMargin: 6; verticalCenter: parent.verticalCenter } onTapped: { snack.show = false; if (snack.run) snack.run() } Text { id: at; anchors.centerIn: parent; text: snack.action; color: "#00585a"; font { pixelSize: 14; bold: true } } }
        Timer { id: snackEnd; interval: snack.action ? 6000 : 3200; onTriggered: snack.show = false }
    }
    Rectangle {
        visible: Tip.over !== null && Tip.text !== ""
        readonly property point at: Tip.over ? Tip.over.mapToItem(null, 0, 0) : Qt.point(0, 0)
        readonly property bool below: at.y < 60 || at.x > win.width - 300
        z: 50
        width: tt.implicitWidth + 16
        height: 26
        radius: 6
        color: "#e2ebea"
        x: !Tip.over ? 0 : Math.max(4, Math.min(win.width - width - 4, at.x < 60 && !below ? at.x + Tip.over.width + 6 : at.x + (Tip.over.width - width) / 2))
        y: !Tip.over ? 0 : at.x < 60 && !below ? at.y + (Tip.over.height - height) / 2 : at.y + Tip.over.height + 32 < win.height ? at.y + Tip.over.height + 4 : at.y - height - 4
        Text { id: tt; anchors.centerIn: parent; text: Tip.text; color: "#13201f"; font.pixelSize: 13 }
    }

    // ---- the mini preview ----
    property bool miniHidden: false
    readonly property bool miniOpen: mini.item !== null
    Loader {
        id: mini
        active: win.away && Host.canFloat && !!Store.settings.mini && !win.miniHidden && !!Store.rec && Store.rec.background
        sourceComponent: Mini { visible: true; onRestore: win.bring(); onHide: win.miniHidden = true }
    }

    // ---- keyboard ----
    readonly property bool onCamera: screen === "cam" && ask === "" && !typing
    component Key: Shortcut { enabled: win.onCamera }
    Key { sequences: ["Space"]; autoRepeat: false; onActivated: win.shoot() }
    Key { sequences: ["P"]; enabled: win.onCamera && !Store.rec; onActivated: Store.set({ category: "photo", mode: Store.bg ? "bg" : "photo" }) }
    Key { sequences: ["V"]; enabled: win.onCamera && !Store.rec; onActivated: Store.set({ category: "video", mode: Store.bg ? "bg" : "video" }) }
    Key { sequences: ["C"]; enabled: win.onCamera && !Store.rec; onActivated: win.tool("next") }
    Key { sequences: ["T"]; enabled: win.onCamera && !Store.rec; onActivated: win.tool("timer") }
    Key { sequences: ["M"]; enabled: win.onCamera && !Store.rec; onActivated: { const on = Store.mic === "off"; Store.setting("mic", on ? "" : "off"); win.say(on ? qsTr("Microphone on") : qsTr("Microphone off")) } }
    Key { sequences: ["G"]; onActivated: win.tool("grid") }
    Key { sequences: ["+", "=", StandardKey.ZoomIn]; onActivated: Store.set({ zoom: Store.zoom * 1.25 }) }
    Key { sequences: ["-", StandardKey.ZoomOut]; onActivated: Store.set({ zoom: Store.zoom / 1.25 }) }
    Shortcut { sequences: ["O"]; enabled: win.ask === "" && !win.typing && !Store.rec; onActivated: win.screen = "gal" }
    Shortcut { sequences: [",", StandardKey.Preferences]; enabled: win.ask === "" && !win.typing; onActivated: { win.section = ""; win.screen = "set" } }
    Shortcut { sequences: ["F", StandardKey.FullScreen]; enabled: win.ask === "" && !win.typing; onActivated: win.visibility = win.visibility === Window.FullScreen ? Window.Windowed : Window.FullScreen }
    Shortcut { sequences: [StandardKey.Quit]; onActivated: win.close() }
    component LookKey: Shortcut { enabled: win.screen === "gal" && win.ask === "" && !win.typing && !Store.locked }
    LookKey { sequences: ["+", "=", StandardKey.ZoomIn]; onActivated: captures.item.zoomer.closer() }
    LookKey { sequences: ["-", StandardKey.ZoomOut]; onActivated: captures.item.zoomer.further() }
    LookKey { sequences: ["0", "Ctrl+0"]; onActivated: captures.item.zoomer.fit() }
    Shortcut { sequences: ["Left"]; enabled: win.screen === "gal" && win.ask === "" && !win.typing; onActivated: captures.item.step(-1) }
    Shortcut { sequences: ["Right"]; enabled: win.screen === "gal" && win.ask === "" && !win.typing; onActivated: captures.item.step(1) }
    Shortcut { sequences: [StandardKey.Delete]; enabled: win.screen === "gal" && win.ask === "" && !win.typing; onActivated: captures.item.trash() }
    Shortcut {
        sequences: ["Escape"]
        onActivated: {
            if (win.ask) win.ask = ""
            else if (win.count) win.count = 0
            else if (win.panel) win.panel = ""
            else if (win.screen === "gal") captures.item.stepBack()
            else if (win.screen === "set") settings.item.leave()
            else if (win.screen === "doc") scanLoader.item.leave()
            else if (win.visibility === Window.FullScreen) win.visibility = Window.Windowed
        }
    }
}
