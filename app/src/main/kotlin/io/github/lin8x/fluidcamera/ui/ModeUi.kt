package io.github.lin8x.fluidcamera.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.hardware.camera2.CaptureRequest
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lin8x.fluidcamera.CameraController
import io.github.lin8x.fluidcamera.Manual
import io.github.lin8x.fluidcamera.R
import kotlin.math.roundToInt

private enum class ProKnob { ISO, SHUTTER, FOCUS, WB, EV }

/** Pro mode: a row of settings (ISO, shutter, focus, white balance, exposure, RAW); tap one to pick its value. */
@Composable
fun ProPanel(c: CameraController) {
    val caps = c.proCaps
    val m = c.manual
    val view = LocalView.current
    var open by remember { mutableStateOf<ProKnob?>(null) }
    val auto = stringResource(R.string.pro_auto)
    Column(Modifier.fillMaxWidth()) {
        AnimatedVisibility(open != null) {
            val k = open ?: return@AnimatedVisibility
            val options: List<Pair<String, Manual>> = when (k) {
                ProKnob.ISO -> listOf(auto to m.copy(iso = null)) + listOf(50, 100, 200, 400, 800, 1600, 3200, 6400)
                    .filter { v -> caps.iso?.contains(v) != false }.map { "$it" to m.copy(iso = it) }
                ProKnob.SHUTTER -> listOf(auto to m.copy(shutterNs = null)) + SHUTTERS
                    .filter { (_, ns) -> caps.exposureNs?.contains(ns) != false }.map { (l, ns) -> l to m.copy(shutterNs = ns) }
                ProKnob.FOCUS -> listOf(auto to m.copy(focus = null)) + FOCUS
                    .filter { (_, d) -> d <= caps.minFocus }.map { (l, d) -> l to m.copy(focus = d) }
                ProKnob.WB -> WB.map { (res, mode) -> stringResource(res) to m.copy(awb = mode) }
                ProKnob.EV -> (caps.ev.lower..caps.ev.upper).map { i -> evLabel(i * caps.evStep) to m.copy(ev = i) }
            }
            LazyRow(Modifier.fillMaxWidth().heightIn(min = 48.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp)) {
                items(options) { (label, value) ->
                    val on = value == m
                    ProChip(label, on) { view.tick(); c.updateManual(value) }
                }
            }
        }
        // Scrolls sideways if it doesn't fit, so nothing is ever cut off on narrow phones.
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, androidx.compose.ui.Alignment.CenterHorizontally)) {
            if (caps.manualSensor) {
                ProChip(m.iso?.let { "ISO $it" } ?: "ISO", open == ProKnob.ISO) { open = if (open == ProKnob.ISO) null else ProKnob.ISO }
                ProChip(m.shutterNs?.let { ns -> SHUTTERS.firstOrNull { it.second == ns }?.first } ?: stringResource(R.string.pro_shutter_short), open == ProKnob.SHUTTER) {
                    open = if (open == ProKnob.SHUTTER) null else ProKnob.SHUTTER
                }
            }
            if (caps.minFocus > 0f) ProChip(m.focus?.let { f -> FOCUS.firstOrNull { it.second == f }?.first } ?: stringResource(R.string.pro_focus_short), open == ProKnob.FOCUS) {
                open = if (open == ProKnob.FOCUS) null else ProKnob.FOCUS
            }
            ProChip(if (m.awb == CaptureRequest.CONTROL_AWB_MODE_AUTO) stringResource(R.string.pro_wb) else stringResource(WB.first { it.second == m.awb }.first), open == ProKnob.WB) { open = if (open == ProKnob.WB) null else ProKnob.WB }
            if (caps.ev.upper > caps.ev.lower && m.iso == null && m.shutterNs == null) ProChip("EV " + evLabel(m.ev * caps.evStep), open == ProKnob.EV) {
                open = if (open == ProKnob.EV) null else ProKnob.EV
            }
            if (caps.raw) ProChip(stringResource(R.string.pro_raw), c.raw) { view.tick(); c.toggleRaw() }
        }
    }
}

@Composable
private fun ProChip(label: String, on: Boolean, onClick: () -> Unit) {
    Text(label, color = if (on) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        modifier = Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(50)).background(if (on) Brand.accentOnDark else Color.White.copy(alpha = .12f))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp).semantics { selected = on; role = Role.Button })
}

private fun evLabel(v: Float): String {
    val r = (v * 10).roundToInt() / 10f
    return when { r > 0 -> "+$r"; r < 0 -> "$r"; else -> "0" }
}

private val SHUTTERS = listOf(
    "1/4000" to 250_000L, "1/2000" to 500_000L, "1/1000" to 1_000_000L, "1/500" to 2_000_000L, "1/250" to 4_000_000L,
    "1/125" to 8_000_000L, "1/60" to 16_666_667L, "1/30" to 33_333_333L, "1/15" to 66_666_667L, "1/8" to 125_000_000L,
    "1/4" to 250_000_000L, "1/2" to 500_000_000L, "1 s" to 1_000_000_000L,
)
/** Focus distances, in diopters (1 / metres). */
private val FOCUS = listOf("∞" to 0f, "5 m" to 0.2f, "2 m" to 0.5f, "1 m" to 1f, "50 cm" to 2f, "30 cm" to 3.33f, "20 cm" to 5f, "10 cm" to 10f)
private val WB = listOf(
    R.string.wb_auto to CaptureRequest.CONTROL_AWB_MODE_AUTO,
    R.string.wb_daylight to CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT,
    R.string.wb_cloudy to CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT,
    R.string.wb_shade to CaptureRequest.CONTROL_AWB_MODE_SHADE,
    R.string.wb_tungsten to CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT,
    R.string.wb_fluorescent to CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT,
)

/** What the QR scanner found: the full text (so you can see a link before opening it), with Open, Copy and Share. */
@Composable
fun QrCard(c: CameraController) {
    val s = c.qr.result
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(18.dp)).background(Color.Black.copy(alpha = .78f)).padding(14.dp)) {
        if (s == null) { Text(stringResource(R.string.qr_hint), color = Color.White.copy(alpha = .85f)); return@Column }
        Text(s.format.name.replace('_', ' '), color = Brand.accentOnDark, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(s.text, color = Color.White, maxLines = 6, overflow = TextOverflow.Ellipsis)
        // Any action clears the card; scanning never stopped, so the next code shows as soon as it's in view.
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val uri = runCatching { Uri.parse(s.text.trim()) }.getOrNull()
            if (uri?.scheme?.lowercase() in setOf("http", "https", "mailto", "tel", "geo", "sms", "smsto"))
                TextButton(onClick = { c.qr.dismiss(); runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri)) } }) { Text(stringResource(R.string.qr_open)) }
            TextButton(onClick = {
                ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("QR", s.text)); c.qr.dismiss()
            }) { Text(stringResource(R.string.qr_copy)) }
            TextButton(onClick = {
                c.qr.dismiss()
                runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s.text), null)) }
            }) { Text(stringResource(R.string.qr_share)) }
            TextButton(onClick = { c.qr.dismiss(); c.qrExpanded = false }) { Text(stringResource(R.string.qr_dismiss)) }
        }
    }
}

/** Timelapse: how often a frame is kept, and how much faster it plays back (at 30 fps). */
@Composable
fun TimelapsePanel(c: CameraController) {
    val view = LocalView.current
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (ms in listOf(500L, 1000L, 2000L, 5000L)) {
                ProChip(if (ms < 1000) "0.5 s" else "${ms / 1000} s", c.timelapseMs == ms) { if (!c.recording) { view.tick(); c.setTimelapseInterval(ms) } }
            }
        }
        Text(stringResource(R.string.timelapse_speed, c.timelapseMs * io.github.lin8x.fluidcamera.Timelapse.FPS / 1000), color = Color.White.copy(alpha = .7f), fontSize = 12.sp)
    }
}

/** Slow motion: which speed this phone records at. */
@Composable
fun SlowMoLabel(c: CameraController) {
    val fps = c.rig.slowMoFps
    if (c.rig.slowMoOn && fps > 0) Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.Center) {
        ProChip(stringResource(R.string.slowmo_fps, fps, fps / 30), true) {}
    }
}

/** Photo > Normal: a found code as a small pill (it never covers the shutter or zoom). Tap it for the full card. */
@Composable
fun QrPill(c: CameraController) {
    val s = c.qr.result ?: return
    val ctx = LocalContext.current
    val uri = runCatching { Uri.parse(s.text.trim()) }.getOrNull()
    val link = uri?.scheme?.lowercase() in setOf("http", "https", "mailto", "tel", "geo", "sms", "smsto")
    Row(Modifier.padding(10.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = .75f))
        .clickable { c.qrExpanded = true }.padding(start = 12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        androidx.compose.material3.Icon(Icons.Filled.QrCode2, null, tint = Brand.accentOnDark, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(uri?.host ?: s.text, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
        if (link) TextButton(onClick = { c.qr.dismiss(); c.qrExpanded = false; runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri)) } }) { Text(stringResource(R.string.qr_open)) }
        androidx.compose.material3.IconButton(onClick = { c.qr.dismiss(); c.qrExpanded = false }) {
            androidx.compose.material3.Icon(Icons.Filled.Close, stringResource(R.string.qr_dismiss), tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }
}
