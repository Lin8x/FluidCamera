import QtQuick
import FluidCamera
import "Layout.js" as Layout

Rectangle {
    id: s
    property int count: 0
    property string sheet
    signal open(string what)
    signal shoot()
    signal show(var item)
    signal say(string text)
    signal codeTapped()
    readonly property var at: Layout.camera(width, height)
    readonly property color ink: Store.light ? "#1b2223" : "white"
    color: Store.light ? "#fffaf0" : "black"
    Behavior on color { ColorAnimation { duration: Theme.calm } }

    Viewfinder {
        x: s.at.view.x; y: s.at.view.y; width: s.at.view.w; height: s.at.view.h
        shape: s.at.shape
        count: s.count
        onOpen: w => s.open(w)
        onCodeTapped: s.codeTapped()
    }
    Rail {
        id: rail
        x: s.at.rail.x; y: s.at.rail.y; width: s.at.rail.w; height: s.at.rail.h
        shape: s.at.shape
        screenW: s.width
        screenH: s.height
        ink: s.ink
        sheet: s.sheet
        onOpen: w => s.open(w)
    }
    Shutter {
        x: s.at.controls.x; y: s.at.controls.y; width: s.at.controls.w; height: s.at.controls.h
        shape: s.at.shape
        ink: s.ink
        count: s.count
        onOpen: w => s.open(w)
        onShoot: s.shoot()
    }
    Loader {
        active: s.at.shape.dock
        x: s.at.dock.x; y: 0; width: s.at.dock.w; height: s.at.dock.h
        sourceComponent: Rectangle {
            color: "#0d1314"
            Rectangle { width: 1; height: parent.height; color: "#232d2e" }
            Scroller {
                anchors.fill: parent
                pad: 16
                Controls { docked: true; width: parent.width }
                Label { text: qsTr("Latest"); color: Theme.cam; font.weight: Font.Bold; topPadding: 16; bottomPadding: 4 }
                Label { visible: Store.locked || !Store.latest.length; text: Store.locked ? qsTr("Captures are locked") : qsTr("Nothing here yet."); color: "#e6eeed"; opacity: 0.8 }
                Grid {
                    columns: 3
                    spacing: 6
                    Repeater {
                        model: Store.latest
                        Tap {
                            required property var modelData
                            label: qsTr("Open %1").arg(modelData.name)
                            width: (parent.parent.width - 12) / 3
                            height: width * 10 / 16
                            radius: 6
                            onTapped: s.show(modelData)
                            Thumb { anchors.fill: parent; item: parent.modelData; pixels: 120 }
                        }
                    }
                }
            }
        }
    }
    Panel {
        what: s.sheet
        shape: s.at.shape
        tools: rail.tools
        onClose: s.sheet = ""
        onOpen: w => s.open(w)
        onSay: t => s.say(t)
    }
    // A moment of dimming when the arrangement changes, so that nothing seems to jump.
    readonly property string arrangement: at.shape.name + at.shape.short + at.shape.veryShort + at.shape.dock + at.shape.labels
    onArrangementChanged: if (Theme.calm) settle.restart()
    NumberAnimation { id: settle; targets: [rail]; property: "opacity"; from: 0.2; to: 1; duration: 180 }
}
