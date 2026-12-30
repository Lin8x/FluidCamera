package io.github.lin8x.fluidcamera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaActionSound
import android.os.SystemClock
import android.view.OrientationEventListener
import android.view.Surface
import androidx.camera.core.ImageCapture
import androidx.camera.extensions.ExtensionMode
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Category { PHOTO, VIDEO }

/** Sub-modes in the small row above the Photo / Video switch. Night and Portrait appear only where the phone has them. */
enum class Mode(val category: Category?) { NIGHT(Category.PHOTO), PORTRAIT(Category.PHOTO), PRO(Category.PHOTO), QR(Category.PHOTO), DOCUMENT(Category.PHOTO), NORMAL(null), SLOWMO(Category.VIDEO), TIMELAPSE(Category.VIDEO), BACKGROUND(null) }

/**
 * The camera screen's state and actions. Compose reads the state; CameraRig does the camera work.
 * Lives as long as MainActivity.
 */
private const val MAX_BURST = 99

class CameraController(private val context: Context, private val owner: LifecycleOwner) {
    private val prefs = Prefs.get(context)
    val rig = CameraRig(context)
    /** What the camera is bound to: the screen's lifecycle, held open while a photo is still being taken. */
    private val camOwner = HoldingLifecycle(owner) { rig.inFlight > 0 }
    var previewView: PreviewView? = null
    /** Dual photo: the small live window for the second camera. */
    var pipView: PreviewView? = null

    var hasCameraPermission by mutableStateOf(granted(Manifest.permission.CAMERA))
    var category by mutableStateOf(if (prefs.lastCategory == "video") Category.VIDEO else Category.PHOTO)
    var mode by mutableStateOf(Mode.NORMAL)
    var front by mutableStateOf(false)
    var info by mutableStateOf(RigInfo())
    var zoom by mutableFloatStateOf(1f)
    var extraCrop by mutableFloatStateOf(1f)
    var flash by mutableIntStateOf(prefs.flash)
    var torch by mutableStateOf(false)
    var torchLevel by mutableIntStateOf(prefs.torchLevel)
    var timer by mutableIntStateOf(prefs.timer)
    var ratio by mutableStateOf(prefs.ratio)
    var quality by mutableStateOf(prefs.videoQuality)
    var mic by mutableStateOf(prefs.mic)
    var dual by mutableStateOf(false)
    /** What dual camera settled on, for the notice ("FHD", "1.5 MP"). */
    var dualNote by mutableStateOf("")
    var grid by mutableStateOf(prefs.grid)
    var recording by mutableStateOf(false)
    var recordStart by mutableLongStateOf(0L)
    var countdown by mutableIntStateOf(0)
    var lastThumb by mutableStateOf<Bitmap?>(null)
    var lastSaved by mutableStateOf<Saved?>(null)
    var notice by mutableStateOf<Int?>(null)
    var cameraError by mutableStateOf<Int?>(null)
    var bound by mutableStateOf(false)
    var busyShots by mutableIntStateOf(0)
    var hasNight by mutableStateOf(false)
    var hasPortrait by mutableStateOf(false)
    var hasSlowMo by mutableStateOf(false)
    /** Pro mode's manual settings (kept while the app runs) and its RAW switch (saved). */
    var manual by mutableStateOf(Manual()); private set
    var raw by mutableStateOf(prefs.proRaw)
    var proCaps by mutableStateOf(ProCaps())
    /** Night/HDR/Portrait: the camera is gathering frames (0-100), or -1. Shown as "Hold still". */
    var holdProgress by mutableIntStateOf(-1)
    /** Photo > Normal: the phone's HDR extension (off by default for sharp, instant photos). */
    var hdr by mutableStateOf(prefs.hdr)
    var hasHdr by mutableStateOf(false)
    var smallPhotos by mutableStateOf(prefs.smallPhotos)
    /** QR codes are read in Photo > Normal too. */
    var qrInPhoto by mutableStateOf(prefs.qrInPhoto)
    /** The photo frame ("" = none). Shown live and drawn into the saved photo. */
    var frame by mutableStateOf(prefs.frameId.let { if (FrameArt.isBuiltIn(it) || (FrameArt.isMine(it) && FrameArt.fileOf(context, it).exists())) it else "" })
    /** Frames work in the photo modes; not in video, Background or the QR scanner. */
    val frameAllowed get() = !video && !background && mode in setOf(Mode.NORMAL, Mode.NIGHT, Mode.PORTRAIT, Mode.PRO)
    val qr = QrScanner { busyShots > 0 || bursting }
    /** Photo > Normal shows a small pill for a found code; tapping it opens the full card. */
    var qrExpanded by mutableStateOf(false)
    val timelapse = Timelapse()
    /** Document mode: live page edges, and what happens after a shot. */
    val doc = DocDetect().also { d -> d.onSteady = { if (mode == Mode.DOCUMENT && DocScan.auto && bound && !docBusy) captureDoc() } }
    var docBusy by mutableStateOf(false)
    var onDocShot: (() -> Unit)? = null
    /** Back to the document's pages (from the camera's "N pages · Done"). */
    var onDocPages: (() -> Unit)? = null
    /** A background capture was just asked to start; until then (max 4 s) the screen leaves the camera alone. */
    private var bgStartingUntil = 0L
    fun bgEnded() { bgStartingUntil = 0L; rebind() }
    var timelapseMs by mutableStateOf(prefs.timelapseMs)
    var hasFront by mutableStateOf(true)
    var dualSupported by mutableStateOf(prefs.dualSupported)
    /** The device's rotation as a multiple of 90°, for photos and for turning the icons. */
    var deviceRotation by mutableIntStateOf(0)
    /** Increments on every shutter press, to run the shutter flash animation. */
    var shutterTick by mutableIntStateOf(0)
    /** Bumped when the background defaults change, so the pills re-read them. */
    var bgVersion by mutableIntStateOf(0)
    /** Bumped while pinching or double-tapping the preview, to show the zoom readout. */
    var zoomHud by mutableIntStateOf(0)

    val video get() = category == Category.VIDEO
    val background get() = mode == Mode.BACKGROUND
    val bgKind get() = if (video) BgKind.VIDEO else BgKind.PHOTO
    /** The lens the preview is showing: in Background mode, the background default's. */
    val lensFront get() = if (background) prefs.bg(bgKind).front else front
    val modes: List<Mode> get() = buildList {
        prefs.version // re-read when settings change (hide or rename Background mode)
        if (category == Category.PHOTO) { if (hasNight) add(Mode.NIGHT); if (hasPortrait) add(Mode.PORTRAIT) }
        if (category == Category.VIDEO && hasSlowMo) add(Mode.SLOWMO)
        add(Mode.NORMAL)
        if (category == Category.PHOTO) { add(Mode.DOCUMENT); add(Mode.PRO) }
        if (category == Category.VIDEO) add(Mode.TIMELAPSE)
        if (mode == Mode.QR) add(Mode.QR)
        if (!prefs.hideBg || bgRevealed || mode == Mode.BACKGROUND) add(Mode.BACKGROUND)
    }
    /** A hidden Background mode was revealed by the hold gesture (until FluidCamera leaves the screen). */
    var bgRevealed by mutableStateOf(false)

    private val switchTaps = ArrayDeque<Pair<Category, Long>>()

    /**
     * A tap on the Photo or Video switch. Switches as usual; if Background mode is hidden, it also checks the
     * chosen secret: N quick taps on one button, or Photo, Video, Photo, all within 2 seconds.
     */
    fun switchTapped(cat: Category) {
        selectCategory(cat)
        if (!prefs.hideBg || recording) return
        val now = SystemClock.elapsedRealtime()
        switchTaps.addLast(cat to now)
        while (switchTaps.isNotEmpty() && now - switchTaps.first().second > 2000) switchTaps.removeFirst()
        while (switchTaps.size > 7) switchTaps.removeFirst()
        val hit = when (prefs.bgOpen) {
            BgOpen.TAPS -> { val n = prefs.bgTaps; switchTaps.size >= n && switchTaps.takeLast(n).all { it.first == cat } }
            BgOpen.PATTERN -> switchTaps.size >= 3 && switchTaps.takeLast(3).map { it.first } == listOf(Category.PHOTO, Category.VIDEO, Category.PHOTO)
            else -> false
        }
        if (hit) { switchTaps.clear(); revealBackground() }
    }

    /** The hold gesture on the Photo/Video switch (when that's the chosen way). */
    fun switchHeld() { if (prefs.hideBg && prefs.bgOpen == BgOpen.HOLD) revealBackground() }

    /** The hold gesture on the Photo/Video switch: opens a hidden Background mode (asking for its lock if set). */
    fun revealBackground() {
        if (recording) return
        if (prefs.lockBgMode && !Lock.isOpen(context, LockArea.BACKGROUND)) { onNeedBgUnlock?.invoke(); return }
        bgRevealed = true; selectMode(Mode.BACKGROUND)
    }

    private var bindJob: Job? = null
    private var timerJob: Job? = null
    // Loaded off the main thread, so the first shutter press doesn't wait for disk.
    /** Shutter and video sounds (choice and volume in Settings). */
    val sounds = Sounds(context)

    private val orientation = object : OrientationEventListener(context) {
        override fun onOrientationChanged(deg: Int) {
            if (deg == ORIENTATION_UNKNOWN) return
            val q = when (deg) { in 45..134 -> 3; in 135..224 -> 2; in 225..314 -> 1; else -> 0 }
            if (q != deviceRotation) {
                deviceRotation = q
                rig.setRotation(intArrayOf(Surface.ROTATION_0, Surface.ROTATION_90, Surface.ROTATION_180, Surface.ROTATION_270)[q])
            }
        }
    }

    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    fun onResume() {
        hasCameraPermission = granted(Manifest.permission.CAMERA)
        // Back from a link or share: scanning carries on, with no old card in the way.
        qr.dismiss()
        if (orientation.canDetectOrientation()) orientation.enable()
        grid = prefs.grid
        rebind()
    }

    fun onPause() {
        flushBgZoom()
        orientation.disable()
        if (recording) { if (mode == Mode.TIMELAPSE) stopTimelapse() else rig.stopVideo() }
        if (bursting) stopBurst()
        timerJob?.cancel(); countdown = 0
        torch = false
    }

    init { rig.onProgress = { p -> if (p < 0) { if (busyShots == 0) holdProgress = -1 } else if (slowCapture) holdProgress = p } }

    init {
        // Background defaults changed anywhere (Background settings, widget, tiles): show them now, no restart needed.
        owner.lifecycleScope.launch {
            prefs.changes.collect { key ->
                if (key == "qrInPhoto" && qrInPhoto != prefs.qrInPhoto) { changeQrInPhoto(prefs.qrInPhoto); return@collect }
                if (!key.startsWith("bg.")) return@collect
                bgVersion++
                if (!background || BgState.running || !bound) return@collect
                if (!key.startsWith("bg.${bgKind.name}.")) return@collect
                when (key.substringAfterLast('.')) {
                    "camera", "dual", "quality" -> rebind()
                    "zoom" -> { val d = prefs.bg(bgKind); rig.setZoom(d.zoom).let { zoom = it; extraCrop = rig.extraCrop } }
                }
            }
        }
    }

    /** Looks up what this phone's camera can do, once. */
    fun probe() = owner.lifecycleScope.launch {
        if (!hasCameraPermission) return@launch
        hasFront = rig.hasCamera(front = true)
        prefs.hasFront = hasFront
        hasNight = rig.extensionAvailable(ExtensionMode.NIGHT, false)
        hasPortrait = rig.extensionAvailable(ExtensionMode.BOKEH, false)
        hasSlowMo = rig.slowMoSupported(false)
        hasHdr = rig.extensionAvailable(ExtensionMode.HDR, false)
        dualSupported = rig.dualSupported()
        prefs.dualSupported = dualSupported
    }

    /** Binds the camera for the current mode (or releases it while background capture has it). */
    fun rebind() {
        flushBgZoom()
        bindJob?.cancel()
        bindJob = owner.lifecycleScope.launch {
            // Never pull the camera from under a photo that's still being taken (Night can take a few seconds).
            rig.awaitCaptures()
            val pv = previewView ?: return@launch
            if (!hasCameraPermission) return@launch
            // While background capture runs, or is starting up, it owns the camera: the screen doesn't take it back.
            if (BgState.running || SystemClock.elapsedRealtime() < bgStartingUntil) { rig.unbind(); bound = false; return@launch }
            val ext = when (mode) {
                Mode.NIGHT -> ExtensionMode.NIGHT
                Mode.PORTRAIT -> ExtensionMode.BOKEH
                // Normal photos: zero shutter lag by default (sharp). HDR (the phone's multi-frame processing) only when
                // switched on, since it captures a moment after the press.
                Mode.NORMAL -> if (hdr && !video && !background && rig.extensionAvailable(ExtensionMode.HDR, front)) ExtensionMode.HDR else ExtensionMode.NONE
                else -> ExtensionMode.NONE
            }
            val v = video && !background
            // In Background mode the preview shows the saved background camera and zoom.
            val bgd = if (background) prefs.bg(bgKind) else null
            val useFront = if (bgd != null) bgd.front else front
            try {
                cameraError = null
                info = rig.bind(camOwner, RigConfig(
                    front = useFront, photo = mode != Mode.QR && mode != Mode.TIMELAPSE, video = v && mode != Mode.TIMELAPSE, preview = pv.surfaceProvider,
                    pro = mode == Mode.PRO, raw = raw && !background && (mode == Mode.PRO || (mode == Mode.NORMAL && !hdr)), slowMo = mode == Mode.SLOWMO && v,
                    smallPhotos = smallPhotos,
                    analyzer = when (mode) {
                        Mode.QR -> qr.analyzer
                        Mode.TIMELAPSE -> if (v) timelapse.analyzer else null
                        // Photo > Normal also reads QR codes (switch in the top bar), unless HDR or dual camera needs the camera.
                        Mode.NORMAL -> if (!v && !background && qrInPhoto && !hdr && !dual) qr.analyzer else null
                        Mode.DOCUMENT -> doc.analyzer
                        else -> null
                    },
                    analysisSize = if (mode == Mode.TIMELAPSE) android.util.Size(1920, 1080) else android.util.Size(1280, 720),
                    analysisRgba = mode == Mode.TIMELAPSE,
                    ratio = if (video) Ratio.R16_9 else if (mode == Mode.DOCUMENT) Ratio.R4_3 else ratio, quality = quality, extension = ext,
                    dual = dual && mode == Mode.NORMAL && !background, pipPreview = pipView?.surfaceProvider, targetRotation = intArrayOf(Surface.ROTATION_0, Surface.ROTATION_90, Surface.ROTATION_180, Surface.ROTATION_270)[deviceRotation],
                ))
                if (dual && mode == Mode.NORMAL && !background) {
                    if (!info.dual) { dual = false; notice = if (dualSupported) R.string.notice_dual_failed else R.string.notice_dual_hardware }
                    else rig.dualLowered?.let { dualNote = it; notice = if (v) R.string.notice_dual_video_lowered else R.string.notice_dual_photo_lowered }
                }
                if (!useFront) prefs.rearMinZoom = info.minZoom
                proCaps = rig.pro
                if (mode == Mode.DOCUMENT) docReady()
                if (mode == Mode.SLOWMO && !rig.slowMoOn) notice = R.string.notice_slowmo_failed
                if (mode == Mode.PRO) rig.applyManual(manual)
                bound = true
                if (bgd != null) { zoom = bgd.zoom; extraCrop = 1f; rig.setZoom(bgd.zoom).let { zoom = it; extraCrop = rig.extraCrop } }
                else zoomTo(if (zoom < info.minZoom) 1f else zoom)
                applyFlash()
                if (torch) rig.setTorch(true, torchLevel)
            } catch (e: Exception) {
                bound = false
                cameraError = R.string.camera_busy
            }
        }
    }

    fun zoomTo(z: Float, gesture: Boolean = false) {
        val v = rig.setZoom(z, gesture)
        zoom = v
        extraCrop = rig.extraCrop
        if (background) {
            // Saved once the pinch settles; the kind and value are fixed now, and flushBgZoom() saves at once
            // whenever something is about to read the defaults (starting a capture, switching, leaving the app).
            bgZoomPending = bgKind to v
            bgZoomSave?.cancel()
            bgZoomSave = owner.lifecycleScope.launch { delay(400); flushBgZoom() }
        }
    }
    private var bgZoomSave: Job? = null
    private var bgZoomPending: Pair<BgKind, Float>? = null

    /** Forgets a Background zoom that's still waiting (newer defaults were saved). */
    fun dropBgZoom() { bgZoomSave?.cancel(); bgZoomSave = null; bgZoomPending = null }

    /** Saves a Background zoom that's still waiting, right now. */
    fun flushBgZoom() {
        bgZoomSave?.cancel(); bgZoomSave = null
        val (k, v) = bgZoomPending ?: return
        bgZoomPending = null
        val d = prefs.bg(k)
        if (d.usesCamera && kotlin.math.abs(d.zoom - v) > 0.001f) { prefs.setBg(d.copy(zoom = v)); bgVersion++ }
    }

    /** The background pills changed a default: show the new camera and zoom in the preview. */
    fun bgDefaultsChanged(cameraChanged: Boolean) {
        dropBgZoom() // the new defaults were just saved; an older pinch must not overwrite them
        bgVersion++
        Surfaces.refresh(context)
        if (cameraChanged) rebind() else { val d = prefs.bg(bgKind); rig.setZoom(d.zoom).let { zoom = it; extraCrop = rig.extraCrop } }
    }

    fun zoomMax() = Zoom.dialMax(info.maxZoom, video && !background)

    fun applyFlash() = rig.setFlash(when (flash) { 1 -> ImageCapture.FLASH_MODE_AUTO; 2 -> ImageCapture.FLASH_MODE_ON; else -> ImageCapture.FLASH_MODE_OFF })

    fun cycleFlash() { flash = (flash + 1) % 3; prefs.flash = flash; applyFlash() }

    fun toggleTorch() { torch = !torch; rig.setTorch(torch, torchLevel) }

    fun changeTorchLevel(l: Int) { torchLevel = l; prefs.torchLevel = l; if (torch) rig.setTorch(true, l) }

    fun cycleTimer() { timer = when (timer) { 0 -> 3; 3 -> 10; else -> 0 }; prefs.timer = timer }

    fun cycleRatio() { ratio = Ratio.entries[(ratio.ordinal + 1) % Ratio.entries.size]; prefs.ratio = ratio; rebind() }

    fun cycleQuality() { quality = when (quality) { VideoQuality.FHD -> VideoQuality.UHD; VideoQuality.UHD -> VideoQuality.HD; else -> VideoQuality.FHD }; prefs.videoQuality = quality; rebind() }

    fun toggleMic() { mic = !mic; prefs.mic = mic }

    fun toggleDual() {
        // Only phones whose cameras can run front and back together offer a camera pair; say so plainly otherwise.
        if (!dualSupported) { notice = R.string.notice_dual_hardware; return }
        dual = !dual; rebind()
    }

    fun flip() {
        flushBgZoom()
        if (recording) return
        front = !front
        zoom = 1f
        dual = false
        rebind()
    }

    fun selectCategory(c: Category) {
        flushBgZoom()
        if (recording || c == category) return
        category = c
        prefs.lastCategory = if (c == Category.VIDEO) "video" else "photo"
        if (mode.category != null && mode.category != c) mode = Mode.NORMAL
        rebind()
    }

    /** We just sent the user to Android's overlay setting: coming back shouldn't relock or switch modes. */
    var sentToSettings = false

    /** Called instead of switching to Background mode while that mode is locked. */
    var onNeedBgUnlock: (() -> Unit)? = null

    fun selectMode(m: Mode) {
        flushBgZoom()
        if (recording || m == mode) return
        if (m == Mode.BACKGROUND && prefs.lockBgMode && !Lock.isOpen(context, LockArea.BACKGROUND)) { onNeedBgUnlock?.invoke(); return }
        if (m == Mode.BACKGROUND) bgRevealed = true
        if (mode == Mode.QR) qr.dismiss()
        mode = m
        if (m == Mode.BACKGROUND) { torch = false }
        rebind()
    }

    fun updateManual(m: Manual) { manual = m; rig.applyManual(m) }
    fun pickFrame(id: String) { frame = id; prefs.frameId = id }
    /** The Frames sheet is open. */
    var showFrames by mutableStateOf(false)
    fun toggleQrInPhoto() { changeQrInPhoto(!qrInPhoto) }
    fun changeQrInPhoto(on: Boolean) { qrInPhoto = on; prefs.qrInPhoto = on; qr.reset(); qrExpanded = false; rebind() }
    fun toggleSize() { smallPhotos = !smallPhotos; prefs.smallPhotos = smallPhotos; rebind() }
    fun toggleHdr() { hdr = !hdr; prefs.hdr = hdr; rebind() }
    fun toggleRaw() { raw = !raw; prefs.proRaw = raw; rebind() }

    /** Back to Photo > Normal ("When the camera opens: Photo camera"). */
    fun resetToPhoto() {
        if (recording) return
        val changed = category != Category.PHOTO || mode != Mode.NORMAL
        category = Category.PHOTO; prefs.lastCategory = "photo"; mode = Mode.NORMAL; dual = false
        if (changed) rebind()
    }

    /** Leaves Background mode without asking (used when it locks again). */
    fun leaveBackground() { if (mode == Mode.BACKGROUND && !recording) { mode = Mode.NORMAL; rebind() } }

    /** On leaving the app: a hidden Background mode hides again. */
    fun hideBackgroundAgain() { bgRevealed = false; if (prefs.hideBg) leaveBackground() }

    /** Swipe on the viewfinder: the next or previous sub-mode, then across to the other switch. */
    fun swipe(dir: Int) {
        if (recording) return
        val list = modes
        val i = list.indexOf(mode) + dir
        if (i in list.indices) selectMode(list[i])
        else if (dir > 0 && category == Category.PHOTO) { selectCategory(Category.VIDEO); selectMode(Mode.NORMAL) }
        else if (dir < 0 && category == Category.VIDEO) { selectCategory(Category.PHOTO); selectMode(Mode.NORMAL) }
    }

    private fun playSound(which: Int) {
        val kind = when (which) { MediaActionSound.START_VIDEO_RECORDING -> Sounds.Kind.START; MediaActionSound.STOP_VIDEO_RECORDING -> Sounds.Kind.STOP; else -> Sounds.Kind.SHUTTER }
        sounds.play(kind, forced = info.mustPlayShutterSound)
    }

    /** The shutter: a photo (after the timer), or start/stop a video, or start/stop background capture. */
    fun shutter(onNeedMic: () -> Unit, onNeedNotifications: () -> Unit) {
        if (background) {
            if (BgState.running) BackgroundCaptureService.send(context, BackgroundCaptureService.ACTION_STOP)
            else startBackground(bgKind, onNeedMic, onNeedNotifications)
            return
        }
        if (!bound) return
        if (mode == Mode.DOCUMENT && !video) { captureDoc(); return }
        if (video && mode == Mode.TIMELAPSE) { if (recording) stopTimelapse() else startTimelapse(); return }
        if (video) { if (recording) stopVideo() else startVideo(onNeedMic); return }
        if (countdown > 0) { timerJob?.cancel(); countdown = 0; return }
        if (timer > 0) {
            timerJob = owner.lifecycleScope.launch {
                for (s in timer downTo 1) { countdown = s; delay(1000) }
                countdown = 0
                takePhoto()
            }
        } else takePhoto()
    }

    /** Burst: photos for as long as the shutter is held (Normal and Pro photo modes). */
    var bursting by mutableStateOf(false); private set
    var burstCount by mutableIntStateOf(0); private set
    private var burstJob: Job? = null
    val canBurst get() = !video && !background && bound && rig.canTakePhoto && (mode == Mode.NORMAL || mode == Mode.PRO) && countdown == 0

    fun startBurst() {
        if (!canBurst || bursting) return
        bursting = true; burstCount = 0
        burstJob = owner.lifecycleScope.launch {
            // As fast as the camera keeps up, with at most a few photos waiting to be saved (no lag, no memory spikes).
            while (bursting && burstCount < MAX_BURST) {
                if (busyShots < 3) { takePhoto(); burstCount++ }
                delay(90)
            }
            bursting = false
        }
    }

    fun stopBurst() { bursting = false; burstJob = null }

    /** Modes where the camera gathers several frames after the press, so the phone must be held still. */
    val slowCapture get() = !video && !background && (mode == Mode.NIGHT || mode == Mode.PORTRAIT || (mode == Mode.NORMAL && hdr))

    fun takePhoto() {
        if (!rig.canTakePhoto) return
        if (slowCapture) holdProgress = 0
        shutterTick++
        playSound(MediaActionSound.SHUTTER_CLICK)
        busyShots++
        // On-device enhancement: normal photos only (Pro, Night, Portrait and HDR keep the camera's own result; bursts stay fast).
        val enh = if (prefs.enhance && !bursting && !background && mode == Mode.NORMAL && !hdr && !rig.rawOn)
            Enhance.Options(levels = prefs.enhanceLevels, lowLight = prefs.enhanceLowLight, sharpen = prefs.enhanceSharpen) else null
        rig.takePhoto(prefs.saveTo, prefs.folderUri, prefs.stripDevice, enh, prefs.enhanceKeepOriginal,
            frame.takeIf { it.isNotEmpty() && frameAllowed }, prefs.frameKeepPlain) { saved ->
            busyShots--
            holdProgress = -1
            if (saved == null) notice = R.string.notice_photo_failed else gotSaved(saved)
        }
    }

    private fun startVideo(onNeedMic: () -> Unit) {
        if (mic && !granted(Manifest.permission.RECORD_AUDIO)) { onNeedMic(); return }
        val ok = rig.startVideo(prefs.saveTo, prefs.folderUri, audio = mic && !rig.slowMoOn,
            onEvent = { e -> if (e is VideoRecordEvent.Start) { recording = true; recordStart = SystemClock.elapsedRealtime() } },
            done = { saved -> recording = false; if (saved != null) gotSaved(saved) else notice = R.string.notice_video_failed })
        if (ok) { playSound(MediaActionSound.START_VIDEO_RECORDING); recording = true; recordStart = SystemClock.elapsedRealtime() }
        else notice = R.string.notice_video_failed
    }

    /** Document mode: a full-resolution shot with the corners seen at that moment, then the adjust screen. */
    fun captureDoc() {
        if (docBusy || !bound) return
        docBusy = true
        val found = doc.quad
        val f = DocScan.newFile(context)
        shutterTick++
        playSound(MediaActionSound.SHUTTER_CLICK)
        doc.enabled = false
        rig.capturePlain(f) { ok ->
            docBusy = false
            doc.reset()
            if (ok) { DocScan.startShot(f, found); onDocShot?.invoke() }
            else { doc.enabled = true; notice = R.string.notice_photo_failed }
        }
    }

    /** Back in Document mode on the camera: look for the next page. */
    fun docReady() { doc.reset(); doc.enabled = true }

    fun setTimelapseInterval(ms: Long) { timelapseMs = ms; prefs.timelapseMs = ms }

    private fun startTimelapse() {
        val f = java.io.File(context.cacheDir, "timelapse-${System.nanoTime()}.mp4")
        timelapse.start(f, timelapseMs)
        playSound(MediaActionSound.START_VIDEO_RECORDING)
        recording = true; recordStart = SystemClock.elapsedRealtime()
    }

    fun stopTimelapse() {
        playSound(MediaActionSound.STOP_VIDEO_RECORDING)
        val saveTo = prefs.saveTo; val folder = prefs.folderUri
        timelapse.stop { f ->
            // On the encoder thread: move the finished file to where videos go.
            val saved = f?.let { file ->
                runCatching {
                    val now = System.currentTimeMillis()
                    val name = Media.name(video = true, now = now)
                    val dest = Media.create(context, saveTo, folder, name, video = true) ?: Media.create(context, SaveTo.GALLERY, "", name, video = true)!!
                    try { Media.copyInto(context, file, dest); Media.publish(context, dest) } catch (e: Exception) { Media.discard(context, dest); throw e }
                    Saved(dest, video = true, time = now)
                }.getOrNull().also { if (it == null) file.delete() }
            }
            ContextCompat.getMainExecutor(context).execute {
                recording = false
                if (saved != null) gotSaved(saved) else notice = R.string.notice_video_failed
            }
        }
    }

    fun stopVideo() { playSound(MediaActionSound.STOP_VIDEO_RECORDING); rig.stopVideo() }

    private fun gotSaved(saved: Saved) {
        lastSaved = saved
        owner.lifecycleScope.launch {
            lastThumb = withContext(Dispatchers.IO) { Media.thumbnail(context, saved.uri, 160) }
        }
    }

    fun startBackground(kind: BgKind, onNeedMic: () -> Unit, onNeedNotifications: () -> Unit) {
        flushBgZoom() // the service reads the saved zoom straight away
        Diag.log(context, "app: start $kind from the camera screen")
        val d = prefs.bg(kind)
        if (d.usesCamera && !granted(Manifest.permission.CAMERA)) return
        if (kind == BgKind.VIDEO && (d.mic || !d.usesCamera) && !granted(Manifest.permission.RECORD_AUDIO)) { onNeedMic(); return }
        if (android.os.Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) onNeedNotifications()
        if (d.usesCamera && d.overlay != Overlay.OFF && !android.provider.Settings.canDrawOverlays(context)) {
            // The floating preview needs "Display over other apps". Send the user there; they press the shutter again after.
            notice = R.string.notice_overlay_permission
            sentToSettings = true
            runCatching {
                context.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    android.net.Uri.parse("package:${context.packageName}")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return
        }
        rig.unbind(); bound = false
        bgStartingUntil = SystemClock.elapsedRealtime() + 4000
        BackgroundCaptureService.start(context, kind)
        // If it never got going, take the camera back once the wait is over.
        owner.lifecycleScope.launch { delay(4100); if (!BgState.running) { bgStartingUntil = 0L; rebind() } }
    }

    /** Volume keys on the camera screen. Returns true if handled. */
    fun volumeKey(up: Boolean): Boolean {
        if (BgState.running) { if (up) BackgroundCaptureService.send(context, BackgroundCaptureService.ACTION_SNAP); return BgState.running && up }
        if (recording && up && rig.canTakePhoto) { takePhoto(); return true }
        return when (prefs.volumeKeys) {
            VolumeAction.SHUTTER -> { shutter({}, {}); true }
            VolumeAction.ZOOM -> { zoomTo(Zoom.snap(zoom * if (up) 1.25f else 0.8f, Zoom.stops(info.minZoom, front))); true }
            VolumeAction.VOLUME -> false
        }
    }

    fun close() { rig.close(); sounds.release() }
}
