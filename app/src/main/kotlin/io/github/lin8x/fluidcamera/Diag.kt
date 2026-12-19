package io.github.lin8x.fluidcamera

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A small diagnostics log in FluidCamera's private storage: why background capture started and stopped, recording
 * errors, widget and tile taps, and exceptions. No photos, places or personal data. Settings > About > Copy
 * diagnostics includes it, so a problem on a real phone can be seen exactly. Keeps the newest ~400 lines.
 */
object Diag {
    private val stamp = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    private fun file(context: Context) = File(context.applicationContext.filesDir, "diagnostics.log")

    @Synchronized
    fun log(context: Context, msg: String, e: Throwable? = null) {
        val line = "${stamp.format(Date())} $msg" + (e?.let { " | ${it.javaClass.simpleName}: ${it.message}" } ?: "")
        Log.i(CameraRig.TAG, line)
        runCatching {
            val f = file(context)
            f.appendText(line + "\n")
            if (f.length() > 48_000) f.writeText(f.readLines().takeLast(400).joinToString("\n", postfix = "\n"))
        }
    }

    fun read(context: Context): String = runCatching { file(context).readText() }.getOrDefault("")
}
