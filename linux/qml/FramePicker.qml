import QtQuick
import FluidCamera
import QtQuick.Dialogs
import FluidCamera.Native

Column {
    id: f
    signal say(string text)
    property var own: Host.frames()
    spacing: 8
    Label { text: qsTr("Frames"); size: 18; font.bold: true; color: "#e6eeed" }
    Label { width: parent.width; text: qsTr("Saved into the photo exactly as shown."); color: "#e6eeed"; opacity: 0.8 }
    Grid {
        columns: 2
        spacing: 8
        Repeater {
            model: [["", qsTr("None")], ["instant", qsTr("Instant")], ["film", qsTr("Film strip")], ["postcard", qsTr("Postcard")]].concat(f.own.map((p, i) => [p, qsTr("My frame %1").arg(i + 1)]))
            Tap {
                id: t
                required property var modelData
                label: modelData[1]
                on: Store.frame === modelData[0]
                width: (f.width - 8) / 2
                height: width * 9 / 16 + 30
                edge: 2
                edgeColor: on ? Theme.cam : "transparent"
                onTapped: Store.set({ frame: modelData[0] })
                VideoView { id: v; source: 0; x: 4; y: 4; width: parent.width - 8; height: width * 9 / 16; mirror: !!Store.settings.mirror }
                FrameArt { anchors.fill: v; frame: t.modelData[0] }
                Text { text: t.label; color: "#e6eeed"; font.pixelSize: 13; x: 6; y: v.y + v.height + 4 }
                RoundButton {
                    visible: t.modelData[0].startsWith("/")
                    icon: "delete"; iconSize: 18; label: qsTr("Delete %1").arg(t.label)
                    width: 28; height: 28
                    anchors { right: parent.right; bottom: parent.bottom }
                    onTapped: {
                        if (Store.frame === t.modelData[0]) Store.set({ frame: "" })
                        Host.removeFrame(t.modelData[0])
                        f.own = Host.frames()
                    }
                }
            }
        }
    }
    Opt { width: parent.width; icon: "add_photo_alternate"; label: qsTr("Add your own"); sub: qsTr("PNG with a see-through middle"); onTapped: pick.open() }
    FileDialog {
        id: pick
        title: qsTr("Pick a PNG with a see-through middle")
        nameFilters: [qsTr("PNG images (*.png)")]
        onAccepted: {
            const p = Host.addFrame(selectedFile)
            f.own = Host.frames()
            if (p) Store.set({ frame: p })
            else f.say(qsTr("That picture has no see-through middle"))
        }
    }
}
