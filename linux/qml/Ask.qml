import QtQuick
import FluidCamera

// The questions in the middle of the window.
Item {
    id: a
    property string what
    property var item: null
    signal close()
    signal say(string text)
    signal keepRecording()
    signal stopAndQuit()
    anchors.fill: parent
    visible: what !== ""
    onWhatChanged: if (what) body.forceActiveFocus()
    Rectangle { anchors.fill: parent; color: "#73000000"; MouseArea { anchors.fill: parent; hoverEnabled: true; onClicked: a.close(); onWheel: e => e.accepted = true } }
    Rectangle {
        anchors.centerIn: parent
        width: Math.min(440, parent.width - 24)
        height: Math.min(parent.height - 16, (body.item ? body.item.implicitHeight : 0) + 40)
        radius: 16
        color: Theme.card
        Accessible.role: Accessible.Dialog
        MouseArea { anchors.fill: parent; hoverEnabled: true; onWheel: e => e.accepted = true }
        Scroller {
            anchors { fill: parent; margins: 20 }
            Loader { id: body; focus: true; width: parent.width; sourceComponent: ({ close: closing, update: update, save: saving, edit: editing, cameras: cameras, mics: mics, lock: locking, unlock: unlocking })[a.what] || null }
        }
    }
    component Title: Label { width: parent.width; size: 19; font.bold: true; bottomPadding: 6 }
    component Body: Label { width: parent.width; size: 15; color: Theme.mut; bottomPadding: 8 }
    component Wide: Btn { width: parent.width }

    Component {
        id: closing
        Column {
            spacing: 8
            Title { text: qsTr("Still recording") }
            Body { text: !Store.rec ? "" : Store.rec.background ? (Store.rec.kind === "photo" ? qsTr("FluidCamera is taking background photos. What should happen to them?") : qsTr("FluidCamera is recording a background video. What should happen to it?")) : qsTr("FluidCamera is recording a video. What should happen to it?") }
            Wide { focus: true; label: qsTr("Keep recording, minimised"); onTapped: a.keepRecording() }
            Wide { quiet: true; label: qsTr("Stop, save and quit"); onTapped: a.stopAndQuit() }
            Wide { quiet: true; label: qsTr("Go back"); onTapped: a.close() }
        }
    }
    Component {
        id: update
        Column {
            readonly property var u: Store.update || {}
            readonly property bool busy: u.status === "getting" || u.status === "installing"
            spacing: 8
            Title { text: parent.busy ? qsTr("Getting FluidCamera %1").arg(parent.u.version) : parent.u.status === "done" ? (Store.windows ? qsTr("Update ready") : qsTr("Update installed")) : qsTr("Update available") }
            Body { text: parent.busy ? (parent.u.status === "installing" ? (Store.windows ? qsTr("The download is genuine. Getting it ready.") : qsTr("The download is genuine. Installing it now.")) : qsTr("The download is checked before anything is installed.")) : parent.u.status === "done" ? (Store.windows ? qsTr("FluidCamera %1 is installed when you close this window. That takes a few seconds, and it opens next time.") : qsTr("FluidCamera %1 opens next time you start it.")).arg(parent.u.version) : parent.u.status === "failed" ? qsTr("That didn’t work: %1").arg(parent.u.text) : (Store.install === "deb" ? qsTr("FluidCamera %1 is on GitHub. The download is checked first, then your desktop asks for your password to install it.") : qsTr("FluidCamera %1 is on GitHub. The download is checked before it is installed.")).arg(parent.u.version) }
            Label { visible: !parent.busy && !!parent.u.notes; width: parent.width; text: (parent.u.notes || "").replace(/\r/g, "").replace(/^#+ */gm, "").replace(/\*\*|`/g, "").replace(/\[([^\]]*)\]\([^)]*\)/g, "$1").trim().slice(0, 1500); size: 14 }
            Rectangle { visible: parent.busy; width: parent.width; height: 6; radius: 3; color: Theme.card2; Rectangle { height: 6; radius: 3; color: Theme.acc; width: parent.width * (parent.parent.u.status === "installing" ? 1 : parent.parent.u.part || 0) } }
            Wide { visible: parent.u.status === "found" || parent.u.status === "failed"; enabled: !Store.rec; label: Store.rec ? qsTr("Stop the recording first") : parent.u.status === "failed" ? qsTr("Try again") : qsTr("Update"); onTapped: Store.call("get-update") }
            Wide { quiet: true; label: parent.busy ? qsTr("Hide") : parent.u.status === "done" ? qsTr("Close") : qsTr("Later"); onTapped: a.close() }
        }
    }
    Component {
        id: saving
        Column {
            id: sv
            property int format: 0
            spacing: 8
            function go() { Store.call("save-scan", { name: name.text, format: ["pdf", "images", "both"][format], password: format === 1 ? "" : pass.text }); a.close() }
            Title { text: qsTr("Save scan") }
            Body { text: (Store.pages.length === 1 ? qsTr("1 page, to %1") : qsTr("%2 pages, to %1").arg(Store.pages.length)).replace("%1", Store.tidy(Store.settings.photos)) }
            Label { text: qsTr("Name") }
            Field { id: name; focus: true; width: parent.width; text: qsTr("Scan %1").arg(new Date().toLocaleDateString(Qt.locale("C"), "yyyy-MM-dd")); maximumLength: 120; Accessible.name: qsTr("Name"); onAccepted: sv.go(); Component.onCompleted: selectAll() }
            Row { spacing: 6; Repeater { model: [qsTr("PDF"), qsTr("Images"), qsTr("Both")]; Btn { required property int index; required property string modelData; quiet: sv.format !== index; label: modelData; onTapped: sv.format = index } } }
            Label { visible: sv.format !== 1; text: qsTr("PDF password (optional)") }
            Field { id: pass; visible: sv.format !== 1; width: parent.width; secret: true; maximumLength: 64; Accessible.name: qsTr("PDF password (optional)"); onAccepted: sv.go() }
            Label { visible: sv.format === 2 && pass.text !== ""; width: parent.width; size: 13; color: Theme.mut; text: qsTr("The password protects the PDF. The images can be opened by anyone.") }
            Wide { label: qsTr("Save"); onTapped: sv.go() }
            Wide { quiet: true; label: qsTr("Cancel"); onTapped: a.close() }
        }
    }
    Component {
        id: editing
        Column {
            id: ed
            readonly property var apps: Store.call("editors", !!a.item && a.item.video) || []
            spacing: 8
            Title { text: qsTr("Edit with") }
            Body { text: ed.apps.length ? qsTr("FluidCamera opens a copy in the app you pick, so the original stays.") : qsTr("No app that can edit this was found.") }
            Repeater { model: ed.apps; Wide { required property var modelData; quiet: true; label: modelData.name; onTapped: { a.open(a.item, modelData.id); a.close() } } }
            Wide { label: qsTr("Cancel"); onTapped: a.close() }
        }
    }
    function open(item, app) {
        const r = Store.call("edit", { path: item.path, app: app })
        a.say(r && r.error ? qsTr("Couldn’t open that app") : qsTr("A copy opens in your editor"))
    }
    Component { id: cameras; Column { Title { text: qsTr("Camera") } CameraList { onCamera: false; width: parent.width } Item { width: 1; height: 8 } Wide { label: qsTr("Done"); onTapped: a.close() } } }
    Component { id: mics; Column { Title { text: qsTr("Microphone") } MicList { onCamera: false; meter: true; width: parent.width } Item { width: 1; height: 8 } Wide { label: qsTr("Done"); onTapped: a.close() } } }
    Component {
        id: locking
        Column {
            id: lk
            property bool pin: true
            property string first
            property string note
            spacing: 8
            LockRules { id: rules }
            function next() {
                const p = rules.problem(f.text, pin)
                if (p) return note = p
                if (!first) { first = f.text; f.text = ""; note = ""; f.forceActiveFocus(); return }
                if (first !== f.text) { first = ""; f.text = ""; note = qsTr("They didn’t match. Start again"); return }
                Store.call("lock-set", { kind: pin ? "pin" : "password", secret: first })
                first = f.text = ""
                a.say(qsTr("Captures are locked"))
                a.close()
            }
            Title { text: qsTr("Lock captures") }
            Body { text: lk.first ? qsTr("Type it again to confirm.") : qsTr("Choose how to unlock. A PIN has 4 to 12 digits, a password 12 to 64 characters.") }
            Row { visible: !lk.first; spacing: 6; Repeater { model: [[true, qsTr("PIN")], [false, qsTr("Password")]]; Btn { required property var modelData; quiet: lk.pin !== modelData[0]; label: modelData[1]; onTapped: { lk.pin = modelData[0]; f.text = ""; lk.note = ""; f.forceActiveFocus() } } } }
            Field { id: f; focus: true; width: parent.width; secret: true; maximumLength: lk.pin ? 12 : 64; inputMethodHints: lk.pin ? Qt.ImhDigitsOnly | Qt.ImhSensitiveData : Qt.ImhSensitiveData; Accessible.name: lk.pin ? qsTr("PIN") : qsTr("Password"); onAccepted: lk.next(); onTextEdited: lk.note = "" }
            Label { width: parent.width; color: Theme.mut; text: lk.note || rules.counter(f.text, lk.pin) }
            Label { width: parent.width; size: 13; color: Theme.mut; visible: !lk.first; text: qsTr("If you forget it, the captures are still in your folders.") }
            Wide { label: lk.first ? qsTr("Turn on") : qsTr("Next"); onTapped: lk.next() }
            Wide { quiet: true; label: qsTr("Cancel"); onTapped: a.close() }
        }
    }
    Component { id: unlocking; Column { LockPane { width: parent.width; height: 230; off: true; visible: true; onOpened: { a.say(qsTr("Lock off")); a.close() } } Wide { quiet: true; label: qsTr("Cancel"); onTapped: a.close() } } }
}
