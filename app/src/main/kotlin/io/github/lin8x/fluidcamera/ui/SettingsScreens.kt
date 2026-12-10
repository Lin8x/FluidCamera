package io.github.lin8x.fluidcamera.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Swipe
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Update
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lin8x.fluidcamera.BuildConfig
import io.github.lin8x.fluidcamera.Lock
import io.github.lin8x.fluidcamera.LockArea
import io.github.lin8x.fluidcamera.LockKind
import io.github.lin8x.fluidcamera.LongPressAction
import io.github.lin8x.fluidcamera.ThumbMode
import io.github.lin8x.fluidcamera.Media
import io.github.lin8x.fluidcamera.Prefs
import io.github.lin8x.fluidcamera.R
import io.github.lin8x.fluidcamera.Release
import io.github.lin8x.fluidcamera.SaveTo
import io.github.lin8x.fluidcamera.SigningKey
import io.github.lin8x.fluidcamera.Source
import io.github.lin8x.fluidcamera.UpdateInterval
import io.github.lin8x.fluidcamera.Updates
import io.github.lin8x.fluidcamera.VolumeAction
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun SettingsScreen(onBack: () -> Unit, onBackground: () -> Unit, onAbout: () -> Unit, onSetLock: (LockArea, LockKind) -> Unit, onUnlock: (LockArea) -> Unit) {
    val ctx = LocalContext.current
    val p = remember { Prefs.get(ctx) }
    var tick by remember { mutableIntStateOf(0) } // re-read prefs after a change
    @Suppress("UNUSED_EXPRESSION") tick
    fun changed() { tick++ }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            p.folderUri = uri.toString(); p.saveTo = SaveTo.FOLDER; changed()
        }
    }
    Page(stringResource(R.string.settings), onBack) {
        key(tick) {
            Section(stringResource(R.string.sec_general))
            ChoiceRow(Icons.Filled.PhotoCamera, stringResource(R.string.set_open_to), listOf(
                true to stringResource(R.string.open_to_photo), false to stringResource(R.string.open_to_last)), p.openToPhoto) { p.openToPhoto = it; changed() }

            Section(stringResource(R.string.sec_lock))
            LockRows(LockArea.PHOTOS, stringResource(R.string.set_lock_photos), stringResource(R.string.set_lock_photos_sub), onSetLock, onUnlock, ::changed)
            LockRows(LockArea.BACKGROUND, stringResource(R.string.set_lock_bg), stringResource(R.string.set_lock_bg_sub), onSetLock, onUnlock, ::changed)
            val bgLock = Lock.kind(ctx, LockArea.BACKGROUND) != LockKind.OFF
            SwitchRow(Icons.Filled.Lock, stringResource(R.string.set_lock_bg_mode),
                stringResource(if (bgLock) R.string.set_lock_bg_mode_sub else R.string.set_lock_bg_mode_needs), p.lockBgMode && bgLock) {
                if (!bgLock) return@SwitchRow
                if (Lock.isOpen(ctx, LockArea.BACKGROUND)) { p.lockBgMode = it; changed() } else onUnlock(LockArea.BACKGROUND)
            }
            // Renaming and hiding Background mode sit behind the Background lock, when there is one.
            val bgOpen = Lock.isOpen(ctx, LockArea.BACKGROUND)
            var naming by remember { mutableStateOf(false) }
            // A plain row; the dialog opens only when the row is tapped.
            Row2(Icons.Filled.Edit, stringResource(R.string.set_bg_name), p.bgName.ifBlank { stringResource(R.string.bg_name_default) }, chevron = true,
                onClick = { if (bgOpen) naming = true else onUnlock(LockArea.BACKGROUND) })
            if (naming) NameDialog(p.bgName, onDismiss = { naming = false }) {
                // Empty (or the default name) goes back to "Background".
                p.bgName = it.trim().let { n -> if (n == ctx.getString(R.string.bg_name_default)) "" else n }; naming = false; changed()
            }
            SwitchRow(Icons.Filled.VisibilityOff, stringResource(R.string.set_bg_hide), stringResource(R.string.set_bg_hide_sub2), p.hideBg) {
                if (bgOpen) { p.hideBg = it; changed() } else onUnlock(LockArea.BACKGROUND)
            }
            if (p.hideBg) {
                val ways = listOf(
                    io.github.lin8x.fluidcamera.BgOpen.TAPS to stringResource(R.string.bg_open_taps, p.bgTaps),
                    io.github.lin8x.fluidcamera.BgOpen.HOLD to stringResource(R.string.bg_open_hold),
                    io.github.lin8x.fluidcamera.BgOpen.PATTERN to stringResource(R.string.bg_open_pattern),
                    io.github.lin8x.fluidcamera.BgOpen.WIDGET_ONLY to stringResource(R.string.bg_open_widget))
                // Behind the Background lock too: choosing the secret needs it unlocked.
                ChoiceRow(Icons.Filled.Lock, stringResource(R.string.set_bg_open), ways, p.bgOpen) {
                    if (bgOpen) { p.bgOpen = it; changed() } else onUnlock(LockArea.BACKGROUND)
                }
                if (p.bgOpen == io.github.lin8x.fluidcamera.BgOpen.TAPS) ChoiceRow(null, stringResource(R.string.set_bg_taps), (3..7).map { it to "$it" }, p.bgTaps) {
                    if (bgOpen) { p.bgTaps = it; changed() } else onUnlock(LockArea.BACKGROUND)
                }
            }
            val thumbs = listOf(ThumbMode.SHOW to stringResource(R.string.thumb_show), ThumbMode.BLUR to stringResource(R.string.thumb_blur), ThumbMode.HIDE to stringResource(R.string.thumb_hide))
            ChoiceRow(Icons.Filled.PhotoLibrary, stringResource(R.string.set_thumb_main), thumbs, p.thumbMain, sub = stringResource(R.string.set_thumb_main_sub)) { p.thumbMain = it; changed() }
            ChoiceRow(Icons.Filled.PhotoLibrary, stringResource(R.string.set_thumb_bg), thumbs, p.thumbBg, sub = stringResource(R.string.set_thumb_bg_sub)) { p.thumbBg = it; changed() }

            Section(stringResource(R.string.sec_privacy))
            Row2(Icons.Filled.LocationOff, stringResource(R.string.set_location), stringResource(R.string.set_location_sub))
            SwitchRow(Icons.Filled.Smartphone, stringResource(R.string.set_strip), stringResource(R.string.set_strip_sub), p.stripDevice) { p.stripDevice = it; changed() }
            Row2(Icons.Filled.WifiOff, stringResource(R.string.set_network), stringResource(R.string.set_network_sub))

            Section(stringResource(R.string.sec_editing))
            val eds = remember { editors(ctx, Uri.parse("content://media/external/images/media/1"), "image/jpeg") }
            ChoiceRow(Icons.Filled.Edit, stringResource(R.string.set_editor), listOf("" to stringResource(R.string.ask_every_time)) + eds, p.editor,
                sub = stringResource(R.string.set_editor_sub)) { p.editor = it; changed() }

            Section(stringResource(R.string.sec_saving))
            val sd = Media.sdVolume(ctx) != null
            val places = buildList {
                add(SaveTo.GALLERY to stringResource(R.string.save_gallery))
                if (sd) add(SaveTo.SD_CARD to stringResource(R.string.save_sd))
                add(SaveTo.FOLDER to stringResource(R.string.save_folder))
            }
            ChoiceRow(Icons.Filled.Folder, stringResource(R.string.set_save_to), places, p.saveTo) {
                if (it == SaveTo.FOLDER) pickFolder.launch(null) else { p.saveTo = it; changed() }
            }
            SwitchRow(Icons.Filled.VolumeUp, stringResource(R.string.set_shutter_sound), stringResource(R.string.set_shutter_sound_sub), p.shutterSound) { p.shutterSound = it; changed() }

            Section(stringResource(R.string.sec_buttons))
            ChoiceRow(Icons.Filled.VolumeUp, stringResource(R.string.set_volume_keys), listOf(
                VolumeAction.SHUTTER to stringResource(R.string.vol_shutter), VolumeAction.ZOOM to stringResource(R.string.vol_zoom),
                VolumeAction.VOLUME to stringResource(R.string.vol_volume)), p.volumeKeys) { p.volumeKeys = it; changed() }
            ChoiceRow(Icons.Filled.TouchApp, stringResource(R.string.set_volume_long), listOf(
                LongPressAction.BG_VIDEO to stringResource(R.string.long_bg_video), LongPressAction.BG_PHOTO to stringResource(R.string.long_bg_photo),
                LongPressAction.NOTHING to stringResource(R.string.long_nothing)), p.volumeLong, sub = stringResource(R.string.set_volume_long_sub)) { p.volumeLong = it; changed() }
            SwitchRow(Icons.Filled.Swipe, stringResource(R.string.set_swipe), null, p.swipeModes) { p.swipeModes = it; changed() }

            Section(stringResource(R.string.sec_background))
            if (!p.hideBg) Row2(Icons.Filled.RadioButtonChecked, stringResource(R.string.set_bg), stringResource(R.string.set_bg_sub), chevron = true, onClick = onBackground)

            Section(stringResource(R.string.sec_accessibility))
            SwitchRow(Icons.Filled.GridOn, stringResource(R.string.set_grid), null, p.grid) { p.grid = it; changed() }
            SwitchRow(Icons.Filled.Vibration, stringResource(R.string.set_haptics), null, p.haptics) { p.haptics = it; changed() }

            Section(stringResource(R.string.sec_language))
            Row2(Icons.Filled.Translate, stringResource(R.string.set_language), stringResource(R.string.set_language_sub))

            Section(stringResource(R.string.sec_about))
            Row2(Icons.Filled.Info, stringResource(R.string.about_updates), stringResource(R.string.version_x, BuildConfig.VERSION_NAME), chevron = true, onClick = onAbout)
        }
    }
}

@Composable
private fun key(k: Any, content: @Composable () -> Unit) = androidx.compose.runtime.key(k) { content() }

private sealed interface UpState {
    data object Idle : UpState
    data object Checking : UpState
    data object UpToDate : UpState
    data class Found(val r: Release) : UpState
    data class Downloading(val r: Release, val p: Float) : UpState
    data class Failed(val msg: Int) : UpState
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val p = remember { Prefs.get(ctx) }
    val scope = rememberCoroutineScope()
    var st by remember { mutableStateOf<UpState>(UpState.Idle) }
    var tick by remember { mutableIntStateOf(0) }
    val source = remember { Updates.source(ctx) }
    val cert = remember { SigningKey.installed(ctx) }
    val official = SigningKey.isOfficial(cert)
    fun check() {
        st = UpState.Checking
        scope.launch {
            st = runCatching { Updates.check(ctx) }.fold({ if (it == null) UpState.UpToDate else UpState.Found(it) }, { UpState.Failed(R.string.update_check_failed) })
            tick++
        }
    }
    fun update(r: Release) {
        if (source != Source.GITHUB) { Updates.handOff(ctx, source); return }
        if (io.github.lin8x.fluidcamera.BgState.running) { st = UpState.Failed(R.string.update_stop_bg_first); return }
        if (!Updates.canInstall(ctx)) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")))
            return
        }
        st = UpState.Downloading(r, 0f)
        scope.launch {
            val cached = File(ctx.cacheDir, "updates/${r.apkName}")
            runCatching {
                if (cached.exists()) runCatching { Updates.download(ctx, r) { } }.getOrThrow() else Updates.download(ctx, r) { f -> st = UpState.Downloading(r, f) }
            }.onSuccess { Updates.install(ctx, it); st = UpState.Found(r) }
             .onFailure { e -> st = UpState.Failed((e as? Updates.UpdateException)?.why ?: R.string.update_download_failed) }
        }
    }
    Page(stringResource(R.string.about_updates), onBack) {
        androidx.compose.runtime.key(tick) {
            Card {
                Text(stringResource(R.string.app_name) + " " + BuildConfig.VERSION_NAME, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(4.dp))
                val last = p.lastCheck
                Text(when (val s = st) {
                    UpState.Checking -> stringResource(R.string.checking)
                    UpState.UpToDate -> stringResource(R.string.up_to_date)
                    is UpState.Found -> stringResource(R.string.update_available, s.r.version)
                    is UpState.Downloading -> stringResource(R.string.downloading, s.r.version)
                    is UpState.Failed -> stringResource(s.msg)
                    UpState.Idle -> if (last == 0L) stringResource(R.string.never_checked) else stringResource(R.string.last_checked, DateUtils.getRelativeTimeSpanString(last).toString())
                }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(when (source) {
                    Source.GITHUB -> R.string.src_github; Source.FDROID -> R.string.src_fdroid; Source.OBTAINIUM -> R.string.src_obtainium; Source.OTHER_STORE -> R.string.src_other
                }), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                (st as? UpState.Found)?.let { f ->
                    Spacer(Modifier.height(10.dp))
                    Text(stringResource(R.string.whats_new), fontWeight = FontWeight.SemiBold)
                    Text(f.r.notes.lines().filter { it.isNotBlank() }.take(14).joinToString("\n").ifBlank { "—" }, fontSize = 14.sp)
                }
                (st as? UpState.Downloading)?.let { LinearProgressIndicator(progress = { it.p }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val s = st
                    if (s is UpState.Found) Button(onClick = { update(s.r) }) {
                        Icon(Icons.Filled.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.update_now))
                    } else OutlinedButton(onClick = { check() }, enabled = s !is UpState.Checking && s !is UpState.Downloading) { Text(stringResource(R.string.check_updates)) }
                }
            }
            Note(if (official) Icons.Filled.Verified else Icons.Filled.Warning,
                stringResource(if (official) R.string.sig_official else if (source == Source.FDROID) R.string.sig_fdroid else R.string.sig_not_official) +
                    "\n" + stringResource(R.string.sig_cert) + "\n" + SigningKey.colons(cert).chunked(48).joinToString("\n"))

            if (!BuildConfig.FDROID) {
                Section(stringResource(R.string.sec_auto_updates))
                ChoiceRow(Icons.Filled.Update, stringResource(R.string.set_check), listOf(UpdateInterval.DAILY to stringResource(R.string.daily),
                    UpdateInterval.WEEKLY to stringResource(R.string.weekly), UpdateInterval.MANUAL to stringResource(R.string.manual)), p.updateInterval) {
                    p.updateInterval = it; Updates.schedule(ctx); tick++
                }
                ChoiceRow(Icons.Filled.Notifications, stringResource(R.string.set_when_found), listOf(false to stringResource(R.string.notify_me),
                    true to stringResource(R.string.download_then_ask)), p.autoDownload) { p.autoDownload = it; tick++ }
                ChoiceRow(Icons.Filled.Science, stringResource(R.string.set_channel), listOf(false to stringResource(R.string.stable),
                    true to stringResource(R.string.beta)), p.beta) { p.beta = it; tick++ }
            }

            Section(stringResource(R.string.sec_project))
            Row2(Icons.Filled.Code, stringResource(R.string.source_code), "github.com/${BuildConfig.REPO}", onClick = {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${BuildConfig.REPO}"))) }
            })
            Row2(Icons.Filled.Gavel, stringResource(R.string.license), "Apache-2.0")
            Row2(Icons.Filled.Shield, stringResource(R.string.privacy), stringResource(R.string.privacy_sub))
            Row2(Icons.Filled.ContentCopy, stringResource(R.string.copy_diagnostics), stringResource(R.string.copy_diagnostics_sub), onClick = {
                ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("FluidCamera diagnostics", diagnostics(ctx, cert)))
            })
        }
    }
}

/** Version, Android version and camera support. No names, accounts, files, locations or identifiers. */
fun diagnostics(ctx: Context, cert: String): String {
    val p = Prefs.get(ctx)
    return buildString {
        appendLine("FluidCamera ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})${if (BuildConfig.FDROID) " F-Droid" else ""}")
        appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ABIs ${Build.SUPPORTED_ABIS.joinToString()}")
        appendLine("Installed from: ${Updates.source(ctx)}; signing key official: ${SigningKey.isOfficial(cert)}")
        appendLine("Camera: rear min zoom ${p.rearMinZoom}, front ${p.hasFront}, dual ${p.dualSupported}")
        appendLine("Low RAM device: ${(ctx.getSystemService(android.app.ActivityManager::class.java)).isLowRamDevice}")
    }
}

/** "Lock taken photos" / "Lock Background captures": Off, PIN or Password, plus fingerprint or face on top. */
@Composable
private fun LockRows(area: LockArea, title: String, sub: String, onSetLock: (LockArea, LockKind) -> Unit, onUnlock: (LockArea) -> Unit, changed: () -> Unit) {
    val ctx = LocalContext.current
    val kind = Lock.kind(ctx, area)
    ChoiceRow(Icons.Filled.Lock, title, listOf(
        LockKind.OFF to stringResource(R.string.lock_off), LockKind.PIN to stringResource(R.string.lock_pin), LockKind.PASSWORD to stringResource(R.string.lock_password)),
        kind, sub = sub) { k ->
        when {
            k == LockKind.OFF -> {
                // Turning a lock off needs it unlocked first (it is, while you're in Settings after unlocking, or never set).
                if (Lock.isOpen(ctx, area)) { Lock.turnOff(ctx, area); if (area == LockArea.BACKGROUND) Prefs.get(ctx).lockBgMode = false; changed() }
                else onUnlock(area)
            }
            !Lock.isOpen(ctx, area) -> onUnlock(area)
            else -> onSetLock(area, k)
        }
    }
    if (kind != LockKind.OFF) {
        val bioOk = remember { Lock.biometricAvailable(ctx) }
        SwitchRow(Icons.Filled.Fingerprint, stringResource(R.string.set_lock_bio),
            stringResource(if (bioOk) R.string.set_lock_bio_sub else R.string.set_lock_bio_none), Lock.biometric(ctx, area) && bioOk) {
            if (bioOk && Lock.isOpen(ctx, area)) { Lock.setBiometric(ctx, area, it); changed() }
            else if (bioOk) onUnlock(area)
        }
    }
}

@Composable
private fun NameDialog(start: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var v by remember { mutableStateOf(start) }
    androidx.compose.material3.AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.set_bg_name)) },
        text = {
            androidx.compose.material3.OutlinedTextField(v, { if (it.length <= 16) v = it }, singleLine = true,
                label = { Text(stringResource(R.string.set_bg_name_label)) },
                placeholder = { Text(stringResource(R.string.bg_name_default)) },
                supportingText = { Text(stringResource(R.string.set_bg_name_help, v.length)) },
                modifier = Modifier.fillMaxWidth())
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { onSave(v) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } })
}
