pragma Singleton
import QtQuick
import FluidCamera
import FluidCamera.Native

// What the core last said, and the way to ask it for things.
QtObject {
    id: store
    property string version
    property string install
    readonly property bool windows: Qt.platform.os === "windows"
    // Windows writes folders with the other slash.
    function slashes(path) { return windows && path ? path.replace(/\\/g, "/") : path }
    property var official: null
    property var cameras: []
    property var mics: []
    property var camera: null
    property var quality: null
    property string mic
    property string category: "photo"
    property string mode: "photo"
    property real zoom: 1
    property int shape: 0
    property int dual: 0
    property bool canDual: false
    property string frame
    property var adjust: ({ brightness: 50, contrast: 50, warmth: 50 })
    property var controls: ({})
    property var trouble: null
    property bool live: false
    property var rec: null
    property var settings: ({})
    property var lock: null
    property bool locked: false
    property var pages: []
    property var keys: ({})
    property var update: null

    property var latest: []
    property var captures: []
    property real level: 0
    property int seconds: 0
    property int count: 0
    property var page: null
    property var code: null
    property var link: null
    property var can: ({ shortcuts: false, text: false, update: false })
    // Only in this window
    property int timer: 0
    property bool light: false

    readonly property var cam: cameras.find(c => c.id === camera) || null
    readonly property bool video: category === "video"
    readonly property bool bg: mode === "bg"
    readonly property bool doc: mode === "doc"
    readonly property string recText: !rec ? "" : rec.kind === "photo" ? (count === 1 ? qsTr("1 photo") : qsTr("%1 photos").arg(count)) : duration(seconds) + (rec.paused ? " " + qsTr("paused") : "")
    readonly property string micName: mic === "off" || !mics.length ? qsTr("No microphone") : (mics.find(m => m.id === mic) || { name: qsTr("Default microphone") }).name

    signal flash()
    signal saved(var what)
    signal started(var what)
    signal stopped(var what)
    signal problem(string code, string text)
    signal pageAdded()
    signal pageText(string text)
    signal scanSaved()
    signal lockAnswer(var v)
    signal played()
    signal lowSpace()
    signal wish(string what)

    function call(cmd, args) {
        return JSON.parse(Core.call(cmd, JSON.stringify(args === undefined ? null : args)))
    }
    function set(o) { return call("set", o) }
    function setting(k, v) {
        const o = {}
        o[k] = v
        return call("settings", o)
    }
    function refresh() { captures = call("captures") }

    function duration(s) {
        const p = n => String(Math.floor(n)).padStart(2, "0")
        return (s >= 3600 ? Math.floor(s / 3600) + ":" : "") + p(s / 60 % 60) + ":" + p(s % 60)
    }
    function when(ms) {
        const d = new Date(ms), now = new Date()
        const day = x => new Date(x.getFullYear(), x.getMonth(), x.getDate()).getTime()
        const days = Math.round((day(now) - day(d)) / 86400000)
        const t = d.toLocaleTimeString(Qt.locale(), Locale.ShortFormat)
        const s = days === 0 ? qsTr("Today") : days === 1 ? qsTr("Yesterday") : d.toLocaleDateString(Qt.locale(), d.getFullYear() === now.getFullYear() ? "MMM d" : "MMM d, yyyy")
        return s + ", " + t
    }
    function tidy(path) {
        const home = Host.home
        path = slashes(path)
        return path && path.startsWith(home + "/") ? path.slice(home.length + 1) : path || ""
    }

    readonly property Connections events: Connections {
        target: Core
        function onTold(name, data) {
            const v = JSON.parse(data)
            switch (name) {
            case "state":
                for (const k in v)
                    store[k] = v[k]
                break
            case "latest": store.latest = v; break
            case "tick":
                if (v.count !== undefined) store.count = v.count
                if (v.seconds !== undefined) store.seconds = v.seconds
                break
            case "level": store.level = v; break
            case "seen":
                store.page = v.page
                store.code = v.code
                store.link = v.link || null
                break
            case "flash": store.flash(); break
            case "saved": store.saved(v); break
            case "started": store.count = 0; store.seconds = 0; store.started(v); break
            case "stopped": store.stopped(v); break
            case "thumb":
                store.captures = store.captures.map(c => c.path === v.path ? Object.assign({}, c, { thumb: v.thumb, length: v.length }) : c)
                store.latest = store.latest.map(c => c.path === v.path ? Object.assign({}, c, { thumb: v.thumb, length: v.length }) : c)
                break
            case "problem": store.problem(v.code, v.text); break
            case "page-added": store.pageAdded(); break
            case "page-text": store.pageText(v); break
            case "scan-saved": store.scanSaved(); break
            case "lock": store.lockAnswer(v); break
            case "played": store.played(); break
            case "low-space": store.lowSpace(); break
            case "do": store.wish(v); break
            }
        }
    }
}
