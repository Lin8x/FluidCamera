package io.github.lin8x.fluidcamera

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.camera.core.ImageAnalysis
import java.io.File
import java.util.concurrent.Executors

/**
 * Timelapse: keeps one camera frame every [intervalMs] and encodes them as a 30 fps H.264 video with
 * MediaCodec, so 1 frame every 0.5 s plays back 15× faster. No audio. Everything runs off the main thread.
 */
class Timelapse {
    private val encoderThread = Executors.newSingleThreadExecutor { Thread(it, "fluidcamera-timelapse") }
    @Volatile private var running = false
    @Volatile private var intervalMs = 500L
    @Volatile private var lastFrame = 0L
    private var codec: MediaCodec? = null
    private var input: Surface? = null
    private var muxer: MediaMuxer? = null
    private var track = -1
    private var written = 0
    private var w = 0; private var h = 0
    private var out: File? = null

    val frames get() = written

    /** The analysis stream feeds this; it picks out the frames to keep. */
    val analyzer = ImageAnalysis.Analyzer { img ->
        try {
            val now = SystemClock.elapsedRealtime()
            if (!running || now - lastFrame < intervalMs) return@Analyzer
            lastFrame = now
            val rot = img.imageInfo.rotationDegrees
            val raw = img.toBitmap()
            val bmp = if (rot == 0) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(rot.toFloat()) }, true)
                .also { if (it !== raw) raw.recycle() }
            encoderThread.execute { encode(bmp) }
        } catch (e: Exception) {
            Log.w(CameraRig.TAG, "Timelapse frame failed", e)
        } finally { img.close() }
    }

    fun start(file: File, everyMs: Long) {
        encoderThread.execute {
            out = file; written = 0; track = -1; codec = null; muxer = null
            intervalMs = everyMs; lastFrame = 0L
            running = true
        }
    }

    /** Stops and finishes the file. [done] gets the file, or null if nothing was recorded. Runs on the encoder thread. */
    fun stop(done: (File?) -> Unit) {
        running = false
        encoderThread.execute {
            val f = out
            val ok = runCatching { finish() }.onFailure { Log.w(CameraRig.TAG, "Timelapse finish failed", it) }.isSuccess && written > 0
            release()
            done(if (ok) f else { f?.delete(); null })
        }
    }

    private fun setup(width: Int, height: Int) {
        w = width and 1.inv(); h = height and 1.inv()
        val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, (w.toLong() * h * 6).coerceAtMost(20_000_000L).toInt())
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0) // frames come out in order, so timestamps can be counted
        }
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        c.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        input = c.createInputSurface()
        c.start()
        codec = c
        muxer = MediaMuxer(out!!.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }

    private fun encode(bmp: Bitmap) {
        try {
            if (out == null) return
            if (codec == null) setup(bmp.width, bmp.height)
            val s = input ?: return
            val canvas = s.lockHardwareCanvas()
            try { canvas.drawBitmap(bmp, null, Rect(0, 0, w, h), null) } finally { s.unlockCanvasAndPost(canvas) }
            drain(end = false)
        } catch (e: Exception) {
            Log.w(CameraRig.TAG, "Timelapse encode failed", e)
        } finally { bmp.recycle() }
    }

    private fun drain(end: Boolean) {
        val c = codec ?: return
        val m = muxer ?: return
        val info = MediaCodec.BufferInfo()
        val deadline = SystemClock.elapsedRealtime() + if (end) 3000 else 0
        while (true) {
            val i = c.dequeueOutputBuffer(info, if (end) 10_000L else 0L)
            when {
                i == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!end || SystemClock.elapsedRealtime() > deadline) return
                i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { track = m.addTrack(c.outputFormat); m.start() }
                i >= 0 -> {
                    val buf = c.getOutputBuffer(i)
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0 && track >= 0 && buf != null) {
                        info.presentationTimeUs = written * 1_000_000L / FPS
                        m.writeSampleData(track, buf, info)
                        written++
                    }
                    c.releaseOutputBuffer(i, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    private fun finish() {
        val c = codec ?: return
        c.signalEndOfInputStream()
        drain(end = true)
        if (track >= 0) muxer?.stop()
    }

    private fun release() {
        runCatching { codec?.stop() }; runCatching { codec?.release() }
        runCatching { input?.release() }; runCatching { muxer?.release() }
        codec = null; input = null; muxer = null; track = -1; out = null
    }

    companion object { const val FPS = 30 }
}
