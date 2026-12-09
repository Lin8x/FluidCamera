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
    val targetRotation: Int = Surface.ROTATION_0,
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
    /** Only this rig's own use cases: the camera provider is shared by the whole app (screen and background service). */
    private var bound = listOf<UseCase>()
    private var config = RigConfig()
    var info = RigInfo(); private set
    /** The part of the zoom FluidCamera does itself, by cropping (1 = none). The preview scales by it too. */
    var extraCrop = 1f; private set
    var zoom = 1f; private set
    val recordingNow get() = recording != null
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

    suspend fun extensionAvailable(mode: Int, front: Boolean): Boolean = runCatching {
        extensionsManager()?.isExtensionAvailable(selector(front), mode) == true
    }.getOrDefault(false)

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
        if (cfg.dual && cfg.video) {
            runCatching { bindDual(p, owner, cfg) }.onSuccess { return it }
                .onFailure { Log.w(TAG, "Dual camera didn't start", it) }
        }
        runCatching { return bindSingle(p, owner, cfg, photoInVideo = true) }
            .onFailure { Log.w(TAG, "Bind failed, trying without photos during video", it) }
        if (cfg.extension != ExtensionMode.NONE) {
            runCatching { return bindSingle(p, owner, cfg.copy(extension = ExtensionMode.NONE), photoInVideo = true) }
                .onFailure { Log.w(TAG, "Bind without the extension failed too", it) }
        }
        return bindSingle(p, owner, cfg, photoInVideo = false)
    }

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
            .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY).build()
        val ic = if (wantPhoto) ImageCapture.Builder()
            .setResolutionSelector(photoRes)
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setJpegQuality(95)
            .setTargetRotation(cfg.targetRotation)
            .build() else null
        ic?.let { cases += it }
        val vc = if (cfg.video) videoCaptureFor(cfg).also { cases += it } else null
        val group = UseCaseGroup.Builder().apply {
            cases.forEach { addUseCase(it) }
            // The photo crop (4:3, 16:9, 1:1); the preview is laid out at the same ratio, so what you see is what you get.
            if (!cfg.video) setViewPort(ViewPort.Builder(Rational(cfg.ratio.w, cfg.ratio.h), cfg.targetRotation).build())
        }.build()
        var sel = selector(cfg.front)
        if (cfg.extension != ExtensionMode.NONE && !cfg.video) {
            extensionsManager()?.takeIf { it.isExtensionAvailable(sel, cfg.extension) }?.let { sel = it.getExtensionEnabledCameraSelector(sel, cfg.extension) }
        }
        val cam = p.bindToLifecycle(owner, sel, group)
        camera = cam; imageCapture = ic; videoCapture = vc; bound = cases
        return finishBind(cam, photoInVideo = cfg.video && ic != null, dual = false)
    }

    private suspend fun bindDual(p: ProcessCameraProvider, owner: LifecycleOwner, cfg: RigConfig): RigInfo {
        val (back, front) = dualPair() ?: error("No camera pair")
        val preview = Preview.Builder().build()
        preview.surfaceProvider = cfg.preview ?: headlessSurface()
        val vc = videoCaptureFor(cfg)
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
        return finishBind(cam, photoInVideo = false, dual = true)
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
        return info
    }

    private fun unbindInternal(p: ProcessCameraProvider) {
        // Dual camera mode has to end with unbindAll; otherwise unbind just ours, so background capture keeps running.
        if (concurrent != null) p.unbindAll()
        else if (bound.isNotEmpty()) p.unbind(*bound.toTypedArray())
        bound = emptyList()
        camera = null; concurrent = null; imageCapture = null; videoCapture = null
        headless = null
    }

    fun unbind() {
        stopVideo()
        provider?.let { unbindInternal(it) }
    }

    /** Sets the zoom; returns the clamped value. Past the camera's maximum the rest is a centre crop (photos only). */
    fun setZoom(z: Float): Float {
        val cam = camera ?: return z
        val max = Zoom.dialMax(info.maxZoom, config.video)
        val v = z.coerceIn(info.minZoom, max)
        val (camZ, crop) = Zoom.split(v, info.maxZoom)
        cam.cameraControl.setZoomRatio(camZ)
        extraCrop = crop; zoom = v
        return v
    }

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
    fun takePhoto(saveTo: SaveTo, folderUri: String, stripDevice: Boolean, done: (Saved?) -> Unit) {
        val ic = imageCapture ?: return done(null)
        val crop = extraCrop
        val tmp = File(cache ?: app.cacheDir, "capture-${System.nanoTime()}.jpg")
        ic.takePicture(ImageCapture.OutputFileOptions.Builder(tmp).build(), io, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                val saved = runCatching {
                    Media.finishPhoto(tmp, stripDevice, crop, lowRam)
                    val now = System.currentTimeMillis()
                    val name = Media.name(video = false, now = now)
                    val dest = Media.create(app, saveTo, folderUri, name, video = false)
                        ?: Media.create(app, SaveTo.GALLERY, "", name, video = false)!!
                    try { Media.copyInto(app, tmp, dest); Media.publish(app, dest) } catch (e: Exception) { Media.discard(app, dest); throw e }
                    Saved(dest, video = false, time = now)
                }.onFailure { Log.w(TAG, "Saving the photo failed", it); tmp.delete() }.getOrNull()
                main.execute { done(saved) }
            }
            override fun onError(e: ImageCaptureException) {
                Log.w(TAG, "Photo failed", e); tmp.delete(); main.execute { done(null) }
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
        io.shutdown()
    }

    companion object { const val TAG = "FluidCamera" }
}

/** A URI that opens in other apps (files in FluidCamera's private folder go through its FileProvider). */
fun shareableUri(context: Context, uri: Uri): Uri =
    if (uri.scheme == "file") androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", File(uri.path!!)) else uri
