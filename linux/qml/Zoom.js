.pragma library
// Looking closer at a capture. `z` is the zoom (1 fits the window); `x` and `y` say how far the picture's centre is
// from the window's centre, in parts of the picture's size at 1×, so that they mean the same after a resize.
const MAX = 10
const DOUBLE = 2.5
const STEP = 1.5

/** The largest size with this width : height that fits in w × h. */
function fit(ratio, w, h) {
    const a = Math.min(w, h * ratio)
    return { w: a, h: a / ratio }
}

/** Keeps the zoom within its limits, and the picture's edges at or beyond the window's (or the picture centred). */
function limit(s, size, w, h) {
    let z = Math.max(1, Math.min(MAX, s.z || 1))
    if (z < 1.03) z = 1
    const mx = size.w > 0 ? Math.max(0, (size.w * z - w) / 2 / size.w) : 0
    const my = size.h > 0 ? Math.max(0, (size.h * z - h) / 2 / size.h) : 0
    return { z: z, x: Math.max(-mx, Math.min(mx, s.x)), y: Math.max(-my, Math.min(my, s.y)) }
}

/** Zooms to `z` so that what was at `from` is at `to` (points from the window's centre, in pixels). */
function at(s, z, from, to, size, w, h) {
    z = Math.max(1, Math.min(MAX, z))
    const k = z / s.z
    return limit({ z: z, x: (to.x - (from.x - s.x * size.w) * k) / size.w, y: (to.y - (from.y - s.y * size.h) * k) / size.h }, size, w, h)
}

function text(z, fitText) {
    return z === 1 ? fitText : (z < 9.95 ? z.toFixed(1) : "10") + "×"
}
