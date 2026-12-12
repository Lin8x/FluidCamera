package io.github.lin8x.fluidcamera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.exifinterface.media.ExifInterface
import java.io.File
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * On-device photo enhancement, run after the photo is taken (never in the shutter's way), fully offline:
 * - auto levels: sets the black and white points from the photo's own histogram
 * - low light: lifts dark photos with a gentle curve, and lifts shadows more than highlights (local tone)
 * - detail: light sharpening, turned down in dark photos so it doesn't sharpen noise
 * Plain code, no model files and nothing downloaded. It keeps the photo's EXIF (orientation, time, exposure).
 */
object Enhance {
    data class Options(val levels: Boolean = true, val lowLight: Boolean = true, val sharpen: Boolean = true)

    /** Enhances the JPEG in [file] in place. Returns false (file untouched) if it couldn't. */
    fun apply(file: File, o: Options, lowRam: Boolean): Boolean = runCatching {
        if (!o.levels && !o.lowLight && !o.sharpen) return true
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0) return false
        val pixels = bounds.outWidth.toLong() * bounds.outHeight
        val sample = if (lowRam && pixels > 8_000_000) 2 else 1
        val src = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
            inMutable = true; inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888
        }) ?: return false
        val w = src.width; val h = src.height

        // 1. Statistics from a small copy: brightness percentiles and the average.
        val small = Bitmap.createScaledBitmap(src, 256, max(1, 256 * h / w), true)
        val hist = IntArray(256)
        val sp = IntArray(small.width * small.height).also { small.getPixels(it, 0, small.width, 0, 0, small.width, small.height) }
        var sum = 0L
        for (p in sp) { val y = luma(p); hist[y]++; sum += y }
        val n = sp.size
        val mean = sum.toFloat() / n / 255f
        val lo = if (o.levels) percentile(hist, n, 0.004f).coerceAtMost(40) else 0
        val hi = if (o.levels) percentile(hist, n, 0.997f).coerceAtLeast(200) else 255
        val dark = o.lowLight && mean < 0.38f
        // Gamma that brings a dark photo's average up toward the middle, never more than a gentle lift.
        val gamma = if (dark) (ln(0.42) / ln(mean.toDouble().coerceAtLeast(0.05))).toFloat().coerceIn(0.62f, 1f) else 1f
        val curve = IntArray(256) { v ->
            val x = ((v - lo).toFloat() / max(1, hi - lo)).coerceIn(0f, 1f)
            (x.toDouble().pow(gamma.toDouble()) * 255.0).toInt().coerceIn(0, 255)
        }

        // 2. Local brightness (very blurred) for the shadow lift, and a lightly blurred copy for sharpening.
        val shadow = if (dark) 0.35f else if (o.lowLight) 0.15f else 0f
        val local = if (shadow > 0f) Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(src, max(1, w / 32), max(1, h / 32), true), w, h, true) else null
        val amount = if (!o.sharpen) 0f else if (dark) 0.15f else 0.35f
        val soft = if (amount > 0f) Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(src, max(1, w / 2), max(1, h / 2), true), w, h, true) else null

        val row = IntArray(w); val lrow = IntArray(w); val srow = IntArray(w)
        for (y in 0 until h) {
            src.getPixels(row, 0, w, 0, y, w, 1)
            local?.getPixels(lrow, 0, w, 0, y, w, 1)
            soft?.getPixels(srow, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val p = row[x]
                var r = (p shr 16) and 255; var g = (p shr 8) and 255; var b = p and 255
                if (amount > 0f) {
                    val q = srow[x]
                    r = (r + amount * (r - ((q shr 16) and 255))).toInt().coerceIn(0, 255)
                    g = (g + amount * (g - ((q shr 8) and 255))).toInt().coerceIn(0, 255)
                    b = (b + amount * (b - (q and 255))).toInt().coerceIn(0, 255)
                }
                r = curve[r]; g = curve[g]; b = curve[b]
                if (local != null) {
                    val l = luma(lrow[x]) / 255f
                    val gain = 1f + shadow * (1f - l) * (1f - l)
                    r = min(255, (r * gain).toInt()); g = min(255, (g * gain).toInt()); b = min(255, (b * gain).toInt())
                }
                row[x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            src.setPixels(row, 0, w, 0, y, w, 1)
        }
        small.recycle(); local?.recycle(); soft?.recycle()

        val keep = TAGS.associateWith { ExifInterface(file).getAttribute(it) }
        val tmp = File(file.parentFile, file.name + ".enh")
        tmp.outputStream().use { src.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        src.recycle()
        val exif = ExifInterface(tmp)
        keep.forEach { (k, v) -> if (v != null) exif.setAttribute(k, v) }
        exif.setAttribute(ExifInterface.TAG_SOFTWARE, "FluidCamera (enhanced)")
        exif.saveAttributes()
        if (!tmp.renameTo(file)) { tmp.copyTo(file, overwrite = true); tmp.delete() }
        true
    }.getOrDefault(false)

    private fun luma(p: Int) = (((p shr 16) and 255) * 77 + ((p shr 8) and 255) * 150 + (p and 255) * 29) shr 8

    private fun percentile(hist: IntArray, n: Int, q: Float): Int {
        val target = (n * q).toLong(); var acc = 0L
        for (i in 0..255) { acc += hist[i]; if (acc >= target) return i }
        return 255
    }

    private val TAGS = listOf(
        ExifInterface.TAG_ORIENTATION, ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_DATETIME_DIGITIZED, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_EXPOSURE_TIME,
        ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_FOCAL_LENGTH,
        ExifInterface.TAG_FLASH, ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL,
    )
}
