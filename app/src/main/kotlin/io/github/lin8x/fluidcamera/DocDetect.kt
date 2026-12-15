package io.github.lin8x.fluidcamera

import android.graphics.Bitmap
import android.graphics.PointF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** Four corners, each 0..1 across and down the upright picture: top-left, top-right, bottom-right, bottom-left. */
typealias Quad = List<PointF>

/**
 * Finds a document's edges, light enough to run on every analysis frame (no OpenCV).
 *
 * On a ~120-pixel copy of the brightness: blur, split light from dark with Otsu's threshold, take the biggest
 * light region that isn't the whole background, and read its four corners as the points furthest towards each
 * corner of the frame. Results are smoothed over frames; when the corners hold still for about a second,
 * [steady] fires (for the Auto shutter).
 */
class DocDetect {
    /** The live quad (smoothed), or null when no page is in view. */
    var quad by mutableStateOf<Quad?>(null); private set
    /** Set by the camera screen: called on the main thread once the page has been steady for ~1 s. */
    @Volatile var onSteady: (() -> Unit)? = null
    @Volatile var enabled = true

    private val main = Handler(Looper.getMainLooper())
    private var smooth: FloatArray? = null
    private var misses = 0
    private var steadySince = 0L
    private var fired = false
    private var last = 0L

    val analyzer = ImageAnalysis.Analyzer { img ->
        try {
            val now = SystemClock.elapsedRealtime()
            if (!enabled || now - last < 90) return@Analyzer
            last = now
            val plane = img.planes[0]
            val buf = plane.buffer.apply { rewind() }
            val q = findQuad(img.width, img.height, img.imageInfo.rotationDegrees) { x, y -> buf.get(y * plane.rowStride + x).toInt() and 255 }
            update(q, now)
        } catch (_: Exception) {
        } finally { img.close() }
    }

    /** Clears the live result (after a shot, or switching type). */
    fun reset() { smooth = null; misses = 0; steadySince = 0L; fired = false; main.post { quad = null } }

    private fun update(q: FloatArray?, now: Long) {
        if (q == null) {
            if (++misses >= 5) { smooth = null; steadySince = 0L; fired = false; main.post { quad = null } }
            return
        }
        misses = 0
        val s = smooth
        val moved: Float
        if (s == null) { smooth = q.copyOf(); moved = 1f }
        else {
            var m = 0f
            for (i in 0 until 8) { m = max(m, abs(q[i] - s[i])); s[i] += (q[i] - s[i]) * 0.35f }
            moved = m
        }
        val out = smooth!!.copyOf()
        main.post { quad = toQuad(out) }
        if (moved < 0.02f) {
            if (steadySince == 0L) steadySince = now
            if (!fired && now - steadySince > 1000) { fired = true; main.post { onSteady?.invoke() } }
        } else { steadySince = 0L; fired = false }
    }

    companion object {
        fun toQuad(a: FloatArray): Quad = List(4) { PointF(a[it * 2], a[it * 2 + 1]) }

        /** The corners found in an upright still photo (gallery imports), or null. */
        fun inBitmap(b: Bitmap): Quad? {
            val sw = 160; val sh = max(1, 160 * b.height / b.width)
            val small = Bitmap.createScaledBitmap(b, sw, sh, true)
            val px = IntArray(sw * sh).also { small.getPixels(it, 0, sw, 0, 0, sw, sh) }
            if (small !== b) small.recycle()
            return findQuad(sw, sh, 0) { x, y -> val p = px[y * sw + x]; (((p shr 16) and 255) * 77 + ((p shr 8) and 255) * 150 + (p and 255) * 29) shr 8 }?.let { toQuad(it) }
        }

        /**
         * Looks for a page in a w×h brightness image read through [lum]; returns 8 numbers (TL, TR, BR, BL as x,y
         * pairs, 0..1 in the upright picture after turning by [rotation] degrees), or null.
         */
        fun findQuad(w: Int, h: Int, rotation: Int, lum: (Int, Int) -> Int): FloatArray? {
            val step = max(1, max(w, h) / 120)
            val sw = w / step; val sh = h / step
            if (sw < 16 || sh < 16) return null
            var g = IntArray(sw * sh)
            for (y in 0 until sh) for (x in 0 until sw) g[y * sw + x] = lum(x * step, y * step)
            repeat(2) { g = blur(g, sw, sh) }
            val t = otsu(g)
            // Biggest light region (4-connected) that isn't the whole background.
            val label = IntArray(sw * sh)
            val stack = IntArray(sw * sh)
            var best = -1; var bestArea = 0; var next = 1
            var bestTouch = 0
            for (start in 0 until sw * sh) {
                if (label[start] != 0 || g[start] <= t) continue
                val id = next++
                var sp = 0; stack[sp++] = start; label[start] = id
                var area = 0; var touch = 0
                while (sp > 0) {
                    val i = stack[--sp]; area++
                    val x = i % sw; val y = i / sw
                    if (x == 0 || y == 0 || x == sw - 1 || y == sh - 1) touch++
                    if (x > 0) { val j = i - 1; if (label[j] == 0 && g[j] > t) { label[j] = id; stack[sp++] = j } }
                    if (x < sw - 1) { val j = i + 1; if (label[j] == 0 && g[j] > t) { label[j] = id; stack[sp++] = j } }
                    if (y > 0) { val j = i - sw; if (label[j] == 0 && g[j] > t) { label[j] = id; stack[sp++] = j } }
                    if (y < sh - 1) { val j = i + sw; if (label[j] == 0 && g[j] > t) { label[j] = id; stack[sp++] = j } }
                }
                // A region hugging most of the frame's edge is the table or wall, not the page.
                if (touch > (sw + sh) / 2) continue
                if (area > bestArea) { bestArea = area; best = id; bestTouch = touch }
            }
            val total = sw * sh
            if (best < 0 || bestArea < total * 0.08f || bestArea > total * 0.97f) return null
            // Corners: the region's points furthest towards each corner of the frame.
            var tl = 0; var tr = 0; var br = 0; var bl = 0
            var vtl = Int.MAX_VALUE; var vtr = Int.MIN_VALUE; var vbr = Int.MIN_VALUE; var vbl = Int.MAX_VALUE
            for (i in 0 until total) {
                if (label[i] != best) continue
                val x = i % sw; val y = i / sw
                val s = x + y; val d = x - y
                if (s < vtl) { vtl = s; tl = i }
                if (s > vbr) { vbr = s; br = i }
                if (d > vtr) { vtr = d; tr = i }
                if (d < vbl) { vbl = d; bl = i }
            }
            val pts = floatArrayOf(
                (tl % sw + .5f) / sw, (tl / sw + .5f) / sh, (tr % sw + .5f) / sw, (tr / sw + .5f) / sh,
                (br % sw + .5f) / sw, (br / sw + .5f) / sh, (bl % sw + .5f) / sw, (bl / sw + .5f) / sh,
            )
            // It should look like a page: a quad filling most of the region, not a thin sliver.
            val qa = quadArea(pts) * total
            if (qa < bestArea * 0.6f || qa > bestArea * 1.6f) return null
            if (minSide(pts, sw, sh) < 0.12f) return null
            return order(turn(pts, rotation))
        }

        private fun blur(a: IntArray, w: Int, h: Int): IntArray {
            val o = IntArray(a.size)
            for (y in 0 until h) for (x in 0 until w) {
                var s = 0; var n = 0
                for (dy in -1..1) { val yy = y + dy; if (yy < 0 || yy >= h) continue
                    for (dx in -1..1) { val xx = x + dx; if (xx < 0 || xx >= w) continue; s += a[yy * w + xx]; n++ } }
                o[y * w + x] = s / n
            }
            return o
        }

        private fun otsu(a: IntArray): Int {
            val hist = IntArray(256); for (v in a) hist[v.coerceIn(0, 255)]++
            val total = a.size; var sum = 0.0; for (i in 0..255) sum += i * hist[i].toDouble()
            var sumB = 0.0; var wB = 0; var best = 0.0; var t = 128
            for (i in 0..255) {
                wB += hist[i]; if (wB == 0) continue
                val wF = total - wB; if (wF == 0) break
                sumB += i * hist[i].toDouble()
                val mB = sumB / wB; val mF = (sum - sumB) / wF
                val between = wB.toDouble() * wF * (mB - mF) * (mB - mF)
                if (between > best) { best = between; t = i }
            }
            return t
        }

        fun quadArea(p: FloatArray): Float {
            var a = 0f
            for (i in 0 until 4) { val j = (i + 1) % 4; a += p[i * 2] * p[j * 2 + 1] - p[j * 2] * p[i * 2 + 1] }
            return abs(a) / 2f
        }

        private fun minSide(p: FloatArray, w: Int, h: Int): Float {
            var m = Float.MAX_VALUE
            for (i in 0 until 4) { val j = (i + 1) % 4; m = minOf(m, hypot(((p[i * 2] - p[j * 2]) * w).toDouble(), ((p[i * 2 + 1] - p[j * 2 + 1]) * h).toDouble()).toFloat() / max(w, h)) }
            return m
        }

        /** Turns 0..1 points from the sensor's orientation to the upright picture. */
        fun turn(p: FloatArray, rotation: Int): FloatArray {
            val o = FloatArray(8)
            for (i in 0 until 4) {
                val x = p[i * 2]; val y = p[i * 2 + 1]
                val (nx, ny) = when (rotation) { 90 -> (1 - y) to x; 180 -> (1 - x) to (1 - y); 270 -> y to (1 - x); else -> x to y }
                o[i * 2] = nx; o[i * 2 + 1] = ny
            }
            return o
        }

        /** Orders four points as top-left, top-right, bottom-right, bottom-left. */
        fun order(p: FloatArray): FloatArray {
            val pts = List(4) { p[it * 2] to p[it * 2 + 1] }
            val tl = pts.minBy { it.first + it.second }; val br = pts.maxBy { it.first + it.second }
            val tr = pts.maxBy { it.first - it.second }; val bl = pts.minBy { it.first - it.second }
            return floatArrayOf(tl.first, tl.second, tr.first, tr.second, br.first, br.second, bl.first, bl.second)
        }
    }
}
