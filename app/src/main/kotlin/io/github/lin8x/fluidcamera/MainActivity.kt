package io.github.lin8x.fluidcamera

import android.Manifest
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.StrictMode
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import io.github.lin8x.fluidcamera.ui.AboutScreen
import io.github.lin8x.fluidcamera.ui.BackgroundCapturesScreen
import io.github.lin8x.fluidcamera.ui.BackgroundSettingsScreen
import io.github.lin8x.fluidcamera.ui.CameraScreen
import io.github.lin8x.fluidcamera.ui.CameraTheme
import io.github.lin8x.fluidcamera.ui.LockGate
import io.github.lin8x.fluidcamera.ui.LockSetupScreen
import androidx.compose.runtime.Composable
import kotlinx.coroutines.withContext
import io.github.lin8x.fluidcamera.ui.FluidTheme
import io.github.lin8x.fluidcamera.ui.ReviewScreen
import io.github.lin8x.fluidcamera.ui.SettingsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class FluidCameraApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectAll().penaltyLog().build())
            StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().detectLeakedClosableObjects().detectActivityLeaks().penaltyLog().build())
        }
        // Warm the settings file off the main thread, so the first screen doesn't wait for disk.
        // Also re-sends the widget its buttons, in case Android never asked for an update after an app update.
        Thread { Prefs.get(this).sp.all; Updates.schedule(this); Surfaces.refresh(this) }.apply { priority = Thread.MIN_PRIORITY }.start()
    }
}

sealed interface Screen {
    data object Camera : Screen
    data object Review : Screen
    data object Settings : Screen
    data object About : Screen
    data class BgSettings(val kind: BgKind) : Screen
    data object BgCaptures : Screen
    /** The Background lock, asked for before switching to Background mode. */
    data object BgUnlock : Screen
    data class LockSetup(val area: LockArea, val kind: LockKind) : Screen
    /** Unlock only (from Settings), then back. */
    data class Unlock(val area: LockArea) : Screen
    data object DocAdjust : Screen
    data object DocPages : Screen
}

class MainActivity : ComponentActivity() {
    private lateinit var camera: CameraController
    private val stack = mutableStateListOf<Screen>(Screen.Camera)
    private var pendingBg: BgKind? = null
    /** Set when an intent asked for a particular mode, so onStart doesn't switch to Photo. */
    private var keepModeOnce = false

    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        camera.hasCameraPermission = it
        if (it) { camera.probe(); camera.rebind() }
    }
    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) camera.mic = false
        pendingBg?.let { k -> pendingBg = null; if (ok || Prefs.get(this).bg(k).let { it.usesCamera && !it.mic }) camera.startBackground(k, {}, {}) }
    }
    private val askMany = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        camera.hasCameraPermission = camera.granted(Manifest.permission.CAMERA)
        pendingBg?.let { k -> pendingBg = null; if (!Surfaces.needsPermission(this, k)) camera.startBackground(k, {}, {}) }
        if (res.isNotEmpty()) camera.rebind()
    }
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    /** Document mode: scan a photo from the gallery (copied into the scan's own folder, then the adjust screen). */
    private val pickDoc = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val f = DocScan.newFile(this@MainActivity)
            val found = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openInputStream(uri)!!.use { inp -> f.outputStream().use { inp.copyTo(it) } }
                    DocScan.decode(f, 800)?.let { b -> io.github.lin8x.fluidcamera.DocDetect.inBitmap(b).also { b.recycle() } }
                }.getOrNull()
            }
            if (!f.exists() || f.length() == 0L) return@launch
            DocScan.startShot(f, found)
            push(Screen.DocAdjust)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        camera = CameraController(this, this)
        camera.onNeedBgUnlock = { push(Screen.BgUnlock) }
        camera.onDocShot = { push(Screen.DocAdjust) }
        camera.onDocPages = { push(Screen.DocPages) }
        lifecycleScope.launch(Dispatchers.Main) { camera.probe() }
        handle(intent)
        if (!camera.hasCameraPermission && intent?.hasExtra(EXTRA_ASK_BG) != true) askCamera.launch(Manifest.permission.CAMERA)
        lifecycleScope.launch {
            var was = false
            // When a background capture ends (or fails to start), the camera screen takes the camera back at once.
            BgState.status.collect { val now = it != null; if (was && !now) camera.bgEnded(); else if (!now) camera.rebind(); was = now }
        }

        setContent {
            val screen = stack.last()
            BackHandler(stack.size > 1) { stack.removeAt(stack.lastIndex) }
            AnimatedContent(screen, transitionSpec = {
                // Into and out of the camera: an instant cut, so the live preview never animates (cheapest, snappiest).
                if (targetState == Screen.Camera || initialState == Screen.Camera) EnterTransition.None togetherWith ExitTransition.None
                else (slideInHorizontally(tween(220)) { it / 4 } + fadeIn(tween(220))) togetherWith fadeOut(tween(150))
            }, label = "nav") { s ->
                when (s) {
                    Screen.Camera -> CameraTheme {
                        CameraScreen(camera,
                            onSettings = { push(Screen.Settings) },
                            onReview = { push(Screen.Review) },
                            onBgSettings = { push(Screen.BgSettings(it)) },
                            onBgCaptures = { push(Screen.BgCaptures) },
                            onAllowCamera = { askCamera.launch(Manifest.permission.CAMERA) },
                            onNeedMic = { askMic.launch(Manifest.permission.RECORD_AUDIO) },
                            onNeedNotifications = { if (android.os.Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) },
                            onDocImport = { pickDoc.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            onDocPages = { push(Screen.DocPages) })
                    }
                    Screen.Review -> LockGate(LockArea.PHOTOS, onBack = ::pop) { CameraTheme { ReviewScreen(onBack = ::pop) } }
                    Screen.Settings -> FluidTheme { SettingsScreen(onBack = ::pop, onBackground = { push(Screen.BgSettings(camera.bgKind)) }, onAbout = { push(Screen.About) }, onSetLock = { a, k -> push(Screen.LockSetup(a, k)) }, onUnlock = { push(Screen.Unlock(it)) }) }
                    Screen.About -> FluidTheme { AboutScreen(onBack = ::pop) }
                    is Screen.BgSettings -> BgGate(whole = true) { FluidTheme {
                        BackgroundSettingsScreen(s.kind, onBack = ::pop, onCaptures = { push(Screen.BgCaptures) }, onStart = { k -> startBg(k) })
                    } }
                    Screen.BgCaptures -> BgGate(whole = false) { FluidTheme { BackgroundCapturesScreen(onBack = ::pop) } }
                    Screen.BgUnlock -> LockGate(LockArea.BACKGROUND, onBack = ::pop) {
                        LaunchedEffect(Unit) { pop(); camera.selectMode(Mode.BACKGROUND) }
                    }
                    is Screen.LockSetup -> LockSetupScreen(s.area, s.kind) { pop() }
                    is Screen.Unlock -> LockGate(s.area, onBack = ::pop) { LaunchedEffect(Unit) { pop() } }
                    Screen.DocAdjust -> io.github.lin8x.fluidcamera.ui.DocAdjustScreen(
                        onRetake = { DocScan.pending = null; DocScan.editing = null; pop(); camera.docReady() },
                        onNext = {
                            val editing = DocScan.editing != null
                            val done = DocScan.commitPending()
                            pop()
                            when {
                                editing -> {}
                                !done -> { camera.notice = R.string.doc_flip_card; camera.docReady() } // ID card: now the back
                                else -> { if (stack.last() != Screen.DocPages) push(Screen.DocPages) }
                            }
                        })
                    Screen.DocPages -> io.github.lin8x.fluidcamera.ui.DocPagesScreen(
                        onClose = { while (stack.last() != Screen.Camera) pop(); camera.docReady() },
                        onAddPage = { while (stack.last() != Screen.Camera) pop(); camera.docReady() },
                        onCrop = { i ->
                            DocScan.pages.getOrNull(i)?.let { p ->
                                DocScan.pending = io.github.lin8x.fluidcamera.DocPage(p.file, p.quad, p.filter, p.rot, p.type, found = p.found)
                                DocScan.editing = i; DocScan.pendingIsBack = false
                                push(Screen.DocAdjust)
                            }
                        },
                        onSaved = { while (stack.last() != Screen.Camera) pop(); camera.docReady() })
                }
            }
            // The update dialog: over the camera, Settings or About, never during a recording or on a locked screen.
            if (!camera.recording && (screen == Screen.Camera || screen == Screen.Settings || screen == Screen.About)) io.github.lin8x.fluidcamera.ui.UpdateDialog()
            // The camera runs only while its screen shows: Settings, Review and the rest release it.
            // The camera runs only while its screen shows, but a photo still being taken finishes first.
            LaunchedEffect(screen == Screen.Camera) { if (screen != Screen.Camera) { camera.rig.awaitCaptures(); camera.rig.unbind(); camera.bound = false; camera.torch = false } }
            val bg by BgState.status.collectAsState()
            LaunchedEffect(bg == null) { if (bg != null) { camera.rig.unbind(); camera.bound = false } }
        }
    }

    /** Background captures always use the Background lock; Background settings only with "Lock Background mode". */
    @Composable
    private fun BgGate(whole: Boolean, content: @Composable () -> Unit) {
        if (!whole || Prefs.get(this).lockBgMode) LockGate(LockArea.BACKGROUND, onBack = ::pop, content = content) else content()
    }

    private fun push(s: Screen) {
        // Leaving the camera for another screen (Background settings and the rest): a pinch still waiting to save
        // is saved first, so those screens show and build on the latest zoom.
        camera.flushBgZoom()
        if (stack.last() != s) stack.add(s)
    }
    private fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }

    private fun startBg(kind: BgKind) {
        val need = mutableListOf<String>()
        val d = Prefs.get(this).bg(kind)
        fun no(p: String) = ContextCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED
        if (d.usesCamera && no(Manifest.permission.CAMERA)) need += Manifest.permission.CAMERA
        if (kind == BgKind.VIDEO && (d.mic || !d.usesCamera) && no(Manifest.permission.RECORD_AUDIO)) need += Manifest.permission.RECORD_AUDIO
        if (android.os.Build.VERSION.SDK_INT >= 33 && no(Manifest.permission.POST_NOTIFICATIONS)) need += Manifest.permission.POST_NOTIFICATIONS
        if (need.any { it != Manifest.permission.POST_NOTIFICATIONS }) { pendingBg = kind; askMany.launch(need.toTypedArray()); return }
        if (need.isNotEmpty()) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        camera.startBackground(kind, {}, {})
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        i ?: return
        i.getStringExtra(EXTRA_ASK_BG)?.let { k -> runCatching { BgKind.valueOf(k) }.getOrNull()?.let { startBg(it) } }
        if (i.getBooleanExtra(EXTRA_OPEN_BG_SETTINGS, false)) { keepModeOnce = true; stack.clear(); stack += Screen.Camera; stack += Screen.BgSettings(camera.bgKind) }
        if (i.getBooleanExtra(EXTRA_OPEN_ABOUT, false)) { stack.clear(); stack += Screen.Camera; stack += Screen.Settings; stack += Screen.About }
        i.getStringExtra(EXTRA_OPEN_BG)?.let { k ->
            stack.clear(); stack += Screen.Camera; keepModeOnce = true
            runCatching { BgKind.valueOf(k) }.getOrNull()?.let { camera.selectCategory(if (it == BgKind.VIDEO) Category.VIDEO else Category.PHOTO); camera.selectMode(Mode.BACKGROUND) }
        }
        i.removeExtra(EXTRA_ASK_BG); i.removeExtra(EXTRA_OPEN_BG); i.removeExtra(EXTRA_OPEN_ABOUT); i.removeExtra(EXTRA_OPEN_BG_SETTINGS)
    }

    override fun onStart() {
        super.onStart()
        val p = Prefs.get(this)
        if (camera.sentToSettings) { camera.sentToSettings = false; return }
        if (keepModeOnce) keepModeOnce = false
        else if (p.openToPhoto && stack.last() == Screen.Camera) camera.resetToPhoto()
        if (p.lockBgMode && !Lock.isOpen(this, LockArea.BACKGROUND)) camera.leaveBackground()
    }

    override fun onStop() {
        super.onStop()
        camera.flushBgZoom()
        // Leaving FluidCamera (another app, home, or the screen turning off) locks everything again.
        if (camera.sentToSettings) return
        Lock.lockAll()
        camera.hideBackgroundAgain()
        val locked = stack.indexOfFirst { s -> s == Screen.Review || s == Screen.BgCaptures || s is Screen.BgSettings || s == Screen.BgUnlock || s is Screen.Unlock || s is Screen.LockSetup }
        if (locked > 0 && (Lock.kind(this, LockArea.PHOTOS) != LockKind.OFF || Lock.kind(this, LockArea.BACKGROUND) != LockKind.OFF)) {
            // Don't leave a protected screen showing in the recent apps view.
            while (stack.size > locked) stack.removeAt(stack.lastIndex)
        }
    }

    override fun onResume() {
        super.onResume(); camera.onResume()
        UpdateFlow.resume(this)
        // Like FluidMessages: check when the app opens (at most once a day), never during a recording or background capture.
        if (stack.last() == Screen.Camera && !camera.recording && !BgState.running) UpdateFlow.autoCheck(this)
    }
    override fun onPause() { camera.onPause(); super.onPause() }
    override fun onDestroy() { camera.close(); super.onDestroy() }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) camera.lastThumb = null
    }

    private val onCamera get() = stack.last() == Screen.Camera

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (onCamera && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && Prefs.get(this).volumeLong != LongPressAction.NOTHING) {
                event.startTracking() // long press starts background capture; short press acts on key up
                return true
            }
            if (event.repeatCount == 0 && camera.volumeKey(up = keyCode == KeyEvent.KEYCODE_VOLUME_UP)) return true
            if (Prefs.get(this).volumeKeys != VolumeAction.VOLUME || BgState.running) return true
        }
        if (onCamera && (keyCode == KeyEvent.KEYCODE_CAMERA || keyCode == KeyEvent.KEYCODE_HEADSETHOOK) && event.repeatCount == 0) {
            camera.shutter({ askMic.launch(Manifest.permission.RECORD_AUDIO) }, {}); return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent): Boolean {
        if (onCamera && keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && !BgState.running) {
            when (Prefs.get(this).volumeLong) {
                LongPressAction.BG_VIDEO -> startBg(BgKind.VIDEO)
                LongPressAction.BG_PHOTO -> startBg(BgKind.PHOTO)
                LongPressAction.NOTHING -> return false
            }
            window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            return true
        }
        return super.onKeyLongPress(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (onCamera && keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && Prefs.get(this).volumeLong != LongPressAction.NOTHING) {
            if (event.isTracking && !event.isCanceled) {
                if (!camera.volumeKey(up = false)) {
                    getSystemService(android.media.AudioManager::class.java).adjustVolume(android.media.AudioManager.ADJUST_LOWER, android.media.AudioManager.FLAG_SHOW_UI)
                }
            }
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    companion object {
        const val EXTRA_ASK_BG = "ask_bg"
        const val EXTRA_OPEN_BG = "open_bg"
        const val EXTRA_OPEN_ABOUT = "open_about"
        const val EXTRA_OPEN_BG_SETTINGS = "open_bg_settings"
    }
}
