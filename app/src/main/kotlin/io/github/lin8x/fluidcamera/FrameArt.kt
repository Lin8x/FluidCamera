package io.github.lin8x.fluidcamera

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Photo frames and stickers. Built-in frames are drawn in code (no image files, fully offline); your own frames
 * are PNGs whose see-through parts show the photo. The same drawing is used for the live viewfinder and for the
 * saved photo, so what you see is exactly what you get.
 */
object FrameArt {
    /** id, name, short description (the mockup's seven). */
    val BUILT_IN = listOf(
        Triple("polaroid", R.string.frame_instant, R.string.frame_instant_sub),
        Triple("film", R.string.frame_film, R.string.frame_film_sub),
        Triple("postcard", R.string.frame_postcard, R.string.frame_postcard_sub),
        Triple("party", R.string.frame_party, R.string.frame_party_sub),
        Triple("heart", R.string.frame_hearts, R.string.frame_hearts_sub),
        Triple("ticket", R.string.frame_ticket, R.string.frame_ticket_sub),
        Triple("cover", R.string.frame_cover, R.string.frame_cover_sub),
    )
    private const val MINE = "mine:"

    fun isBuiltIn(id: String) = BUILT_IN.any { it.first == id }
    fun isMine(id: String) = id.startsWith(MINE)

    // ---- your own frames ----

    fun dir(context: Context) = File(context.filesDir, "frames").apply { mkdirs() }
    fun mine(context: Context): List<String> = dir(context).listFiles { f -> f.extension == "png" }?.sortedBy { it.lastModified() }?.map { MINE + it.name } ?: emptyList()
    fun fileOf(context: Context, id: String) = File(dir(context), id.removePrefix(MINE))

    /** Copies a picked image into FluidCamera's own folder as a PNG. Returns its id, or null. */
    fun add(context: Context, uri: Uri): String? = runCatching {
        val bmp = context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) } ?: return null
        val f = File(dir(context), "frame-${UUID.randomUUID()}.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        MINE + f.name
    }.getOrNull()

    fun delete(context: Context, id: String) { if (isMine(id)) fileOf(context, id).delete() }

    private val cache = HashMap<String, Bitmap>()
    private fun bitmapOf(context: Context, id: String): Bitmap? = synchronized(cache) {
        cache[id] ?: BitmapFactory.decodeFile(fileOf(context, id).path)?.also { cache[id] = it }
    }

    // ---- drawing ----

    /** Draws frame [id] over a w×h picture on [c]. */
    fun draw(context: Context, c: Canvas, w: Float, h: Float, id: String, date: Date = Date()) {
        if (isMine(id)) { bitmapOf(context, id)?.let { c.drawBitmap(it, null, RectF(0f, 0f, w, h), Paint(Paint.FILTER_BITMAP_FLAG)) }; return }
        val u = w / 100f // 1 % of the width, like the mockup's cqw
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val serif = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC)
        fun band(l: Float, t: Float, r: Float, b: Float, color: Int) { p.style = Paint.Style.FILL; p.color = color; c.drawRect(l, t, r, b, p) }
        fun border(top: Float, right: Float, bottom: Float, left: Float, color: Int) {
            band(0f, 0f, w, top, color); band(0f, h - bottom, w, h, color); band(0f, 0f, left, h, color); band(w - right, 0f, w, h, color)
        }
        fun text(s: String, x: Float, y: Float, size: Float, color: Int, tf: Typeface = Typeface.DEFAULT_BOLD, align: Paint.Align = Paint.Align.LEFT, shadow: Boolean = false) {
            val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color; typeface = tf; textAlign = align
                if (shadow) setShadowLayer(size * 0.12f, 0f, size * 0.06f, 0x88000000.toInt()) }
            c.drawText(s, x, y, t)
        }
        fun emoji(s: String, x: Float, y: Float, size: Float, deg: Float) {
            c.save(); c.rotate(deg, x, y)
            val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; textAlign = Paint.Align.CENTER; setShadowLayer(size * 0.06f, 0f, 0f, 0x73000000) }
            c.drawText(s, x, y + size * 0.35f, t); c.restore()
        }
        when (id) {
            "polaroid" -> {
                border(4 * u, 4 * u, 17 * u, 4 * u, 0xFFFBFAF6.toInt())
                text(SimpleDateFormat("MMM d", Locale.getDefault()).format(date), w / 2, h - 6.5f * u, 6 * u, 0xFF3D3A35.toInt(), serif, Paint.Align.CENTER)
            }
            "film" -> {
                band(0f, 0f, w, 3 * u, Color.BLACK); band(0f, h - 3 * u, w, h, Color.BLACK)
                for (x0 in listOf(0f, w - 9 * u)) {
                    band(x0, 0f, x0 + 9 * u, h, 0xFF111111.toInt())
                    p.color = 0xFFE9E4D8.toInt()
                    var y = 2.4f * u
                    while (y < h) { c.drawRoundRect(RectF(x0 + 2.7f * u, y, x0 + 6.3f * u, y + 3 * u), 0.6f * u, 0.6f * u, p); y += 8 * u }
                }
                c.save(); c.rotate(90f, w - 4.5f * u, h * 0.7f)
                text("FLUID 400", w - 4.5f * u, h * 0.7f + 1 * u, 2.6f * u, 0xFFFF9A3C.toInt(), align = Paint.Align.CENTER)
                c.restore()
            }
            "postcard" -> {
                border(3.5f * u, 3.5f * u, 3.5f * u, 3.5f * u, 0xFFF3EAD8.toInt())
                p.style = Paint.Style.STROKE; p.strokeWidth = 0.5f * u; p.color = 0xFFC8463A.toInt()
                c.drawRect(4.55f * u, 4.55f * u, w - 4.55f * u, h - 4.55f * u, p)
                text(context.getString(R.string.frame_postcard_line1), 7 * u, 12 * u, 6 * u, Color.WHITE, serif, shadow = true)
                val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 15 * u; typeface = Typeface.DEFAULT_BOLD; letterSpacing = -0.03f }
                val line2 = context.getString(R.string.frame_postcard_line2)
                big.color = 0xFF2C6A90.toInt(); c.drawText(line2, 7 * u, 27 * u, big)
                big.style = Paint.Style.FILL; big.color = 0xFFFFD24A.toInt(); c.drawText(line2, 6 * u, 26 * u, big)
                big.style = Paint.Style.STROKE; big.strokeWidth = 0.5f * u; big.color = 0xFFC8463A.toInt(); c.drawText(line2, 6 * u, 26 * u, big)
                // The stamp: white, dashed red edge, a little mountain.
                val s = RectF(w - 21 * u, 6 * u, w - 6 * u, 24 * u)
                p.style = Paint.Style.FILL; p.color = Color.WHITE; c.drawRect(s, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 1 * u; p.color = 0xFFC8463A.toInt(); p.pathEffect = DashPathEffect(floatArrayOf(1.6f * u, 1f * u), 0f); c.drawRect(s, p)
                p.pathEffect = null; p.style = Paint.Style.FILL; p.color = 0xFF2C6A90.toInt()
                c.drawPath(Path().apply { moveTo(s.left + 3 * u, s.bottom - 4 * u); lineTo(s.centerX() - 1 * u, s.top + 6 * u); lineTo(s.centerX() + 1.5f * u, s.top + 9 * u)
                    lineTo(s.centerX() + 3 * u, s.top + 7.5f * u); lineTo(s.right - 3 * u, s.bottom - 4 * u); close() }, p)
            }
            "party" -> {
                // Confetti in the top and bottom bands, stickers in the corners.
                val dots = listOf(0xFFFF5FA2.toInt(), 0xFFFFE066.toInt(), 0xFF5FD4D0.toInt())
                val rnd = java.util.Random(7)
                repeat(70) { i ->
                    val y = if (i % 2 == 0) rnd.nextFloat() * h * 0.16f else h - rnd.nextFloat() * h * 0.16f
                    p.color = dots[i % 3]; c.drawCircle(rnd.nextFloat() * w, y, (0.7f + rnd.nextFloat() * 0.4f) * u, p)
                }
                emoji("🎉", 12 * u, 11 * u, 13 * u, -14f); emoji("⭐", 85 * u, 10 * u, 9 * u, 12f); emoji("⭐", 73 * u, 19 * u, 6 * u, -8f)
                emoji("🎂", 83 * u, h - 13 * u, 14 * u, 8f); emoji("✨", 14 * u, h - 12 * u, 10 * u, 0f)
            }
            "heart" -> {
                emoji("❤️", 10 * u, 10 * u, 12 * u, -18f); emoji("💗", 88 * u, 9 * u, 8 * u, 16f)
                emoji("❤️", 88 * u, h - 11 * u, 12 * u, -10f); emoji("✨", 11 * u, h - 10 * u, 8 * u, 0f)
            }
            "ticket" -> {
                border(3 * u, 3 * u, 3 * u, 13 * u, 0xFFE8C547.toInt())
                p.style = Paint.Style.STROKE; p.strokeWidth = 0.7f * u; p.color = 0xFF7A5D00.toInt(); p.pathEffect = DashPathEffect(floatArrayOf(1.5f * u, 1f * u), 0f)
                c.drawLine(11.5f * u, 0f, 11.5f * u, h, p); p.pathEffect = null
                c.save(); c.rotate(-90f, 6.2f * u, h / 2)
                val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 4 * u; color = 0xFF5A4400.toInt(); typeface = Typeface.DEFAULT_BOLD; letterSpacing = 0.15f; textAlign = Paint.Align.CENTER }
                c.drawText(context.getString(R.string.frame_ticket_line), 6.2f * u, h / 2 + 1.4f * u, t)
                c.restore()
            }
            "cover" -> {
                val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 22 * u; color = Color.WHITE; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER; letterSpacing = -0.03f; setShadowLayer(2 * u, 0f, 0.6f * u, 0x59000000) }
                c.drawText("FLUID", w / 2, 3 * u + 18 * u, title)
                val lines = context.getString(R.string.frame_cover_lines).split("\n")
                lines.forEachIndexed { i, s -> text(s, 5 * u, h - 7 * u - 4.6f * u - (lines.size - 1 - i) * 8.6f * u, 8 * u, Color.WHITE, shadow = true) }
                text(context.getString(R.string.frame_cover_small), 5 * u, h - 7 * u, 3.6f * u, 0xFFFFE066.toInt(), shadow = true)
                // A little barcode.
                val b = RectF(w - 17 * u, h - 14 * u, w - 5 * u, h - 6 * u)
                p.style = Paint.Style.FILL; p.color = Color.WHITE; c.drawRect(b, p); p.color = 0xFF111111.toInt()
                var x = b.left + 1 * u; var k = 0
                while (x < b.right - 1 * u) { val bw = if (k % 3 == 0) 0.5f * u else 0.3f * u; c.drawRect(x, b.top + 1 * u, x + bw, b.bottom - 1 * u, p); x += bw + if (k % 2 == 0) 0.5f * u else 0.7f * u; k++ }
            }
        }
    }

    // ---- saving ----

    /**
     * Draws the frame into the JPEG in [file] (turned the right way up first), keeping its main EXIF.
     * If [keepPlain] is set, the photo without the frame is first copied to [plainCopy].
     */
    fun burn(context: Context, file: File, id: String) {
        val keep = listOf(ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_F_NUMBER,
            ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL).associateWith { ExifInterface(file).getAttribute(it) }
        val deg = ExifInterface(file).rotationDegrees
        val raw = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inMutable = true }) ?: return
        val bmp = if (deg == 0) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(deg.toFloat()) }, true).also { if (it !== raw) raw.recycle() }
        val out = if (bmp.isMutable) bmp else bmp.copy(Bitmap.Config.ARGB_8888, true).also { bmp.recycle() }
        draw(context, Canvas(out), out.width.toFloat(), out.height.toFloat(), id)
        file.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        out.recycle()
        val exif = ExifInterface(file)
        keep.forEach { (k, v) -> if (v != null) exif.setAttribute(k, v) }
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        exif.saveAttributes()
    }

    /** A see-through PNG to design a frame on, with the safe area marked, saved to Downloads. */
    fun saveTemplate(context: Context, ratio: String): Boolean {
        val (w, h) = when (ratio) { "16:9" -> 3840 to 2160; "1:1" -> 3000 to 3000; "9:16" -> 2160 to 3840; else -> 3000 to 4000 }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = w / 400f; color = 0x99FF4FA0.toInt()
            pathEffect = DashPathEffect(floatArrayOf(w / 60f, w / 90f), 0f) }
        // Keep important things outside this line; the middle should stay see-through to show the photo.
        val m = minOf(w, h) * 0.1f
        c.drawRect(m, m, w - m, h - m, p)
        val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = w / 45f; color = 0x99FF4FA0.toInt(); textAlign = Paint.Align.CENTER }
        c.drawText(context.getString(R.string.frame_template_hint), w / 2f, m * 0.6f, t)
        return savePng(context, bmp, "FluidCamera-frame-${ratio.replace(':', 'x')}.png")
    }

    /** A built-in frame on its own (see-through middle), saved to Downloads to start your own from. */
    fun saveBuiltIn(context: Context, id: String): Boolean {
        val bmp = Bitmap.createBitmap(3000, 4000, Bitmap.Config.ARGB_8888)
        draw(context, Canvas(bmp), 3000f, 4000f, id)
        return savePng(context, bmp, "FluidCamera-frame-$id.png")
    }

    private fun savePng(context: Context, bmp: Bitmap, name: String): Boolean = runCatching {
        val cr = context.contentResolver
        val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        })!!
        cr.openOutputStream(uri)!!.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        bmp.recycle()
        true
    }.getOrDefault(false)
}
