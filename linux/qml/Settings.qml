import QtQuick
import FluidCamera
import QtQuick.Dialogs
import FluidCamera.Native
import "Layout.js" as Layout

Rectangle {
    id: s
    property string section
    signal back()
    signal say(string text)
    signal dialog(string what)
    color: Theme.bg
    readonly property var shape: Layout.shape(width, height)
    readonly property bool two: shape.two
    readonly property string now: section || (two ? "general" : "")
    readonly property var c: Store.settings
    readonly property var sections: [
        ["general", "settings", qsTr("General")], ["saving", "folder", qsTr("Saving")], ["privacy", "lock", qsTr("Privacy and lock")],
        ["background", "hide_source", qsTr("Background capture")], ["enhance", "auto_awesome", qsTr("Enhancement")],
        ...(Store.can.shortcuts ? [["keys", "keyboard", qsTr("Shortcuts")]] : []), ["about", "info", qsTr("About and updates")]
    ]
    readonly property string name: (sections.find(x => x[0] === now) || ["", "", ""])[2]
    function leave() { if (!two && section) section = ""; else back() }
    Component.onCompleted: Store.can = Store.call("can")

    Header { id: head; low: s.shape.short; title: !s.two && s.now ? s.name : qsTr("Settings"); onBack: s.leave() }
    Scroller {
        id: nav
        visible: s.two || !s.now
        y: head.height
        width: s.two ? 232 : parent.width
        height: parent.height - y
        pad: 8
        Repeater {
            model: s.sections
            Opt { required property var modelData; width: parent.width; onCamera: false; mark: false; icon: modelData[1]; label: modelData[2]; on: modelData[0] === s.now; onTapped: s.section = modelData[0] }
        }
    }
    Rectangle { visible: s.two; x: 232; y: head.height; width: 1; height: parent.height; color: Theme.line }
    Scroller {
        id: pane
        visible: s.now !== ""
        x: s.two ? 233 : 0
        y: head.height
        width: parent.width - x
        height: parent.height - y
        Item {
            width: parent.width
            height: page.height + 32
            Column {
                id: page
                width: Math.min(760, parent.width - (s.two ? 40 : 24))
                x: (parent.width - width) / 2
                Label { visible: s.two; text: s.name; size: 20; font.bold: true; topPadding: 8; bottomPadding: 8 }
                Loader { width: parent.width; sourceComponent: ({ general: general, saving: saving, privacy: privacy, background: background, enhance: enhance, keys: keys, about: about })[s.now] || null }
            }
        }
    }
    onNowChanged: pane.contentY = 0

    component Set: Switch1 { property string key; on: !!s.c[key]; onToggled: v => Store.setting(key, v) }
    component Choose: Row1 { id: ch; property string key; property alias options: pick.options; Pick { id: pick; label: ch.label; value: s.c[ch.key]; onPicked: v => Store.setting(ch.key, v) } }
    component Folder: Row1 {
        id: fo
        property string key
        sub: Store.tidy(s.c[key])
        Btn { quiet: true; label: qsTr("Change"); Accessible.name: qsTr("Change %1").arg(fo.label); onTapped: { folder.key = fo.key; folder.currentFolder = Host.url(s.c[fo.key]); folder.open() } }
    }
    FolderDialog { id: folder; property string key; title: qsTr("Pick a folder"); onAccepted: Store.setting(key, Host.path(selectedFolder)) }
    component Head: Label { color: Theme.acc; size: 16; font.bold: true; topPadding: 18; bottomPadding: 4 }

    Component {
        id: general
        Column {
            Choose { key: "openWith"; label: qsTr("When FluidCamera opens"); options: [["photo", qsTr("Photo camera")], ["last", qsTr("Last used mode")]] }
            Set { key: "sound"; label: qsTr("Shutter sound"); sub: Store.windows ? qsTr("Uses the volume of Windows’ own sounds") : qsTr("Uses your desktop’s notification volume") }
            Set { key: "mirror"; label: qsTr("Mirror the preview"); sub: qsTr("Saved photos are never mirrored") }
            Row1 { label: qsTr("Language"); sub: qsTr("More languages are welcome"); Label { text: "English"; color: Theme.mut } }
        }
    }
    Component {
        id: saving
        Column {
            Folder { key: "photos"; label: qsTr("Photos and scans") }
            Folder { key: "videos"; label: qsTr("Videos") }
            Folder { key: "background"; label: qsTr("Background captures") }
            Row1 {
                id: ed
                property var list: Store.call("editors", false) || []
                label: qsTr("Default editor")
                sub: qsTr("FluidCamera has no editor. Edit opens a copy in this app")
                Pick { label: ed.label; options: [["", qsTr("Ask every time")]].concat(ed.list.map(e => [e.id, e.name])); value: ed.list.some(e => e.id === s.c.editor) ? s.c.editor : ""; onPicked: v => Store.setting("editor", v) }
            }
        }
    }
    Component {
        id: privacy
        Column {
            Switch1 { label: qsTr("Lock captures"); sub: qsTr("Asks for a PIN or password before showing captures in FluidCamera. The files stay in your folders, where other apps can open them."); on: !!Store.lock; onToggled: s.dialog(Store.lock ? "unlock" : "lock") }
            Set { key: "strip"; label: qsTr("Leave out the computer and camera name"); sub: qsTr("Removed from every photo’s details") }
            Row1 { label: qsTr("Location"); sub: qsTr("Never saved") }
            Row1 { label: qsTr("Network use"); sub: qsTr("Update checks only. No accounts, ads, analytics or crash reports") }
        }
    }
    Component {
        id: background
        Column {
            Head { text: qsTr("Video and photos") }
            Row1 { label: qsTr("Camera"); sub: Store.cam ? Store.cam.name + " · " + Store.quality : qsTr("No camera is connected."); Btn { quiet: true; label: qsTr("Change"); Accessible.name: qsTr("Change the camera"); onTapped: s.dialog("cameras") } }
            Row1 { label: qsTr("Microphone"); sub: Store.micName; Btn { quiet: true; label: qsTr("Change"); Accessible.name: qsTr("Change the microphone"); onTapped: s.dialog("mics") } }
            Choose { key: "every"; label: qsTr("Take a photo every"); options: [1, 5, 10, 30, 60].map(n => [n, qsTr("%1 s").arg(n)]) }
            Set { key: "looped"; label: qsTr("Loop recording"); sub: qsTr("Keeps the newest half hour and deletes older files") }
            Head { text: qsTr("While running") }
            Set { key: "minimise"; label: qsTr("Minimise when it starts"); sub: qsTr("A notification stays visible, with Stop and Take photo") }
            Set { visible: Host.canFloat; key: "mini"; label: qsTr("Mini preview"); sub: qsTr("A tiny live view above other windows") }
            Row1 { visible: !Host.canFloat; label: qsTr("Mini preview"); sub: qsTr("This desktop doesn’t let apps keep a window above others, so you get the notification only") }
            Head { text: qsTr("Stopping") }
            Choose { key: "stopAfter"; label: qsTr("Stop after"); options: [[0, qsTr("Never")], [30, qsTr("30 min")], [60, qsTr("1 h")], [240, qsTr("4 h")]] }
            Row1 { label: qsTr("Low storage"); sub: qsTr("Warns at 1 GB left and stops at 100 MB") }
            Row1 { label: qsTr("Computer going to sleep"); sub: qsTr("Kept awake while recording. Closing the lid stops and saves") }
        }
    }
    Component {
        id: enhance
        Column {
            Set { key: "enhance"; label: qsTr("Enhance photos on this computer"); sub: qsTr("Combines several frames to cut noise, then evens out the light. Offline") }
            Set { key: "keepOriginal"; label: qsTr("Keep the original too"); sub: qsTr("Saves the photo as taken next to the enhanced one") }
        }
    }
    Component {
        id: keys
        Column {
            Label { width: parent.width; text: Store.windows ? qsTr("These work while another app is in front.") : qsTr("These work while another app is in front. Your desktop asks before it allows them."); size: 15; bottomPadding: 8 }
            Repeater {
                model: [["photo", qsTr("Take photo")], ["bg-video", qsTr("Start or stop background video")], ["bg-photos", qsTr("Start or stop background photos")], ["mini", qsTr("Show or hide the mini preview")]]
                Row1 { required property var modelData; label: modelData[1]; Label { text: Store.keys[modelData[0]] || qsTr("Not set"); color: Theme.mut } }
            }
            Item { width: 1; height: 12 }
            Btn { label: Object.keys(Store.keys).length ? (Store.windows ? qsTr("Turn off") : qsTr("Change the keys")) : qsTr("Turn on"); onTapped: Store.call("shortcuts") }
        }
    }
    Component {
        id: about
        Column {
            readonly property var u: Store.update || {}
            readonly property string checked: c.lastCheck ? qsTr("last checked %1").arg(Store.when(c.lastCheck * 1000)) : qsTr("not checked yet")
            Row1 {
                label: (Store.windows ? qsTr("FluidCamera %1 for Windows") : qsTr("FluidCamera %1 for Linux")).arg(Store.version)
                sub: (Store.official ? qsTr("Matches the official FluidCamera key") : qsTr("Not an official build: it isn’t signed with the FluidCamera key")) + (Store.can.update ? " · " + parent.checked : "")
                Btn { visible: parent.parent.parent.u.status === "found" || parent.parent.parent.u.status === "failed"; label: qsTr("Update to %1").arg(parent.parent.parent.u.version || ""); onTapped: s.dialog("update") }
            }
            Row1 {
                visible: Store.can.update
                label: qsTr("Updates")
                sub: ({ checking: qsTr("Checking…"), newest: qsTr("This is the newest version"), offline: qsTr("Couldn’t reach GitHub. Try again later"), found: qsTr("%1 is available").arg(parent.u.version), getting: qsTr("Downloading %1").arg(parent.u.version), installing: qsTr("Installing %1").arg(parent.u.version), done: (Store.windows ? qsTr("%1 is ready. It installs when you close FluidCamera") : qsTr("%1 is installed. It opens next time")).arg(parent.u.version), failed: qsTr("The update didn’t work: %1").arg(parent.u.text) })[parent.u.status] || ""
                Btn { quiet: true; enabled: !["checking", "getting", "installing"].includes(parent.parent.parent.u.status); label: qsTr("Check for updates"); onTapped: Store.call("check-updates") }
            }
            Set { visible: Store.can.update; key: "check"; label: qsTr("Check automatically"); sub: qsTr("Checks GitHub once a day when you open FluidCamera") }
            Choose { visible: Store.can.update; key: "beta"; label: qsTr("Update channel"); options: [[false, qsTr("Stable")], [true, qsTr("Beta")]] }
            Row1 { label: qsTr("Installed from"); sub: ({ deb: qsTr("The .deb package"), appimage: qsTr("The AppImage"), tarball: qsTr("The .tar.gz download"), setup: qsTr("The Windows installer"), zip: qsTr("The .zip download"), flatpak: qsTr("Flatpak, which updates it"), snap: qsTr("Snap, which updates it"), "package": qsTr("Your system’s packages, which update it"), dev: qsTr("Built from source") })[Store.install] || "" }
            Row1 { label: qsTr("Source code"); sub: "github.com/Lin8x/FluidCamera · Apache-2.0"; Btn { quiet: true; label: qsTr("Open"); Accessible.name: qsTr("Open the source code page"); onTapped: Store.call("open", "https://github.com/Lin8x/FluidCamera") } }
            Row1 { label: qsTr("Diagnostics"); sub: qsTr("Version and camera support only, no personal data"); Btn { quiet: true; label: qsTr("Copy"); Accessible.name: qsTr("Copy diagnostics"); onTapped: { Host.copyText(Store.call("diagnostics")); s.say(qsTr("Diagnostics copied")) } } }
        }
    }
}
