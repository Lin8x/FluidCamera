package io.github.lin8x.fluidcamera

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.documentfile.provider.DocumentFile
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

enum class DocType { DOCUMENT, ID_CARD, PASSPORT, BOOK, WHITEBOARD }
enum class DocFilter { ORIGINAL, AUTO, VIVID, GREY, BW, LIGHTEN, NO_SHADOWS }

/** One straightened page: a photo, its four corners, a filter and a turn. ID cards also have a back. */
class DocPage(
    val file: File,
    var quad: Quad,
    var filter: DocFilter,
    var rot: Int = 0,
    val type: DocType,
    var back: File? = null,
    var backQuad: Quad? = null,
    /** The corners the detector found, for snapping and the Auto button. */
    var found: Quad? = null,
) { var version by mutableStateOf(0) }

/**
 * A document scan in progress (kept in memory until it's saved or closed). Photos live in the cache; nothing
 * leaves the phone. Straightening is a true perspective correction (Matrix.setPolyToPoly) at full resolution.
 */
object DocScan {
    val pages = mutableStateListOf<DocPage>()
    var type by mutableStateOf(DocType.DOCUMENT)
    var auto by mutableStateOf(true)
    var name by mutableStateOf(defaultName())
    /** ID card: the front is done, waiting for the back. */
    var awaitingBack by mutableStateOf<DocPage?>(null)
    /** The shot being adjusted before it becomes a page (or an existing page, when [editing] is set). */
    var pending by mutableStateOf<DocPage?>(null)
    var editing by mutableStateOf<Int?>(null)
    /** Adjusting the back of an ID card. */
    var pendingIsBack by mutableStateOf(false)

    fun defaultName() = "Scan " + SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.getDefault()).format(Date())
    fun dir(context: Context) = File(context.cacheDir, "docscan").apply { mkdirs() }
    fun newFile(context: Context) = File(dir(context), "shot-${System.nanoTime()}.jpg")

    fun clear(context: Context) {
        pages.clear(); awaitingBack = null; pending = null; editing = null; pendingIsBack = false; name = defaultName()
        dir(context).listFiles()?.forEach { it.delete() }
    }

    fun defaultFilter(t: DocType) = when (t) { DocType.DOCUMENT, DocType.BOOK -> DocFilter.AUTO; DocType.WHITEBOARD -> DocFilter.NO_SHADOWS; else -> DocFilter.ORIGINAL }

    val WHOLE: Quad get() = listOf(PointF(0f, 0f), PointF(1f, 0f), PointF(1f, 1f), PointF(0f, 1f))

    /** A new shot from the camera or the gallery, ready to adjust. */
    fun startShot(file: File, found: Quad?) {
        val q = found?.map { PointF(it.x, it.y) } ?: inset()
        pendingIsBack = awaitingBack != null
        pending = DocPage(file, q, defaultFilter(type), type = type, found = found)
        editing = null
    }

    private fun inset(): Quad = listOf(PointF(.08f, .08f), PointF(.92f, .08f), PointF(.92f, .92f), PointF(.08f, .92f))

    /** "Next" on the adjust screen: the shot becomes a page (two for a book; the back joins its front for an ID). */
    fun commitPending(): Boolean {
        val p = pending ?: return false
        pending = null
        editing?.let { i -> if (i in pages.indices) pages[i].apply { quad = p.quad; rot = p.rot; version++ }; editing = null; return true }
        val front = awaitingBack
        if (front != null) { front.back = p.file; front.backQuad = p.quad; front.version++; awaitingBack = null; return true }
        when (p.type) {
            DocType.ID_CARD -> { pages += p; awaitingBack = p; return false } // back to the camera for the back
            DocType.BOOK -> {
                val (tl, tr, br, bl) = p.quad
                val mt = PointF((tl.x + tr.x) / 2, (tl.y + tr.y) / 2); val mb = PointF((bl.x + br.x) / 2, (bl.y + br.y) / 2)
                pages += DocPage(p.file, listOf(tl, mt, mb, bl), p.filter, p.rot, p.type)
                pages += DocPage(p.file, listOf(PointF(mt.x, mt.y), tr, br, PointF(mb.x, mb.y)), p.filter, p.rot, p.type)
            }
            else -> pages += p
        }
        return true
    }

    // ---- rendering ----

    /** Decodes [f] upright, with its long side at most [maxLong]. */
    fun decode(f: File, maxLong: Int): Bitmap? {
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, b)
        var s = 1; while (max(b.outWidth, b.outHeight) / (s * 2) >= maxLong) s *= 2
        val raw = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
        val deg = runCatching { ExifInterface(f).rotationDegrees }.getOrDefault(0)
        if (deg == 0) return raw
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(deg.toFloat()) }, true).also { if (it !== raw) raw.recycle() }
    }

    /** Straightens [quad] of [src] into a flat rectangle (fixed shape for ID cards and passports). */
    fun warp(src: Bitmap, quad: Quad, type: DocType, maxLong: Int): Bitmap {
        val w = src.width.toFloat(); val h = src.height.toFloat()
        val p = untangle(quad).map { PointF(it.x * w, it.y * h) }
        val top = hypot(p[1].x - p[0].x, p[1].y - p[0].y); val bottom = hypot(p[2].x - p[3].x, p[2].y - p[3].y)
        val left = hypot(p[3].x - p[0].x, p[3].y - p[0].y); val right = hypot(p[2].x - p[1].x, p[2].y - p[1].y)
        var ow = max(top, bottom); var oh = max(left, right)
        when (type) {
            DocType.ID_CARD -> oh = ow * 54f / 85.6f
            DocType.PASSPORT -> oh = ow * 88f / 125f
            else -> {}
        }
        val k = min(1f, maxLong / max(ow, oh))
        ow = max(8f, ow * k); oh = max(8f, oh * k)
        val out = Bitmap.createBitmap(ow.toInt(), oh.toInt(), Bitmap.Config.ARGB_8888)
        val m = Matrix()
        m.setPolyToPoly(floatArrayOf(p[0].x, p[0].y, p[1].x, p[1].y, p[2].x, p[2].y, p[3].x, p[3].y), 0,
            floatArrayOf(0f, 0f, ow, 0f, ow, oh, 0f, oh), 0, 4)
        Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    /**
     * Any four corners are accepted. If they cross over (a bow-tie), they're put back in order around their middle,
     * starting top-left, so the page still comes out flat instead of being refused.
     */
    fun untangle(q: Quad): Quad {
        fun cross(a: PointF, b: PointF, c: PointF, d: PointF): Boolean {
            fun s(p: PointF, q: PointF, r: PointF) = (q.x - p.x) * (r.y - p.y) - (q.y - p.y) * (r.x - p.x)
            return s(a, b, c) * s(a, b, d) < 0 && s(c, d, a) * s(c, d, b) < 0
        }
        if (!cross(q[0], q[1], q[2], q[3]) && !cross(q[1], q[2], q[3], q[0])) return q
        val cx = q.sumOf { it.x.toDouble() } / 4; val cy = q.sumOf { it.y.toDouble() } / 4
        val sorted = q.sortedBy { Math.atan2(it.y - cy, it.x - cx) }
        val start = sorted.indices.minBy { sorted[it].x + sorted[it].y }
        return List(4) { sorted[(start + it) % 4] }
    }

    /** The finished page as a bitmap: straightened, turned and filtered. */
    fun render(page: DocPage, maxLong: Int, filter: DocFilter = page.filter): Bitmap? {
        val src = decode(page.file, maxLong * 2) ?: return null
        var out = warp(src, page.quad, page.type, maxLong)
        src.recycle()
        val back = page.back
        if (page.type == DocType.ID_CARD && back != null) {
            val bs = decode(back, maxLong * 2)
            val bo = bs?.let { warp(it, page.backQuad ?: WHOLE, page.type, maxLong) }
            bs?.recycle()
            out = idSheet(out, bo, maxLong)
        }
        if (page.rot != 0) out = Bitmap.createBitmap(out, 0, 0, out.width, out.height, Matrix().apply { postRotate(page.rot.toFloat()) }, true)
        return DocFilters.apply(out, filter)
    }

    /** ID card: front above back on one white portrait page. */
    private fun idSheet(front: Bitmap, back: Bitmap?, maxLong: Int): Bitmap {
        val ph = maxLong; val pw = (maxLong / 1.414f).toInt()
        val page = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
        val c = Canvas(page); c.drawColor(Color.WHITE)
        val cw = pw * 0.8f; val ch = cw * 54f / 85.6f
        val x = (pw - cw) / 2
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        c.drawBitmap(front, null, RectF(x, ph * 0.12f, x + cw, ph * 0.12f + ch), paint)
        back?.let { c.drawBitmap(it, null, RectF(x, ph * 0.12f + ch + ph * 0.08f, x + cw, ph * 0.12f + 2 * ch + ph * 0.08f), paint); it.recycle() }
        front.recycle()
        return page
    }

    // ---- saving ----

    enum class Format { PDF, IMAGES, BOTH }
    enum class PageSize { FIT, A4, LETTER }

    /** Where scans go by default: PDFs in Documents (Android keeps PDFs there or in Download), images as their own gallery album. */
    const val PDF_DIR = "Documents/FluidCamera"
    const val IMAGE_DIR = "Pictures/FluidCamera/Documents"

    /**
     * Saves every page. Returns what was written (the PDF first, if there is one), as (uri, mime) pairs.
     * [folder] is a picked SAF folder, or null for the default folders above.
     */
    fun save(context: Context, format: Format, size: PageSize, folder: Uri?, progress: (Int) -> Unit): List<Pair<Uri, String>> {
        val base = name.trim().ifEmpty { defaultName() }.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val written = mutableListOf<Pair<Uri, String>>()
        val pdf = if (format != Format.IMAGES) PdfDocument() else null
        pages.forEachIndexed { i, page ->
            progress(i)
            val bmp = render(page, 3000) ?: return@forEachIndexed
            if (format != Format.PDF) {
                write(context, folder, "$base - ${i + 1}.jpg", "image/jpeg") { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }?.let { written += it to "image/jpeg" }
            }
            pdf?.let { doc ->
                // Fit: the page is the scan at 300 dpi. A4 and Letter: the scan fitted inside with a small margin.
                val (pw, ph) = when (size) {
                    PageSize.A4 -> 595 to 842
                    PageSize.LETTER -> 612 to 792
                    PageSize.FIT -> max(1, bmp.width * 72 / 300) to max(1, bmp.height * 72 / 300)
                }
                val p = doc.startPage(PdfDocument.PageInfo.Builder(pw, ph, i + 1).create())
                val margin = if (size == PageSize.FIT) 0f else 24f
                val k = min((pw - 2 * margin) / bmp.width, (ph - 2 * margin) / bmp.height)
                val dw = bmp.width * k; val dh = bmp.height * k
                p.canvas.drawBitmap(bmp, null, RectF((pw - dw) / 2, (ph - dh) / 2, (pw + dw) / 2, (ph + dh) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
                doc.finishPage(p)
            }
            bmp.recycle()
        }
        pdf?.let { doc ->
            write(context, folder, "$base.pdf", "application/pdf") { doc.writeTo(it) }?.let { written.add(0, it to "application/pdf") }
            doc.close()
        }
        return written
    }

    private fun write(context: Context, folder: Uri?, name: String, mime: String, body: (java.io.OutputStream) -> Unit): Uri? = runCatching {
        val cr = context.contentResolver
        if (folder != null) {
            val dir = DocumentFile.fromTreeUri(context, folder) ?: return null
            val f = dir.createFile(mime, name.substringBeforeLast('.')) ?: return null
            cr.openOutputStream(f.uri)!!.use(body)
            return f.uri
        }
        val image = mime.startsWith("image/")
        val collection = if (image) MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                         else MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = cr.insert(collection, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, if (image) IMAGE_DIR else PDF_DIR); put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: return null
        try { cr.openOutputStream(uri)!!.use(body) } catch (e: Exception) { cr.delete(uri, null, null); throw e }
        cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        uri
    }.getOrNull()
}

/** The page filters. All plain code on the phone. */
object DocFilters {
    fun apply(src: Bitmap, f: DocFilter): Bitmap {
        if (f == DocFilter.ORIGINAL) return src
        val b = if (src.isMutable) src else src.copy(Bitmap.Config.ARGB_8888, true).also { src.recycle() }
        val w = b.width; val h = b.height
        // Local brightness (very blurred), for black & white and shadow removal.
        val bg = if (f == DocFilter.BW || f == DocFilter.NO_SHADOWS) {
            val s = Bitmap.createScaledBitmap(b, max(1, w / 24), max(1, h / 24), true)
            Bitmap.createScaledBitmap(s, w, h, true).also { if (it !== s) s.recycle() }
        } else null
        val lv = if (f == DocFilter.AUTO || f == DocFilter.VIVID) levels(b) else null
        val row = IntArray(w); val brow = IntArray(w)
        for (y in 0 until h) {
            b.getPixels(row, 0, w, 0, y, w, 1)
            bg?.getPixels(brow, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val p = row[x]
                var r = (p shr 16) and 255; var g = (p shr 8) and 255; var bl = p and 255
                when (f) {
                    DocFilter.AUTO -> { r = lv!![r]; g = lv[g]; bl = lv[bl] }
                    DocFilter.VIVID -> {
                        r = lv!![r]; g = lv[g]; bl = lv[bl]
                        val l = (r * 77 + g * 150 + bl * 29) shr 8
                        r = (l + (r - l) * 1.4f).toInt().coerceIn(0, 255); g = (l + (g - l) * 1.4f).toInt().coerceIn(0, 255); bl = (l + (bl - l) * 1.4f).toInt().coerceIn(0, 255)
                    }
                    DocFilter.GREY -> { val l = (r * 77 + g * 150 + bl * 29) shr 8; r = l; g = l; bl = l }
                    DocFilter.BW -> {
                        val l = (r * 77 + g * 150 + bl * 29) shr 8
                        val q = brow[x]; val m = (((q shr 16) and 255) * 77 + ((q shr 8) and 255) * 150 + (q and 255) * 29) shr 8
                        val v = if (l < m * 0.86f) 0 else 255; r = v; g = v; bl = v
                    }
                    DocFilter.LIGHTEN -> { r = LIGHT[r]; g = LIGHT[g]; bl = LIGHT[bl] }
                    DocFilter.NO_SHADOWS -> {
                        val q = brow[x]
                        r = min(255, r * 245 / max(1, (q shr 16) and 255)); g = min(255, g * 245 / max(1, (q shr 8) and 255)); bl = min(255, bl * 245 / max(1, q and 255))
                    }
                    DocFilter.ORIGINAL -> {}
                }
                row[x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
            }
            b.setPixels(row, 0, w, 0, y, w, 1)
        }
        bg?.recycle()
        return b
    }

    private val LIGHT = IntArray(256) { (Math.pow(it / 255.0, 0.72) * 255).toInt() }

    /** A curve that stretches the page's own darkest and lightest tones to black and white. */
    private fun levels(b: Bitmap): IntArray {
        val s = Bitmap.createScaledBitmap(b, 200, max(1, 200 * b.height / b.width), true)
        val px = IntArray(s.width * s.height).also { s.getPixels(it, 0, s.width, 0, 0, s.width, s.height) }
        if (s !== b) s.recycle()
        val hist = IntArray(256); for (p in px) hist[(((p shr 16) and 255) * 77 + ((p shr 8) and 255) * 150 + (p and 255) * 29) shr 8]++
        fun pct(q: Float): Int { val t = (px.size * q).toLong(); var a = 0L; for (i in 0..255) { a += hist[i]; if (a >= t) return i }; return 255 }
        val lo = pct(0.02f).coerceAtMost(80); val hi = pct(0.98f).coerceAtLeast(150)
        return IntArray(256) { ((it - lo) * 255f / max(1, hi - lo)).toInt().coerceIn(0, 255) }
    }
}
