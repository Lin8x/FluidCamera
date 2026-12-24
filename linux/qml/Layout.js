.pragma library
// The one place that names the window sizes. Same numbers as the Android app's Breakpoints.kt and the
// mockup. A layout is chosen from the space the window has, never from what kind of computer it is.
const MEDIUM = 600        // wide enough for two panes
const EXPANDED = 840
const VERY_WIDE = 1200    // room for the controls dock and the details column
const ULTRA_WIDE = 1500   // room for names next to the tools
const SHORT = 480         // headers shrink, navigation sits at the side
const VERY_SHORT = 360    // only the essentials
const SIDEWAYS = 1.15     // this much wider than tall: controls beside the picture

/** The arrangement for a window: "stack" (one column), "mid" (rail at the side) or "side" (controls at the side). */
function shape(w, h) {
    const side = w > h * SIDEWAYS
    const tall = h >= SHORT
    return {
        name: side ? "side" : w < MEDIUM ? "stack" : "mid",
        dock: side && w >= VERY_WIDE && tall,
        labels: side && w >= ULTRA_WIDE && tall,
        short: !tall,
        veryShort: h < VERY_SHORT,
        two: w >= MEDIUM,
        details: w >= VERY_WIDE
    }
}

/** Where the camera screen's parts go: rail, view, controls and dock as {x, y, w, h}. */
function camera(w, h) {
    const s = shape(w, h)
    const controls = 238
    if (s.name === "stack")
        return { shape: s, rail: box(0, 0, w, 48), view: box(0, 48, w, h - 48 - controls), controls: box(0, h - controls, w, controls), dock: box(w, 0, 0, h) }
    const rail = s.labels ? 176 : s.short ? 52 : 56
    if (s.name === "mid")
        return { shape: s, rail: box(0, 0, rail, h), view: box(rail, 0, w - rail, h - controls), controls: box(rail, h - controls, w - rail, controls), dock: box(w, 0, 0, h) }
    const dock = s.labels ? 320 : s.dock ? 288 : 0
    const side = s.veryShort ? 84 : s.short ? 212 : s.labels ? 208 : s.dock ? 192 : 184
    return { shape: s, rail: box(0, 0, rail, h), view: box(rail, 0, w - rail - side - dock, h), controls: box(w - dock - side, 0, side, h), dock: box(w - dock, 0, dock, h) }
}
function box(x, y, w, h) { return { x: x, y: y, w: Math.max(0, w), h: Math.max(0, h) } }

/** How many tool buttons fit on the rail next to the fixed ones. */
function toolRoom(w, h, s) {
    return Math.floor(((s.name === "stack" ? w - 8 : h - 16) - (s.dock ? 44 : 88)) / 44)
}

const RATIOS = [["16:9", 16 / 9], ["4:3", 4 / 3], ["1:1", 1], ["9:16", 9 / 16]]
