package io.github.lin8x.fluidcamera

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.random.Random

/**
 * In-app updates, the FluidMessages way:
 * - checks GitHub when you open FluidCamera, at most once a day (plus a little random jitter), only from GitHub installs
 * - if there's a newer version, asks once in a dialog: what's new, Update or Later
 * - Update downloads it with a progress bar, verifies it (see [Updates.download]), then opens Android's own
 *   "Update this app?" screen; nothing installs without you confirming there
 * - never interrupts a recording or a background capture; About shows the same state and a Check now button
 * F-Droid, Obtainium and store installs don't check; those apps deliver updates.
 */
object UpdateFlow {
    sealed interface Phase {
        data object Idle : Phase
        data object Checking : Phase
        data object UpToDate : Phase
        data class Downloading(val done: Long, val total: Long) : Phase
        data object Verifying : Phase
        /** Downloaded and verified; waiting for Android's installer (or for permission to use it). */
        data object Ready : Phase
        data class Failed(val msg: Int) : Phase
    }

    var phase by mutableStateOf<Phase>(Phase.Idle); private set
    /** The newer release, once found. */
    var release by mutableStateOf<Release?>(null); private set
    /** The dialog is showing. */
    var showDialog by mutableStateOf(false); private set
    private var file: File? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val busy get() = phase is Phase.Checking || phase is Phase.Downloading || phase is Phase.Verifying

    /** On opening the app: check if it's time, and show the dialog once per new version. */
    fun autoCheck(context: Context) {
        val p = Prefs.get(context)
        if (busy || BuildConfig.FDROID || Updates.managed(context) || !p.autoUpdateCheck) return
        val now = System.currentTimeMillis()
        if (now < p.nextUpdateCheck) return
        // Next one in about a day, give or take an hour or two, so not everyone asks GitHub at the same moment.
        p.nextUpdateCheck = now + DAY + Random.nextLong(0, 2 * HOUR)
        run(context, manual = false)
    }

    /** "Check for updates" in About. */
    fun checkNow(context: Context) { if (!busy) run(context, manual = true) }

    private fun run(context: Context, manual: Boolean) {
        val app = context.applicationContext
        phase = Phase.Checking
        scope.launch {
            val r = withTimeoutOrNull(25_000) { runCatching { Updates.check(app) } }
            when {
                r == null || r.isFailure -> phase = if (manual) Phase.Failed(R.string.update_check_failed) else Phase.Idle
                r.getOrNull() == null -> { release = null; phase = Phase.UpToDate }
                else -> {
                    val found = r.getOrNull()!!
                    release = found; phase = Phase.Idle
                    val p = Prefs.get(app)
                    // Asked once per version; About keeps offering it after "Later".
                    if (manual || p.lastUpdatePrompt != found.version) { p.lastUpdatePrompt = found.version; showDialog = true }
                }
            }
        }
    }

    fun later() { showDialog = false; if (phase is Phase.Failed) phase = Phase.Idle }

    fun open() { if (release != null) showDialog = true }

    /** "Update": download, verify, then install. */
    fun update(activity: Activity) {
        val r = release ?: return
        val src = Updates.source(activity)
        if (src != Source.GITHUB) { showDialog = false; Updates.handOff(activity, src); return }
        if (BgState.running) { phase = Phase.Failed(R.string.update_stop_bg_first); return }
        if (busy) return
        showDialog = true
        phase = Phase.Downloading(0, r.size.coerceAtLeast(1))
        val app = activity.applicationContext
        scope.launch {
            runCatching {
                Updates.download(app, r) { done, total -> scope.launch { phase = if (done >= total) Phase.Verifying else Phase.Downloading(done, total) } }
            }.onSuccess { f ->
                file = f; phase = Phase.Ready
                install(activity)
            }.onFailure { e ->
                phase = Phase.Failed((e as? Updates.UpdateException)?.why ?: R.string.update_download_failed)
            }
        }
    }

    /** Hands the verified APK to Android. If FluidCamera may not install apps yet, opens that setting first. */
    fun install(activity: Activity) {
        val f = file ?: return
        if (!Updates.canInstall(activity)) {
            phase = Phase.Ready
            runCatching {
                activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")))
            }
            return
        }
        runCatching { Updates.install(activity, f) }
            .onSuccess { showDialog = false }
            .onFailure { phase = Phase.Failed(R.string.update_install_failed) }
    }

    /** Back from the "install unknown apps" setting: carry on if it's allowed now. */
    fun resume(activity: Activity) {
        if (phase == Phase.Ready && file != null && Updates.canInstall(activity)) install(activity)
    }

    private const val HOUR = 60 * 60 * 1000L
    private const val DAY = 24 * HOUR
}
