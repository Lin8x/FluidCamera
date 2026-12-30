package io.github.lin8x.fluidcamera

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.graphics.ImageFormat
import android.media.ImageReader
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.util.Log
import android.util.Rational
import android.view.Surface
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CompositionSettings
import androidx.camera.core.ConcurrentCamera
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.MeteringPoint
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileDescriptorOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

suspend fun <T> ListenableFuture<T>.await(): T = suspendCancellableCoroutine { c ->
    addListener({
        try { c.resume(get()) } catch (e: java.util.concurrent.ExecutionException) { c.resumeWithException(e.cause ?: e) }
        catch (e: Exception) { c.resumeWithException(e) }
    }, Runnable::run)
    c.invokeOnCancellation { cancel(false) }
}

/** What to bind. Video is always 16:9; [ratio] crops photos. */
data class RigConfig(
    val front: Boolean = false,
    val photo: Boolean = true,
    val video: Boolean = false,
    val preview: Preview.SurfaceProvider? = null,
    val ratio: Ratio = Ratio.R4_3,
    val quality: VideoQuality = VideoQuality.FHD,
    val extension: Int = ExtensionMode.NONE,
    val dual: Boolean = false,
    val fastShutter: Boolean = true,
    /** Pro mode: no extension, manual controls allowed, RAW + JPEG when [raw] and the camera can. */
    val pro: Boolean = false,
    /** Zero-shutter-lag photos; turned off only if this camera refuses them. */
    val zsl: Boolean = true,
    /** Dual photo: the second camera's live view (the small window). */
    val pipPreview: Preview.SurfaceProvider? = null,
    /** Photo size: false = the full sensor resolution, true = about 4 MP (smaller files). */
    val smallPhotos: Boolean = false,
    /** Slow motion: a high-speed video session (120 or 240 fps, played back slowed down). */
    val slowMo: Boolean = false,
    val raw: Boolean = false,
    /** QR scanning: an image analysis stream goes to this. */
    val analyzer: androidx.camera.core.ImageAnalysis.Analyzer? = null,
    val analysisSize: android.util.Size = android.util.Size(1280, 720),
    /** Analysis frames as RGBA (timelapse) instead of YUV (QR). */
    val analysisRgba: Boolean = false,
    val targetRotation: Int = Surface.ROTATION_0,
)

/** What Pro mode can set on the bound camera. */
data class ProCaps(
    val manualSensor: Boolean = false,
    val iso: android.util.Range<Int>? = null,
    val exposureNs: android.util.Range<Long>? = null,
    /** Closest focus in diopters (0 = fixed focus). */
    val minFocus: Float = 0f,
    val raw: Boolean = false,
    val ev: android.util.Range<Int> = android.util.Range(0, 0),
    val evStep: Float = 0f,
)

/** Manual settings for Pro mode; null means automatic. */
data class Manual(
    val iso: Int? = null,
    val shutterNs: Long? = null,
    val focus: Float? = null,
    val awb: Int = android.hardware.camera2.CaptureRequest.CONTROL_AWB_MODE_AUTO,
    val ev: Int = 0,
)

/** What the bound camera can do. */
data class RigInfo(
    val minZoom: Float = 1f,
    val maxZoom: Float = 1f,
    val hasFlash: Boolean = false,
    val torchLevels: Int = 0,
    val photoInVideo: Boolean = false,
    val dual: Boolean = false,
    val mustPlayShutterSound: Boolean = false,
)

/**
 * CameraX for both the camera screen and background capture: binds the use cases, zooms (past the camera's
 * own maximum by cropping), runs the torch and flash, takes photos and records videos. Call from the main thread.
 */
class CameraRig(private val context: Context) {
    private val app = context.applicationContext
    var provider: ProcessCameraProvider? = null; private set
    private var extensions: ExtensionsManager? = null
    var camera: Camera? = null; private set
    private var concurrent: ConcurrentCamera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var recordingFd: ParcelFileDescriptor? = null
    private var headless: ImageReader? = null
    /** Dual photo: the second camera's ImageCapture (the small window's picture). */
    private var imageCapture2: ImageCapture? = null
    /** Dual camera ran at lower settings than asked (a short note for the user), or null. */
    var dualLowered: String? = null; private set
    /** Only this rig's own use cases: the camera provider is shared by the whole app (screen and background service). */
    private var bound = listOf<UseCase>()
    private var config = RigConfig()
    var info = RigInfo(); private set
    var pro = ProCaps(); private set
    /** This bind writes a RAW (DNG) file next to each JPEG. */
    var rawOn = false; private set
    /** The current bind is a high-speed (slow motion) session. */
    var slowMoOn = false; private set
    private var session: androidx.camera.core.SessionConfig? = null
    /** The part of the zoom FluidCamera does itself, by cropping (1 = none). The preview scales by it too. */
    var extraCrop = 1f; private set
    var zoom = 1f; private set
    val recordingNow get() = recording != null
    private val analysisExecutor = Executors.newSingleThreadExecutor { Thread(it, "fluidcamera-scan").apply { priority = Thread.MIN_PRIORITY } }
    private val io = Executors.newSingleThreadExecutor { Thread(it, "fluidcamera-save").apply { priority = Thread.NORM_PRIORITY - 1 } }
    private val main get() = ContextCompat.getMainExecutor(app)
    private val lowRam = (app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).isLowRamDevice
    @Volatile private var cache: File? = null
    init { io.execute { cache = app.cacheDir } }

    suspend fun provider(): ProcessCameraProvider = provider ?: ProcessCameraProvider.getInstance(app).await().also { provider = it }

    suspend fun extensionsManager(): ExtensionsManager? = extensions ?: runCatching {
        ExtensionsManager.getInstanceAsync(app, provider()).await()
    }.getOrNull().also { extensions = it }

    suspend fun hasCamera(front: Boolean): Boolean = runCatching {
        provider().hasCamera(if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA)
    }.getOrDefault(false)

    private val extCache = HashMap<Pair<Int, Boolean>, Boolean>()

    /** Whether the phone offers an extension mode (asked once per mode and lens, then remembered). */
    suspend fun extensionAvailable(mode: Int, front: Boolean): Boolean {
        extCache[mode to front]?.let { return it }
        val m = extensionsManager() ?: return false // not known yet: ask again next time
        val yes = try { m.isExtensionAvailable(selector(front), mode) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { return false }
        extCache[mode to front] = yes
        return yes
    }

    /** True if this phone can run the front and back cameras at once (CameraX concurrent camera). */
    suspend fun dualSupported(): Boolean = runCatching { dualPair() != null }.getOrDefault(false)

    private suspend fun dualPair(): Pair<CameraSelector, CameraSelector>? {
        for (pair in provider().availableConcurrentCameraInfos) {
            val back = pair.firstOrNull { it.lensFacing == CameraSelector.LENS_FACING_BACK } ?: continue
            val front = pair.firstOrNull { it.lensFacing == CameraSelector.LENS_FACING_FRONT } ?: continue
            return back.cameraSelector to front.cameraSelector
        }
        return null
    }

    private fun selector(front: Boolean) = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA

    /** Binds [cfg] to [owner]. Falls back step by step (no dual, no photos during video) rather than failing. */
    suspend fun bind(owner: LifecycleOwner, cfg: RigConfig): RigInfo {
        val p = provider()
        config = cfg
        unbindInternal(p)
        if (cfg.slowMo && cfg.video) {
            runCatching { return bindSlowMo(p, owner, cfg) }.onFailure { Log.w(TAG, "Slow motion didn't start", it) }
        }
        if (cfg.dual && cfg.video) {
            runCatching { bindDual(p, owner, cfg) }.onSuccess { return it }
                .onFailure { Log.w(TAG, "Dual camera didn't start", it) }
        }
        if (cfg.dual && !cfg.video && cfg.photo) {
            runCatching { bindDualPhoto(p, owner, cfg) }.onSuccess { return it }
                .onFailure { Log.w(TAG, "Dual photo didn't start", it) }
        }
        runCatching { return bindSingle(p, owner, cfg, photoInVideo = true) }
            .onFailure { Log.w(TAG, "Bind failed, trying without zero shutter lag", it) }
        if (cfg.zsl) runCatching { return bindSingle(p, owner, cfg.copy(zsl = false), photoInVideo = true) }
            .onFailure { Log.w(TAG, "Bind failed, trying without photos during video", it) }
        // QR reading in Photo is a bonus: if the camera can't run it alongside the photo, take photos without it.
        if (cfg.analyzer != null && cfg.photo && !cfg.video) runCatching { return bindSingle(p, owner, cfg.copy(analyzer = null), photoInVideo = true) }
            .onFailure { Log.w(TAG, "Bind failed without QR reading too", it) }
        if (cfg.extension != ExtensionMode.NONE) {
            runCatching { return bindSingle(p, owner, cfg.copy(extension = ExtensionMode.NONE), photoInVideo = true) }
                .onFailure { Log.w(TAG, "Bind without the extension failed too", it) }
        }
        return bindSingle(p, owner, cfg, photoInVideo = false)
    }

    @androidx.annotation.OptIn(androidx.camera.core.ExperimentalZeroShutterLag::class)
    private suspend fun bindSingle(p: ProcessCameraProvider, owner: LifecycleOwner, cfg: RigConfig, photoInVideo: Boolean): RigInfo {
        unbindInternal(p)
        val ratio = if (cfg.video) AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
                    else if (cfg.ratio == Ratio.R16_9) AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
                    else AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
        val res = ResolutionSelector.Builder().setAspectRatioStrategy(ratio).build()
        val cases = mutableListOf<UseCase>()
        cfg.preview?.let { sp -> cases += Preview.Builder().setResolutionSelector(res).build().also { it.surfaceProvider = sp } }
        val wantPhoto = cfg.photo && (!cfg.video || photoInVideo)
        // Photos: the largest size the sensor gives third-party apps at this ratio, best-quality processing, JPEG 95.
        val photoRes = ResolutionSelector.Builder().setAspectRatioStrategy(ratio)
            .setResolutionStrategy(if (cfg.smallPhotos) ResolutionStrategy(android.util.Size(2304, 1728), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
                                   else ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY).build()
        val ic = if (wantPhoto) ImageCapture.Builder()
            .setResolutionSelector(photoRes)
            // Zero shutter lag: the photo is the frame you saw when you pressed, from the camera's own buffer, so a
            // moving hand can't blur it. Extensions (Night, Portrait, HDR) and RAW need their own slower capture.
            .setCaptureMode(when {
                cfg.extension != ExtensionMode.NONE && !cfg.video && !cfg.pro && cfg.analyzer == null -> ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
                cfg.raw -> ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                cfg.zsl -> ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG
                else -> ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
            })
            .setJpegQuality(95)
            .apply {
                val formats = runCatching { ImageCapture.getImageCaptureCapabilities(p.getCameraInfo(selector(cfg.front))).supportedOutputFormats }.getOrDefault(emptySet())
                if (cfg.raw && ImageCapture.OUTPUT_FORMAT_RAW_JPEG in formats) setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW_JPEG)
            }
            .setTargetRotation(cfg.targetRotation)
            .build() else null
        ic?.let { cases += it }
        // QR scanning: a small, latest-frame-only stream, so the preview never waits for it.
        cfg.analyzer?.let { an ->
            cases += androidx.camera.core.ImageAnalysis.Builder()
                .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(ratio)
                    .setResolutionStrategy(ResolutionStrategy(cfg.analysisSize, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
                .setBackpressureStrategy(androidx.camera.core.ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(if (cfg.analysisRgba) androidx.camera.core.ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888 else androidx.camera.core.ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                .setTargetRotation(cfg.targetRotation)
                .build().also { it.setAnalyzer(analysisExecutor, an) }
        }
        val vc = if (cfg.video) videoCaptureFor(cfg).also { cases += it } else null
        val group = UseCaseGroup.Builder().apply {
            cases.forEach { addUseCase(it) }
            // The photo crop (4:3, 16:9, 1:1); the preview is laid out at the same ratio, so what you see is what you get.
            // Only 1:1 needs a crop, and a square is the same whichever way the phone is held. 4:3 and 16:9 photos
            // are the camera's whole frame at that shape (the preview shows all of it). Before, a 3:4 crop was fixed
            // when the camera started (phone upright), so photos taken sideways were cut to a tall 3:4 strip.
            if (!cfg.video && cfg.ratio == Ratio.R1_1) setViewPort(ViewPort.Builder(Rational(1, 1), cfg.targetRotation).build())
        }.build()
        var sel = selector(cfg.front)
        if (cfg.extension != ExtensionMode.NONE && !cfg.video && !cfg.pro && cfg.analyzer == null) {
            extensionsManager()?.takeIf { it.isExtensionAvailable(sel, cfg.extension) }?.let { sel = it.getExtensionEnabledCameraSelector(sel, cfg.extension) }
        }
        val cam = p.bindToLifecycle(owner, sel, group)
        camera = cam; imageCapture = ic; videoCapture = vc; bound = cases
        rawOn = ic?.outputFormat == ImageCapture.OUTPUT_FORMAT_RAW_JPEG
        return finishBind(cam, photoInVideo = cfg.video && ic != null, dual = false)
    }

    /** True if this camera can record high-speed video for slow motion. */
    suspend fun slowMoSupported(front: Boolean = false): Boolean = runCatching {
        Recorder.getHighSpeedVideoCapabilities(provider().getCameraInfo(selector(front)))
            ?.getSupportedQualities(androidx.camera.core.DynamicRange.SDR)?.isNotEmpty() == true
    }.getOrDefault(false)

    private suspend fun bindSlowMo(p: ProcessCameraProvider, owner: LifecycleOwner, cfg: RigConfig): RigInfo {
        unbindInternal(p)
        val sel = selector(cfg.front)
        val caps = Recorder.getHighSpeedVideoCapabilities(p.getCameraInfo(sel)) ?: error("No high-speed video")
        val qs = caps.getSupportedQualities(androidx.camera.core.DynamicRange.SDR)
        val q = listOf(Quality.FHD, Quality.HD).firstOrNull { it in qs } ?: qs.first()
        val vc = VideoCapture.withOutput(Recorder.Builder().setQualitySelector(QualitySelector.from(q)).build())
        val preview = Preview.Builder().build().also { it.surfaceProvider = cfg.preview ?: headlessSurface() }
        // The fastest rate the phone offers (often 240, else 120 fps), recorded to play back slowed down.
        val ranges = p.getCameraInfo(sel).getSupportedFrameRateRanges(androidx.camera.video.HighSpeedVideoSessionConfig(vc, preview))
        val best = ranges.filter { it.lower == it.upper }.maxByOrNull { it.upper } ?: ranges.maxByOrNull { it.upper }
        val sc = if (best != null) androidx.camera.video.HighSpeedVideoSessionConfig(vc, preview, best, true)
                 else androidx.camera.video.HighSpeedVideoSessionConfig(vc, preview)
        val cam = p.bindToLifecycle(owner, sel, sc)
        session = sc; slowMoOn = true; slowMoFps = best?.upper ?: 120
        camera = cam; imageCapture = null; videoCapture = vc; bound = listOf(preview, vc)
        return finishBind(cam, photoInVideo = false, dual = false)
    }
    var slowMoFps = 0; private set

    /**
     * Dual video: both cameras in one recording, the second as picture-in-picture. Phones only promise two cameras
     * at once at modest sizes, so this tries the chosen quality capped at 1080p, then 720p, then SD, and says
     * what it settled on if that's lower than asked.
     */
    private suspend fun bindDual(p: ProcessCameraProvider, owner: LifecycleOwner, cfg: RigConfig): RigInfo {
        val (back, front) = dualPair() ?: error("No camera pair")
        val wanted = cfg.quality
        val tries = listOf(VideoQuality.FHD, VideoQuality.HD, VideoQuality.SD).filter { it.ordinal >= maxOf(wanted.ordinal, VideoQuality.FHD.ordinal) }
        var last: Throwable? = null
        for (q in tries) {
            try {
                unbindInternal(p)
                val preview = Preview.Builder().setResolutionSelector(dualRes(android.util.Size(1280, 720), AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)).build()
                preview.surfaceProvider = cfg.preview ?: headlessSurface()
                val vc = videoCaptureFor(cfg.copy(quality = q))
                val group = UseCaseGroup.Builder().addUseCase(preview).addUseCase(vc).build()
                val main = CompositionSettings.Builder().setAlpha(1f).setOffset(0f, 0f).setScale(1f, 1f).build()
                val pip = CompositionSettings.Builder().setAlpha(1f).setOffset(2 / 3f - 0.1f, -2 / 3f + 0.1f)
                    .setScale(1 / 3f, 1 / 3f).setRoundedCornerRatio(0.1f).build()
                val (first, second) = if (cfg.front) front to back else back to front
                val cc = p.bindToLifecycle(listOf(
                    ConcurrentCamera.SingleCameraConfig(first, group, main, owner),
                    ConcurrentCamera.SingleCameraConfig(second, group, pip, owner),
                ))
                concurrent = cc
                bound = listOf(preview, vc)
                val cam = cc.cameras.first()
                camera = cam; imageCapture = null; videoCapture = vc
                dualLowered = if (q.ordinal > wanted.ordinal) q.name else null
                return finishBind(cam, photoInVideo = false, dual = true)
            } catch (e: Exception) { last = e; Log.w(TAG, "Dual video at $q didn't start", e) }
        }
        throw last ?: IllegalStateException("Dual camera")
    }

    /**
     * Dual photo: each camera gets its own preview and photo capture (at the sizes phones allow for two cameras at
     * once); a press takes both and joins them into one photo, the second camera as an inset.
     */
    private suspend fun bindDualPhoto(p: ProcessCameraProvider, owner: LifecycleOwner, cfg: RigConfig): RigInfo {
        val (back, front) = dualPair() ?: error("No camera pair")
        var last: Throwable? = null
        for (size in listOf(android.util.Size(1440, 1080), android.util.Size(1280, 960), android.util.Size(640, 480))) {
            try {
                unbindInternal(p)
                val res = dualRes(size, AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                fun ic() = ImageCapture.Builder().setResolutionSelector(res).setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setJpegQuality(95).setTargetRotation(cfg.targetRotation).build()
                val mainPreview = Preview.Builder().setResolutionSelector(res).build().also { it.surfaceProvider = cfg.preview ?: headlessSurface() }
                val pipPreview = Preview.Builder().setResolutionSelector(res).build().also { it.surfaceProvider = cfg.pipPreview ?: headlessSurface() }
                val ic1 = ic(); val ic2 = ic()
                val (first, second) = if (cfg.front) front to back else back to front
                val cc = p.bindToLifecycle(listOf(
                    ConcurrentCamera.SingleCameraConfig(first, UseCaseGroup.Builder().addUseCase(mainPreview).addUseCase(ic1).build(), owner),
                    ConcurrentCamera.SingleCameraConfig(second, UseCaseGroup.Builder().addUseCase(pipPreview).addUseCase(ic2).build(), owner),
                ))
                concurrent = cc
                bound = listOf(mainPreview, pipPreview, ic1, ic2)
                val cam = cc.cameras.first()
                camera = cam; imageCapture = ic1; imageCapture2 = ic2; videoCapture = null
                dualLowered = "${size.width * size.height / 1_000_000.0}".take(3) + " MP"
                return finishBind(cam, photoInVideo = false, dual = true)
            } catch (e: Exception) { last = e; Log.w(TAG, "Dual photo at $size didn't start", e) }
        }
        throw last ?: IllegalStateException("Dual photo")
    }

    private fun dualRes(max: android.util.Size, ratio: AspectRatioStrategy) = ResolutionSelector.Builder().setAspectRatioStrategy(ratio)
        .setResolutionStrategy(ResolutionStrategy(max, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build()

    /** Both photos from a dual-photo press, joined into one (the second camera as a rounded inset, top right). */
    private fun takeDualPhoto(ic1: ImageCapture, ic2: ImageCapture, tmp: File, saveTo: SaveTo, folderUri: String, stripDevice: Boolean,
                              frame: String?, keepPlain: Boolean, done: (Saved?) -> Unit) {
        val tmp2 = File(tmp.parentFile, tmp.nameWithoutExtension + "-2.jpg")
        val left = java.util.concurrent.atomic.AtomicInteger(2)
        val failed = java.util.concurrent.atomic.AtomicBoolean(false)
        fun finishBoth() {
            if (left.decrementAndGet() != 0) return
            ended() // both cameras are done
            if (failed.get()) { tmp.delete(); tmp2.delete(); main.execute { done(null) }; return }
            val saved = runCatching {
                DualPhoto.join(tmp, tmp2)
                tmp2.delete()
                Media.finishPhoto(tmp, stripDevice, 1f, lowRam)
                val now = System.currentTimeMillis()
                val name = Media.name(video = false, now = now)
                if (frame != null) applyFrame(tmp, name, frame, keepPlain, saveTo, folderUri)
                val dest = Media.create(app, saveTo, folderUri, name, video = false) ?: Media.create(app, SaveTo.GALLERY, "", name, video = false)!!
                try { Media.copyInto(app, tmp, dest); Media.publish(app, dest) } catch (e: Exception) { Media.discard(app, dest); throw e }
                Saved(dest, video = false, time = now)
            }.onFailure { Log.w(TAG, "Saving the dual photo failed", it); tmp.delete(); tmp2.delete() }.getOrNull()
            main.execute { done(saved) }
        }
        began()
        val cb = { _: Int -> object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) { io.execute { finishBoth() } }
            override fun onError(e: ImageCaptureException) { Diag.log(app, "photo: dual half failed (error ${e.imageCaptureError})", e); failed.set(true); io.execute { finishBoth() } }
        } }
        ic1.takePicture(ImageCapture.OutputFileOptions.Builder(tmp).build(), main, cb(1))
        ic2.takePicture(ImageCapture.OutputFileOptions.Builder(tmp2).build(), main, cb(2))
    }

    /** A preview surface nobody looks at, for dual camera without a visible preview. Frames are dropped at once. */
    private fun headlessSurface() = Preview.SurfaceProvider { req ->
        val size = req.resolution
        val thread = HandlerThread("fluidcamera-headless").apply { start() }
        val reader = ImageReader.newInstance(size.width, size.height, ImageFormat.PRIVATE, 2)
        reader.setOnImageAvailableListener({ r -> r.acquireLatestImage()?.close() }, Handler(thread.looper))
        headless = reader
        req.provideSurface(reader.surface, main) { reader.close(); thread.quitSafely() }
    }

    private fun videoCaptureFor(cfg: RigConfig): VideoCapture<Recorder> {
        val q = when (cfg.quality) { VideoQuality.UHD -> Quality.UHD; VideoQuality.FHD -> Quality.FHD; VideoQuality.HD -> Quality.HD; VideoQuality.SD -> Quality.SD }
        val recorder = Recorder.Builder()
            .setQualitySelector(QualitySelector.from(q, FallbackStrategy.lowerQualityOrHigherThan(q)))
            .build()
        return VideoCapture.Builder(recorder).setTargetRotation(cfg.targetRotation).build()
    }

    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    private fun finishBind(cam: Camera, photoInVideo: Boolean, dual: Boolean): RigInfo {
        val zs = cam.cameraInfo.zoomState.value
        val levels = runCatching { if (cam.cameraInfo.isTorchStrengthSupported) cam.cameraInfo.maxTorchStrengthLevel else 0 }.getOrDefault(0)
        info = RigInfo(
            minZoom = zs?.minZoomRatio ?: 1f,
            maxZoom = zs?.maxZoomRatio ?: 1f,
            hasFlash = cam.cameraInfo.hasFlashUnit(),
            torchLevels = levels,
            photoInVideo = photoInVideo,
            dual = dual,
            mustPlayShutterSound = runCatching { androidx.camera.core.CameraInfo.mustPlayShutterSound() }.getOrDefault(false),
        )
        extraCrop = 1f; zoom = 1f
        pro = proCaps(cam)
        if (!config.pro) runCatching {
            val cc = Camera2CameraControl.from(cam.cameraControl)
            cc.clearCaptureRequestOptions()
            // Photos, handheld: auto exposure never goes slower than 1/30 s (a steady frame rate of at least ~24-30),
            // so dim rooms come out a little darker and noisier rather than smeared.
            if (!config.video && config.extension == ExtensionMode.NONE) steadyFpsRange(cam)?.let { range ->
                cc.setCaptureRequestOptions(CaptureRequestOptions.Builder()
                    .setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, range).build())
            }
        }
        return info
    }

    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    private fun proCaps(cam: Camera): ProCaps = runCatching {
        val ci = Camera2CameraInfo.from(cam.cameraInfo)
        val caps = ci.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
        val es = cam.cameraInfo.exposureState
        ProCaps(
            manualSensor = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in caps,
            iso = ci.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE),
            exposureNs = ci.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE),
            minFocus = ci.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f,
            raw = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW in caps,
            ev = if (es.isExposureCompensationSupported) es.exposureCompensationRange else android.util.Range(0, 0),
            evStep = es.exposureCompensationStep.toFloat(),
        )
    }.getOrDefault(ProCaps())

    /** The camera's frame-rate range closest to a fixed 30 fps (minimum at least 24), or null. */
    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    private fun steadyFpsRange(cam: Camera): android.util.Range<Int>? = runCatching {
        Camera2CameraInfo.from(cam.cameraInfo).getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            ?.filter { it.upper == 30 && it.lower >= 24 }?.maxByOrNull { it.lower }
    }.getOrNull()

    /** Pro mode's manual ISO, shutter, focus, white balance and exposure. */
    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    fun applyManual(m: Manual) {
        val cam = camera ?: return
        val b = CaptureRequestOptions.Builder()
        if (pro.manualSensor && (m.iso != null || m.shutterNs != null)) {
            val iso = (m.iso ?: 200).let { v -> pro.iso?.let { v.coerceIn(it.lower, it.upper) } ?: v }
            val t = (m.shutterNs ?: 16_666_667L).let { v -> pro.exposureNs?.let { v.coerceIn(it.lower, it.upper) } ?: v }
            b.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            b.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso)
            b.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, t)
            b.setCaptureRequestOption(CaptureRequest.SENSOR_FRAME_DURATION, maxOf(t, 33_333_333L))
        }
        if (m.focus != null && pro.minFocus > 0f) {
            b.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            b.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, m.focus.coerceIn(0f, pro.minFocus))
        }
        b.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, m.awb)
        runCatching { Camera2CameraControl.from(cam.cameraControl).setCaptureRequestOptions(b.build()) }
        if (pro.ev.upper > pro.ev.lower) runCatching { cam.cameraControl.setExposureCompensationIndex(m.ev.coerceIn(pro.ev.lower, pro.ev.upper)) }
    }

    private fun unbindInternal(p: ProcessCameraProvider) {
        // Dual camera mode has to end with unbindAll; otherwise unbind just ours, so background capture keeps running.
        if (concurrent != null) p.unbindAll()
        else if (session != null) runCatching { p.unbind(session!!) }.onFailure { p.unbind(*bound.toTypedArray()) }
        else if (bound.isNotEmpty()) p.unbind(*bound.toTypedArray())
        session = null; slowMoOn = false; rawOn = false
        zoomGen++ // drop any zoom still queued for the camera that's going away
        bound = emptyList()
        camera = null; concurrent = null; imageCapture = null; imageCapture2 = null; videoCapture = null
        headless = null; dualLowered = null
    }

    fun unbind() {
        stopVideo()
        provider?.let { unbindInternal(it) }
    }

    /** Sets the zoom; returns the clamped value. Past the camera's maximum the rest is a centre crop (photos only). */
    /**
     * Sets the zoom; returns the clamped value. [gesture]: from a pinch or the dial, where many events arrive per
     * frame, so the camera gets at most one request per display frame. Everything else (rebinds, the background
     * service with the screen off, buttons) sets it at once.
     */
    fun setZoom(z: Float, gesture: Boolean = false): Float {
        val cam = camera ?: return z
        val max = Zoom.dialMax(info.maxZoom, config.video)
        val v = z.coerceIn(info.minZoom, max)
        val (camZ, crop) = Zoom.split(v, info.maxZoom)
        if (!gesture) { zoomGen++; cam.cameraControl.setZoomRatio(camZ) } // a direct zoom cancels a queued gesture one
        else {
            // The value and its generation are stored together, so the newest pinch step in a frame is applied even
            // if a direct zoom or a rebind happened earlier in that frame.
            pendingZoom = camZ; pendingGen = zoomGen
            if (!zoomPosted) {
                zoomPosted = true
                android.view.Choreographer.getInstance().postFrameCallback {
                    zoomPosted = false
                    // Only for the camera it was meant for: a lens switch, rebind or direct zoom since then drops it.
                    if (pendingGen == zoomGen) camera?.cameraControl?.setZoomRatio(pendingZoom)
                }
            }
        }
        extraCrop = crop; zoom = v
        return v
    }
    private var pendingZoom = 1f
    private var zoomPosted = false
    private var zoomGen = 0
    private var pendingGen = -1

    /** Waits (up to 3 s) until the camera is open, so the first capture doesn't race the camera starting. */
    suspend fun awaitOpen() {
        val until = System.currentTimeMillis() + 3000
        while (System.currentTimeMillis() < until) {
            if (camera?.cameraInfo?.cameraState?.value?.type == androidx.camera.core.CameraState.Type.OPEN) return
            kotlinx.coroutines.delay(30)
        }
    }

    fun setTorch(on: Boolean, level: Int = 0) {
        val cam = camera ?: return
        cam.cameraControl.enableTorch(on)
        if (on && level > 0 && info.torchLevels > 0) runCatching { cam.cameraControl.setTorchStrengthLevel(level.coerceIn(1, info.torchLevels)) }
    }

    fun setFlash(mode: Int) { imageCapture?.flashMode = mode }

    fun setRotation(rot: Int) {
        imageCapture?.targetRotation = rot
        if (recording == null) videoCapture?.targetRotation = rot
    }

    fun focus(point: MeteringPoint) {
        camera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
    }

    val canTakePhoto get() = imageCapture != null

    /**
     * Takes a photo, cleans it (location, device details, zoom crop) and saves it to [saveTo].
     * [done] runs on the main thread with the result, or null if it failed.
     */
    fun takePhoto(saveTo: SaveTo, folderUri: String, stripDevice: Boolean, enhance: Enhance.Options? = null, keepOriginal: Boolean = false,
                  frame: String? = null, keepPlain: Boolean = true, done: (Saved?) -> Unit) {
        val ic = imageCapture ?: return done(null)
        val crop = extraCrop
        val tmp = File(cache ?: app.cacheDir, "capture-${System.nanoTime()}.jpg")
        if (rawOn) { takeRawPair(ic, tmp, saveTo, folderUri, stripDevice, crop, done); return }
        imageCapture2?.let { ic2 -> takeDualPhoto(ic, ic2, tmp, saveTo, folderUri, stripDevice, frame, keepPlain, done); return }
        began()
        ic.takePicture(ImageCapture.OutputFileOptions.Builder(tmp).build(), io, object : ImageCapture.OnImageSavedCallback {
            override fun onCaptureProcessProgressed(progress: Int) { main.execute { onProgress?.invoke(progress) } }
            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                // The camera is done with it; the rest (clean-up, enhancement, saving) doesn't need the camera.
                ended()
                val saved = runCatching {
                    // What the camera actually delivered, for the diagnostics (size, turn, any zoom crop).
                    runCatching {
                        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        android.graphics.BitmapFactory.decodeFile(tmp.path, o)
                        Diag.log(app, "photo: ${o.outWidth}x${o.outHeight}, turned ${androidx.exifinterface.media.ExifInterface(tmp).rotationDegrees}°, ratio ${config.ratio}, crop rect ${ic.resolutionInfo?.cropRect}, zoom crop ${"%.2f".format(crop)}")
                    }
                    Media.finishPhoto(tmp, stripDevice, crop, lowRam)
                    val now = System.currentTimeMillis()
                    val name = Media.name(video = false, now = now)
                    // Enhancement happens here, on the save thread after the shot, so the shutter is never kept waiting.
                    if (enhance != null) {
                        if (keepOriginal) runCatching {
                            val orig = File(tmp.parentFile, tmp.nameWithoutExtension + "-orig.jpg")
                            tmp.copyTo(orig, overwrite = true)
                            val oName = name.replace(".jpg", "_original.jpg")
                            val od = Media.create(app, saveTo, folderUri, oName, video = false) ?: Media.create(app, SaveTo.GALLERY, "", oName, video = false)!!
                            try { Media.copyInto(app, orig, od); Media.publish(app, od) } catch (e: Exception) { Media.discard(app, od); orig.delete() }
                        }
                        Enhance.apply(tmp, enhance, lowRam)
                    }
                    if (frame != null) applyFrame(tmp, name, frame, keepPlain, saveTo, folderUri)
                    val dest = Media.create(app, saveTo, folderUri, name, video = false)
                        ?: Media.create(app, SaveTo.GALLERY, "", name, video = false)!!
                    try { Media.copyInto(app, tmp, dest); Media.publish(app, dest) } catch (e: Exception) { Media.discard(app, dest); throw e }
                    Saved(dest, video = false, time = now)
                }.onFailure { Diag.log(app, "photo: saving failed", it); tmp.delete() }.getOrNull()
                main.execute { done(saved) }
            }
            override fun onError(e: ImageCaptureException) {
                ended()
                Diag.log(app, "photo: the camera didn't deliver it (error ${e.imageCaptureError})", e); tmp.delete(); main.execute { done(null) }
            }
        })
    }

    /**
     * Photos the camera is still taking. While any are in flight the camera must not be unbound or rebound
     * (leaving the screen, switching mode or lens), or the photo is lost; see [awaitCaptures].
     */
    @Volatile var inFlight = 0; private set
    /** Night/HDR/Portrait processing progress (0-100) for the "Hold still" bar, or -1. */
    var onProgress: ((Int) -> Unit)? = null
    private fun began() { synchronized(this) { inFlight++ } }
    private fun ended() { synchronized(this) { if (inFlight > 0) inFlight-- }; main.execute { onProgress?.invoke(-1) } }

    /** Waits (up to [timeoutMs]) until no photo is still being taken. */
    suspend fun awaitCaptures(timeoutMs: Long = 8000) {
        val until = android.os.SystemClock.elapsedRealtime() + timeoutMs
        while (inFlight > 0 && android.os.SystemClock.elapsedRealtime() < until) kotlinx.coroutines.delay(50)
    }

    /** A full-resolution photo to [out] only (no clean-up or saving): Document mode works from this. */
    fun capturePlain(out: File, done: (Boolean) -> Unit) {
        val ic = imageCapture ?: return done(false)
        began()
        ic.takePicture(ImageCapture.OutputFileOptions.Builder(out).build(), io, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) { ended(); main.execute { done(true) } }
            override fun onError(e: ImageCaptureException) { ended(); Diag.log(app, "document: shot failed (error ${e.imageCaptureError})", e); out.delete(); main.execute { done(false) } }
        })
    }

    /** Draws the photo frame into [tmp]; first saves the photo without it as "<name>_noframe.jpg" if [keepPlain]. */
    private fun applyFrame(tmp: File, name: String, frame: String, keepPlain: Boolean, saveTo: SaveTo, folderUri: String) {
        if (keepPlain) runCatching {
            val plain = File(tmp.parentFile, tmp.nameWithoutExtension + "-plain.jpg")
            tmp.copyTo(plain, overwrite = true)
            val pName = name.replace(".jpg", "_noframe.jpg")
            val d = Media.create(app, saveTo, folderUri, pName, video = false) ?: Media.create(app, SaveTo.GALLERY, "", pName, video = false)!!
            try { Media.copyInto(app, plain, d); Media.publish(app, d) } catch (e: Exception) { Media.discard(app, d); plain.delete() }
        }
        runCatching { FrameArt.burn(app, tmp, frame) }.onFailure { Log.w(TAG, "Couldn't add the frame", it) }
    }

    /** RAW + JPEG: the DNG is saved as it is (beside the JPEG, same name); the JPEG gets the usual clean-up. */
    private fun takeRawPair(ic: ImageCapture, tmp: File, saveTo: SaveTo, folderUri: String, stripDevice: Boolean, crop: Float, done: (Saved?) -> Unit) {
        val rawTmp = File(tmp.parentFile, tmp.nameWithoutExtension + ".dng")
        val now = System.currentTimeMillis()
        val base = Media.name(video = false, now = now).substringBeforeLast('.')
        var left = 2
        var jpeg: Saved? = null
        fun finishOne() { left--; if (left == 0) main.execute { done(jpeg) } }
        fun store(file: File, name: String, isJpeg: Boolean) = runCatching {
            if (isJpeg) Media.finishPhoto(file, stripDevice, crop, lowRam)
            val dest = Media.create(app, saveTo, folderUri, name, video = false) ?: Media.create(app, SaveTo.GALLERY, "", name, video = false)!!
            try { Media.copyInto(app, file, dest); Media.publish(app, dest) } catch (e: Exception) { Media.discard(app, dest); throw e }
            if (isJpeg) jpeg = Saved(dest, video = false, time = now)
        }.onFailure { Log.w(TAG, "Saving ${file.extension} failed", it); file.delete() }
        began()
        var endedOnce = false
        fun endOnce() { if (!endedOnce) { endedOnce = true; ended() } }
        ic.takePicture(ImageCapture.OutputFileOptions.Builder(rawTmp).build(), ImageCapture.OutputFileOptions.Builder(tmp).build(), io,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    if (left <= 1) endOnce()
                    val isRaw = output.imageFormat == ImageFormat.RAW_SENSOR
                    store(if (isRaw) rawTmp else tmp, base + if (isRaw) ".dng" else ".jpg", isJpeg = !isRaw)
                    finishOne()
                }
                override fun onError(e: ImageCaptureException) {
                    endOnce()
                    Diag.log(app, "photo: RAW + JPEG failed (error ${e.imageCaptureError})", e); tmp.delete(); rawTmp.delete(); left = 0; main.execute { done(null) }
                }
            })
    }

    /**
     * Starts recording to [saveTo]. [onEvent] gets CameraX's events; [done] runs once at the end with the saved
     * file, or null if nothing usable was recorded.
     */
    @SuppressLint("MissingPermission")
    fun startVideo(saveTo: SaveTo, folderUri: String, audio: Boolean, onEvent: (VideoRecordEvent) -> Unit = {}, done: (Saved?) -> Unit): Boolean {
        val vc = videoCapture ?: return false
        if (recording != null) return false
        val now = System.currentTimeMillis()
        val name = Media.name(video = true, now = now)
        val dest = Media.create(app, saveTo, folderUri, name, video = true)
            ?: Media.create(app, SaveTo.GALLERY, "", name, video = true) ?: return false
        val fd = runCatching { Media.openFd(app, dest) }.getOrNull() ?: run { Media.discard(app, dest); return false }
        recordingFd = fd
        val pending = vc.output.prepareRecording(app, FileDescriptorOutputOptions.Builder(fd).build())
            .let { if (audio) it.withAudioEnabled() else it }
        recording = pending.start(main) { e ->
            onEvent(e)
            if (e is VideoRecordEvent.Finalize) {
                recording = null
                runCatching { fd.close() }
                if (recordingFd === fd) recordingFd = null
                val ok = !e.hasError() || e.error == VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE ||
                    e.error == VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE || e.error == VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED ||
                    e.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED
                if (ok && e.recordingStats.numBytesRecorded > 0) { Media.publish(app, dest); done(Saved(dest, video = true, time = now)) }
                else { Log.w(TAG, "Video failed: ${e.error}", e.cause); Media.discard(app, dest); done(null) }
            }
        }
        return true
    }

    fun stopVideo() { recording?.stop() }

    fun close() {
        unbind()
        io.shutdown(); analysisExecutor.shutdown()
    }

    companion object { const val TAG = "FluidCamera" }
}

/** A URI that opens in other apps (files in FluidCamera's private folder go through its FileProvider). */
fun shareableUri(context: Context, uri: Uri): Uri =
    if (uri.scheme == "file") androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", File(uri.path!!)) else uri
