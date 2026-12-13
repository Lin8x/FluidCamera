package io.github.lin8x.fluidcamera

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer

/** A code the scanner read. */
data class Scanned(val text: String, val format: BarcodeFormat)

/**
 * Reads QR codes and common barcodes from the camera's analysis stream with ZXing, on a low-priority thread.
 * Only the brightness (Y) plane is used, at most about 8 frames a second, so the preview stays smooth.
 * It never stops: while a code is shown it keeps looking, and a different code replaces it once it's been seen
 * a few times in a row (so two codes in view don't flicker back and forth).
 */
class QrScanner(private val busy: () -> Boolean = { false }) {
    var result by mutableStateOf<Scanned?>(null); private set
    /** The code on the card, and the one that may replace it with how many reads in a row it has. */
    @Volatile private var shown: String? = null
    private var candidate: String? = null
    private var streak = 0
    /** Just acted on: ignored until it has left the view for a moment (so it doesn't pop straight back). */
    @Volatile private var hush: String? = null
    private var misses = 0
    private var last = 0L
    private var buf = ByteArray(0)
    private val main = Handler(Looper.getMainLooper())
    private val reader = MultiFormatReader().apply {
        setHints(mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE, BarcodeFormat.DATA_MATRIX, BarcodeFormat.AZTEC,
                BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.UPC_E, BarcodeFormat.CODE_128, BarcodeFormat.CODE_39),
        ))
    }

    val analyzer = ImageAnalysis.Analyzer { img ->
        try {
            val now = SystemClock.elapsedRealtime()
            // Never in the way of a photo: no reading while one is being taken.
            if (now - last < 120 || busy()) return@Analyzer
            last = now
            val plane = img.planes[0]
            val w = img.width; val h = img.height
            val stride = plane.rowStride
            val src = plane.buffer.apply { rewind() }
            if (buf.size != w * h) buf = ByteArray(w * h)
            if (stride == w) src.get(buf, 0, w * h)
            else for (row in 0 until h) { src.position(row * stride); src.get(buf, row * w, w) }
            val bmp = BinaryBitmap(HybridBinarizer(PlanarYUVLuminanceSource(buf, w, h, 0, 0, w, h, false)))
            val r = try { reader.decodeWithState(bmp) } catch (_: NotFoundException) { null } catch (_: Exception) { null } finally { reader.reset() }
            val text = r?.text?.takeIf { it.isNotEmpty() }
            if (text == null) { if (++misses >= 6) hush = null; return@Analyzer }
            misses = 0
            if (text == hush) return@Analyzer
            if (text == shown) { candidate = null; streak = 0; return@Analyzer }
            if (text == candidate) streak++ else { candidate = text; streak = 1 }
            // The first code shows at once; a different one needs 3 reads in a row to take over the card.
            if (shown == null || streak >= 3) {
                shown = text; candidate = null; streak = 0
                val s = Scanned(text, r.barcodeFormat)
                main.post { result = s }
            }
        } finally { img.close() }
    }

    /** Clears the card (after an action, or on coming back to the app); the same code can show again. */
    fun dismiss() { hush = shown ?: hush; result = null; shown = null; candidate = null; streak = 0 }

    /** Back in the app: start fresh, no card and nothing held back. */
    fun reset() { hush = null; result = null; shown = null; candidate = null; streak = 0 }
}
