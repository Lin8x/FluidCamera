package io.github.lin8x.fluidcamera

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Zoom math, kept free of Android so it is unit tested. Zoom goes from the camera's minimum (for example
 * 0.5× on the ultra-wide) to [MAX]. Up to the camera's own maximum the camera zooms; past it FluidCamera
 * crops (photos) and scales the preview, so any value up to 200× works.
 */
object Zoom {
    const val MAX = 200f

    /** Dial position 0..1 for a zoom value, on a log scale so every doubling takes the same distance. */
    fun toDial(z: Float, min: Float, max: Float): Float =
        (ln(z / min) / ln(max / min)).coerceIn(0f, 1f)

    fun fromDial(t: Float, min: Float, max: Float): Float =
        (min * (max / min).pow(t.coerceIn(0f, 1f))).coerceIn(min, max)

    /** The lens buttons: the ultra-wide (if any), 1×, 2× and 5× (2× only on the front camera). */
    fun stops(min: Float, front: Boolean): List<Float> {
        val list = mutableListOf<Float>()
        // The real minimum (e.g. 0.56 on a Pixel), not a rounded one, so the widest button is truly the widest.
        if (min < 0.95f) list += min
        list += 1f
        list += 2f
        if (!front) list += 5f
        return list
    }

    /** Snaps to a lens stop when within about 3 %, so 1× and 2× are easy to hit with the dial. */
    fun snap(z: Float, stops: List<Float>): Float {
        for (s in stops) if (abs(ln(z / s)) < 0.03f) return s
        return z
    }

    /** "0.5×" as ".5×", "1.4×", "12×". */
    fun label(z: Float, withX: Boolean = true): String {
        val s = if (z < 10f) {
            val r = (z * 10).roundToInt() / 10f
            if (r == r.toInt().toFloat()) r.toInt().toString() else r.toString().removePrefix("0")
        } else z.roundToInt().toString()
        return if (withX) "$s×" else s
    }

    /** Dial notches: one every 1/40 of the dial, which feels like a physical detent without buzzing. */
    fun notch(t: Float): Int = (t * 40f).toInt()

    /**
     * How a requested zoom splits between the camera and FluidCamera's own crop. Returns the ratio to give
     * the camera and the extra crop factor (1 when the camera can do it all).
     */
    fun split(z: Float, cameraMax: Float): Pair<Float, Float> =
        if (z <= cameraMax) z to 1f else cameraMax to (z / cameraMax)

    /** The highest zoom the dial offers: 200× for photos, the camera's own maximum for video. */
    fun dialMax(cameraMax: Float, video: Boolean): Float = if (video) cameraMax else maxOf(cameraMax, MAX)
}
