package io.github.lin8x.fluidcamera

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaActionSound
import android.media.SoundPool
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

enum class ShutterSound { CLASSIC, SOFT, MECHANICAL, DIGITAL }
enum class SoundOutput { MEDIA, NOTIFICATION }

/**
 * The camera's sounds: shutter (four choices) and video start/stop, made in code (tiny WAVs in the cache, nothing
 * bundled or downloaded), played through the media or the notification volume as chosen in Settings. Where the
 * phone or country requires a shutter sound, Android's own enforced sound always plays and can't be turned off.
 */
class Sounds(private val context: Context) {
    private var pool: SoundPool? = null
    private var usage = -1
    private val ids = HashMap<String, Int>()
    private val system = MediaActionSound()

    enum class Kind { SHUTTER, START, STOP }

    /** Plays [kind]. [forced]: the phone requires a shutter sound, so Android's enforced one plays regardless. */
    fun play(kind: Kind, forced: Boolean) {
        val p = Prefs.get(context)
        if (forced) {
            runCatching { system.play(when (kind) { Kind.SHUTTER -> MediaActionSound.SHUTTER_CLICK; Kind.START -> MediaActionSound.START_VIDEO_RECORDING; Kind.STOP -> MediaActionSound.STOP_VIDEO_RECORDING }) }
            return
        }
        if (kind == Kind.SHUTTER && !p.shutterSound) return
        if (kind != Kind.SHUTTER && !p.videoSounds) return
        val name = when (kind) { Kind.SHUTTER -> "shutter_${p.shutterKind.name.lowercase()}"; Kind.START -> "rec_start"; Kind.STOP -> "rec_stop" }
        playFile(name, p.soundOutput)
    }

    /** Settings' preview of a shutter sound choice. */
    fun preview(s: ShutterSound) { playFile("shutter_${s.name.lowercase()}", Prefs.get(context).soundOutput) }

    private fun playFile(name: String, out: SoundOutput) {
        runCatching {
            val u = if (out == SoundOutput.MEDIA) AudioAttributes.USAGE_MEDIA else AudioAttributes.USAGE_NOTIFICATION_EVENT
            if (pool == null || usage != u) {
                pool?.release(); ids.clear()
                pool = SoundPool.Builder().setMaxStreams(3).setAudioAttributes(AudioAttributes.Builder().setUsage(u)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
                usage = u
            }
            val sp = pool!!
            val id = ids[name]
            if (id != null) sp.play(id, 1f, 1f, 1, 0, 1f)
            else {
                val f = file(name)
                sp.setOnLoadCompleteListener { s, sid, st -> if (st == 0) s.play(sid, 1f, 1f, 1, 0, 1f) }
                ids[name] = sp.load(f.path, 1)
            }
        }
    }

    fun release() { pool?.release(); pool = null; runCatching { system.release() } }

    /** Makes the sound file the first time it's needed. */
    private fun file(name: String): File {
        val f = File(context.cacheDir, "sounds/$name.wav")
        if (f.exists()) return f
        f.parentFile?.mkdirs()
        val rate = 44_100
        val samples: FloatArray = when (name) {
            "shutter_classic" -> click(rate, 0.9, 3200.0, 0.012) + silence(rate, 0.035) + click(rate, 0.6, 2400.0, 0.016)
            "shutter_soft" -> click(rate, 0.35, 900.0, 0.03)
            "shutter_mechanical" -> click(rate, 1.0, 1800.0, 0.02) + silence(rate, 0.06) + click(rate, 0.8, 1300.0, 0.03) + silence(rate, 0.02) + click(rate, 0.3, 900.0, 0.02)
            "shutter_digital" -> tone(rate, 1800.0, 0.07, 0.5)
            "rec_start" -> tone(rate, 880.0, 0.09, 0.45) + tone(rate, 1320.0, 0.11, 0.45)
            else -> tone(rate, 1320.0, 0.09, 0.45) + tone(rate, 880.0, 0.11, 0.45)
        }
        writeWav(f, samples, rate)
        return f
    }

    private fun silence(rate: Int, s: Double) = FloatArray((rate * s).toInt())

    /** A short percussive click: a decaying burst of noise with a ringing tone at [hz]. */
    private fun click(rate: Int, amp: Double, hz: Double, len: Double): FloatArray {
        val n = (rate * len * 4).toInt(); val rnd = java.util.Random(hz.toLong())
        return FloatArray(n) { i ->
            val t = i.toDouble() / rate; val env = exp(-t / len)
            ((rnd.nextGaussian() * 0.6 + sin(2 * PI * hz * t)) * env * amp * 0.5).toFloat()
        }
    }

    private fun tone(rate: Int, hz: Double, len: Double, amp: Double): FloatArray {
        val n = (rate * len).toInt()
        return FloatArray(n) { i ->
            val t = i.toDouble() / rate
            val env = minOf(1.0, t / 0.005) * minOf(1.0, (len - t) / 0.015).coerceAtLeast(0.0)
            (sin(2 * PI * hz * t) * env * amp).toFloat()
        }
    }

    private fun writeWav(f: File, s: FloatArray, rate: Int) {
        val data = ByteArray(s.size * 2)
        s.forEachIndexed { i, v -> val x = (v.coerceIn(-1f, 1f) * 32767).toInt(); data[i * 2] = x.toByte(); data[i * 2 + 1] = (x shr 8).toByte() }
        fun le32(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())
        fun le16(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())
        RandomAccessFile(f, "rw").use { r ->
            r.setLength(0)
            r.write("RIFF".toByteArray()); r.write(le32(36 + data.size)); r.write("WAVE".toByteArray())
            r.write("fmt ".toByteArray()); r.write(le32(16)); r.write(le16(1)); r.write(le16(1)); r.write(le32(rate)); r.write(le32(rate * 2)); r.write(le16(2)); r.write(le16(16))
            r.write("data".toByteArray()); r.write(le32(data.size)); r.write(data)
        }
    }
}
