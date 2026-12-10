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
 */
class QrScanner {
    var result by mutableStateOf<Scanned?>(null); private set
    @Volatile private var paused = false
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
            if (paused || now - last < 120) return@Analyzer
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
            if (r != null && !r.text.isNullOrEmpty()) {
                paused = true
                val s = Scanned(r.text, r.barcodeFormat)
                main.post { result = s }
            }
        } finally { img.close() }
    }

    /** Clears the shown code and starts looking again. */
    fun dismiss() { result = null; paused = false }
}
