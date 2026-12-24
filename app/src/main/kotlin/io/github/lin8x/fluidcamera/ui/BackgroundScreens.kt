package io.github.lin8x.fluidcamera.ui

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lin8x.fluidcamera.BgCamera
import io.github.lin8x.fluidcamera.BgDefaults
import io.github.lin8x.fluidcamera.BgKind
import io.github.lin8x.fluidcamera.BgState
import io.github.lin8x.fluidcamera.Feedback
import io.github.lin8x.fluidcamera.Light
import io.github.lin8x.fluidcamera.Media
import io.github.lin8x.fluidcamera.Overlay
import io.github.lin8x.fluidcamera.Prefs
import io.github.lin8x.fluidcamera.R
import io.github.lin8x.fluidcamera.SaveTo
import io.github.lin8x.fluidcamera.Surfaces
import io.github.lin8x.fluidcamera.VideoQuality
import io.github.lin8x.fluidcamera.Zoom
import io.github.lin8x.fluidcamera.shareableUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun BackgroundSettingsScreen(initial: BgKind, onBack: () -> Unit, onCaptures: () -> Unit, onStart: (BgKind) -> Unit) {
    val ctx = LocalContext.current
    val p = remember { Prefs.get(ctx) }
    var kind by remember { mutableStateOf(initial) }
    var d by remember(kind) { mutableStateOf(p.bg(kind)) }
    // Edits here are full saves of these defaults; the latest saved values are re-read whenever they change.
    val running by BgState.status.collectAsState()
    fun save(n: BgDefaults) { p.setBg(n); d = n; Surfaces.refresh(ctx) }
    // Changed from the widget, a tile or the camera screen while this is open: show it.
    androidx.compose.runtime.LaunchedEffect(kind) { p.changes.collect { k -> if (k.startsWith("bg.${kind.name}.")) d = p.bg(kind) } }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            p.bgFolderUri = uri.toString(); save(d.copy(saveTo = SaveTo.FOLDER))
        }
    }
    var zoomDialog by remember { mutableStateOf(false) }
    Page(stringResource(R.string.bg_title), onBack, actions = {
        IconButton(onClick = onCaptures) { Icon(Icons.Filled.PhotoLibrary, stringResource(R.string.bg_captures)) }
    }) {
        PrimaryTabRow(selectedTabIndex = kind.ordinal) {
            Tab(kind == BgKind.VIDEO, onClick = { kind = BgKind.VIDEO }, text = { Text(stringResource(R.string.video)) }, icon = { Icon(Icons.Filled.Videocam, null) })
            Tab(kind == BgKind.PHOTO, onClick = { kind = BgKind.PHOTO }, text = { Text(stringResource(R.string.photo)) }, icon = { Icon(Icons.Filled.PhotoCamera, null) })
        }
        if (running == null) Button(onClick = { onStart(kind) }, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Icon(Icons.Filled.RadioButtonChecked, null); Spacer(Modifier.width(8.dp))
            Text(stringResource(if (kind == BgKind.VIDEO) R.string.start_bg_video else R.string.start_bg_photo))
        } else Note(Icons.Filled.Info, stringResource(R.string.bg_running_edit))

        val video = kind == BgKind.VIDEO
        Section(stringResource(R.string.bg_sec_camera))
        Row2(null, stringResource(R.string.bg_camera), Surfaces.cameraLabel(ctx, d), onClick = { zoomDialog = true })
        if (d.usesCamera && p.dualSupported) SwitchRow(null, stringResource(R.string.bg_dual), stringResource(R.string.bg_dual_sub), d.dual) { save(d.copy(dual = it)) }
        if (video && d.usesCamera) ChoiceRow(null, stringResource(R.string.bg_quality), VideoQuality.entries.map { it to Surfaces.qualityLabel(ctx, it) }, d.quality) { save(d.copy(quality = it)) }
        if (!video) ChoiceRow(null, stringResource(R.string.bg_photo_quality), listOf(true to stringResource(R.string.photo_q_best), false to stringResource(R.string.photo_q_fast)), d.highResPhotos) { save(d.copy(highResPhotos = it)) }
        if (video && d.usesCamera) SwitchRow(null, stringResource(R.string.bg_mic), null, d.mic) { save(d.copy(mic = it)) }
        if (d.usesCamera) ChoiceRow(null, stringResource(R.string.bg_light), (if (video) listOf(Light.OFF, Light.TORCH) else Light.entries).map { it to Surfaces.lightLabel(ctx, it) }, d.light) { save(d.copy(light = it)) }

        if (!video) {
            Section(stringResource(R.string.bg_sec_timing))
            ChoiceRow(null, stringResource(R.string.bg_interval), listOf(0, 5, 10, 30, 60, 300).map { it to Surfaces.intervalLabel(ctx, it) }, d.intervalSeconds) { save(d.copy(intervalSeconds = it)) }
        }

        Section(stringResource(R.string.bg_sec_saving))
        val sd = Media.sdVolume(ctx) != null
        ChoiceRow(null, stringResource(R.string.set_save_to), buildList {
            add(SaveTo.PRIVATE to stringResource(R.string.save_private))
            add(SaveTo.GALLERY to stringResource(R.string.save_gallery))
            if (sd || d.saveTo == SaveTo.SD_CARD) add(SaveTo.SD_CARD to stringResource(R.string.save_sd))
            add(SaveTo.FOLDER to stringResource(R.string.save_folder))
        }, d.saveTo) { if (it == SaveTo.FOLDER) pickFolder.launch(null) else save(d.copy(saveTo = it)) }
        if (video && d.usesCamera) {
            ChoiceRow(null, stringResource(R.string.bg_loop), listOf(0, 30, 120, 480).map { it to if (it == 0) stringResource(R.string.off) else minutes(it) }, d.loopMinutes,
                sub = stringResource(R.string.bg_loop_sub)) { save(d.copy(loopMinutes = it)) }
            ChoiceRow(null, stringResource(R.string.bg_split), listOf(0, 5, 15, 60).map { it to if (it == 0) stringResource(R.string.off) else stringResource(R.string.every_x, minutes(it)) }, d.splitMinutes) { save(d.copy(splitMinutes = it)) }
        }

        Section(stringResource(R.string.bg_sec_running))
        if (d.usesCamera) SwitchRow(null, stringResource(R.string.bg_mini_preview),
            if (d.overlay != Overlay.OFF && !Settings.canDrawOverlays(ctx)) stringResource(R.string.bg_overlay_needs) else stringResource(R.string.bg_mini_preview_sub),
            d.overlay != Overlay.OFF) { on ->
            val it = if (on) Overlay.TINY else Overlay.OFF
            save(d.copy(overlay = it))
            if (it != Overlay.OFF && !Settings.canDrawOverlays(ctx)) runCatching {
                ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
            }
        }
        ChoiceRow(null, stringResource(R.string.bg_feedback), listOf(Feedback.SILENT to stringResource(R.string.fb_silent),
            Feedback.VIBRATE to stringResource(R.string.fb_vibrate), Feedback.SOUND to stringResource(R.string.fb_sound)), d.feedback) { save(d.copy(feedback = it)) }

        Section(stringResource(R.string.bg_sec_stopping))
        ChoiceRow(null, stringResource(R.string.bg_stop_after), listOf(0, 15, 60, 180, 480).map { it to if (it == 0) stringResource(R.string.no_limit) else minutes(it) }, d.stopAfterMinutes) { save(d.copy(stopAfterMinutes = it)) }
        ChoiceRow(null, stringResource(R.string.bg_stop_battery), listOf(0, 5, 10, 15, 25).map { it to if (it == 0) stringResource(R.string.never) else stringResource(R.string.at_percent, it) }, d.stopBatteryPercent) { save(d.copy(stopBatteryPercent = it)) }
        ChoiceRow(null, stringResource(R.string.bg_stop_storage), listOf(0, 250, 1000, 5000).map { it to if (it == 0) stringResource(R.string.never) else stringResource(R.string.when_mb_left, it) }, d.stopFreeMb) { save(d.copy(stopFreeMb = it)) }

        Note(Icons.Filled.Info, stringResource(R.string.bg_note))
    }
    if (zoomDialog) CameraZoomDialog(d, onDismiss = { zoomDialog = false }) { save(it) }
}

@Composable
private fun minutes(m: Int): String = if (m % 60 == 0) stringResource(R.string.hours_n, m / 60) else stringResource(R.string.minutes_n, m)

/** Camera (rear, front or audio only) and any zoom from the lens minimum to 200×. */
@Composable
private fun CameraZoomDialog(d: BgDefaults, onDismiss: () -> Unit, onSave: (BgDefaults) -> Unit) {
    val ctx = LocalContext.current
    val p = Prefs.get(ctx)
    var cam by remember { mutableStateOf(d.camera) }
    val min = if (cam == BgCamera.FRONT) 1f else p.rearMinZoom
    val max = if (d.kind == BgKind.VIDEO) 10f else Zoom.MAX
    var z by remember { mutableFloatStateOf(d.zoom.coerceIn(min, max)) }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.bg_camera)) },
        text = {
            Column {
                val options = buildList {
                    add(BgCamera.REAR to stringResource(R.string.rear))
                    if (p.hasFront) add(BgCamera.FRONT to stringResource(R.string.front))
                    if (d.kind == BgKind.VIDEO) add(BgCamera.AUDIO_ONLY to stringResource(R.string.audio_only_long))
                }
                options.forEach { (v, l) ->
                    Row(Modifier.fillMaxWidth().clickable { cam = v; z = z.coerceIn(if (v == BgCamera.FRONT) 1f else p.rearMinZoom, max) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(cam == v, null); Spacer(Modifier.width(10.dp)); Text(l)
                    }
                }
                if (cam != BgCamera.AUDIO_ONLY) {
                    Spacer(Modifier.height(10.dp))
                    Text(stringResource(R.string.zoom_value, Zoom.label(z)), style = MaterialTheme.typography.titleMedium)
                    Slider(Zoom.toDial(z, min, max), { z = Zoom.snap(Zoom.fromDial(it, min, max), Zoom.stops(min, cam == BgCamera.FRONT)) })
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        (Zoom.stops(min, cam == BgCamera.FRONT) + listOf(10f, 30f, 100f, 200f)).filter { it <= max }.distinct().forEach { s ->
                            TextButton(onClick = { z = s }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)) { Text(Zoom.label(s), fontSize = 13.sp) }
                        }
                    }
                    Text(stringResource(if (d.kind == BgKind.VIDEO) R.string.zoom_note_video else R.string.zoom_note_photo, Zoom.label(min), Zoom.label(max)),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(d.copy(camera = cam, zoom = if (cam == BgCamera.AUDIO_ONLY) d.zoom else z)); onDismiss() }) { Text(stringResource(R.string.done)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

/** Background captures kept in FluidCamera's private storage, with Move to gallery and Move all. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackgroundCapturesScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var files by remember { mutableStateOf<List<File>>(emptyList()) }
    var reload by remember { mutableIntStateOf(0) }
    val running by BgState.status.collectAsState()
    LaunchedEffect(reload, running?.files, running?.photos, running == null) {
        files = withContext(Dispatchers.IO) {
            val all = Media.privateDir(ctx).listFiles()?.toList() ?: emptyList()
            // Empty leftovers from a capture that never started (or an app that was killed) are removed.
            if (running == null) all.filter { it.length() == 0L && System.currentTimeMillis() - it.lastModified() > 60_000 }.forEach { it.delete() }
            all.filter { it.exists() && it.length() > 0 }.sortedByDescending { it.lastModified() }
        }
    }
    var sel by remember { mutableStateOf<File?>(null) }
    var confirmDelete by remember { mutableStateOf<File?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Page(stringResource(R.string.bg_captures), onBack) {
        Note(Icons.Filled.LockOpen, stringResource(R.string.bg_captures_note))
        if (files.isEmpty()) Empty(Icons.Filled.RadioButtonChecked, stringResource(R.string.bg_captures_empty))
        else {
            FilledTonalButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    withContext(Dispatchers.IO) { files.forEach { f -> if (!isInUse(f)) Media.moveToGallery(ctx, f) } }
                    busy = false; reload++
                }
            }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Icon(Icons.Filled.DriveFileMove, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.move_all))
            }
            // A simple 3-column grid (a few hundred items at most; thumbnails load lazily per cell).
            files.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { f -> Cell(f, Modifier.weight(1f)) { sel = f } }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    sel?.let { f ->
        ModalBottomSheet(onDismissRequest = { sel = null }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Text(kindLabel(f) + " · " + DateUtils.getRelativeTimeSpanString(f.lastModified()), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp))
                Text(Formatter.formatShortFileSize(ctx, f.length()) + " · " + stringResource(R.string.private_to_app), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                val inUse = isInUse(f)
                Row2(Icons.Filled.PhotoLibrary, stringResource(R.string.move_to_gallery), stringResource(if (inUse) R.string.still_recording else R.string.move_to_gallery_sub), onClick = if (inUse) null else ({
                    scope.launch { withContext(Dispatchers.IO) { Media.moveToGallery(ctx, f) }; sel = null; reload++ }
                }))
                Row2(Icons.Filled.Share, stringResource(R.string.share), onClick = {
                    val u = shareableUri(ctx, Uri.fromFile(f))
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(Media.mime(f.name)).putExtra(Intent.EXTRA_STREAM, u)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
                })
                Row2(Icons.Filled.Videocam, stringResource(R.string.open), onClick = {
                    val u = shareableUri(ctx, Uri.fromFile(f))
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, Media.mime(f.name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                })
                Row2(Icons.Filled.Delete, stringResource(R.string.delete), onClick = if (inUse) null else ({ confirmDelete = f; sel = null }))
            }
        }
    }
    confirmDelete?.let { f ->
        AlertDialog(onDismissRequest = { confirmDelete = null },
            title = { Text(stringResource(R.string.delete_forever_title)) },
            text = { Text(stringResource(R.string.delete_forever_text)) },
            confirmButton = { TextButton(onClick = { f.delete(); confirmDelete = null; reload++ }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.cancel)) } })
    }
}

/** The newest file is still being written while a background video runs. */
private fun isInUse(f: File): Boolean = BgState.status.value?.let { it.kind == BgKind.VIDEO && System.currentTimeMillis() - f.lastModified() < 10_000 } ?: false

@Composable
private fun kindLabel(f: File) = stringResource(when (f.extension) { "mp4" -> R.string.video; "m4a" -> R.string.audio; else -> R.string.photo })

@Composable
private fun Cell(f: File, modifier: Modifier, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val mode = remember { Prefs.get(ctx).thumbBg }
    val bmp by produceState<Bitmap?>(null, f) { if (mode.draws()) value = withContext(Dispatchers.IO) { Media.thumbnail(ctx, Uri.fromFile(f), 240) } }
    Box(modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onClick),
        contentAlignment = Alignment.Center) {
        bmp?.let { Image(it.asImageBitmap(), kindLabel(f), Modifier.fillMaxSize().thumbBlur(mode), contentScale = ContentScale.Crop) }
            ?: Icon(if (f.extension == "m4a") Icons.Filled.GraphicEq else Icons.Filled.PhotoCamera, kindLabel(f))
        if (f.extension == "mp4") Icon(Icons.Filled.Videocam, null, tint = Color.White, modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).size(16.dp))
    }
}
