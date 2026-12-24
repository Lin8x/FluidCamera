package io.github.lin8x.fluidcamera

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import androidx.camera.core.ImageCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What a running background capture is doing, for the camera screen, widget and tiles. */
data class BgStatus(
    val kind: BgKind,
    val startedAt: Long, // SystemClock.elapsedRealtime()
    val bytes: Long = 0,
    val photos: Int = 0,
    val files: Int = 0,
    val canSnap: Boolean = false,
    val audioOnly: Boolean = false,
)

object BgState {
    internal val mutable = MutableStateFlow<BgStatus?>(null)
    val status: StateFlow<BgStatus?> = mutable
    val running get() = mutable.value != null
}

/**
 * Background video and Background photo: a camera/microphone foreground service that keeps capturing with
 * the screen off or the app closed. Android's notification and camera/microphone dot always show.
 */
class BackgroundCaptureService : LifecycleService() {
    private lateinit var prefs: Prefs
    private var rig: CameraRig? = null
    private var defaults: BgDefaults? = null
    private var overlay: FloatingPreview? = null
    private var session: MediaSession? = null
    private var audio: MediaRecorder? = null
    private var audioUri: Uri? = null
    private var audioFd: android.os.ParcelFileDescriptor? = null
    private var jobs = mutableListOf<Job>()
    private var stopping = false
    private var segmentStart = 0L
    private var segmentBytes = 0L
    private var savedBytes = 0L
    private val segments = ArrayDeque<Saved>()
    private var failures = 0
    private var warnedStorage = false

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs.get(this)
        channel(this)
    }

    override fun onBind(intent: Intent): IBinder? { super.onBind(intent); return null }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START -> {
                val kind = runCatching { BgKind.valueOf(intent.getStringExtra(EXTRA_KIND) ?: "") }.getOrNull() ?: BgKind.VIDEO
                Diag.log(this, "service: start $kind (already running: ${BgState.running})")
                if (BgState.running) return START_NOT_STICKY
                begin(kind)
            }
            ACTION_STOP -> { Diag.log(this, "service: stop pressed"); finish(null) }
            ACTION_SNAP -> { Diag.log(this, "service: take photo"); snap() }
            else -> if (!BgState.running) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun begin(kind: BgKind) {
        val d = prefs.bg(kind)
        defaults = d
        val needCam = d.usesCamera
        val needMic = kind == BgKind.VIDEO && (d.mic || !d.usesCamera)
        if ((needCam && !granted(Manifest.permission.CAMERA)) || (needMic && !granted(Manifest.permission.RECORD_AUDIO))) {
            // Can't start without permission: open the app so the user can allow it.
            startForegroundCompat(kind, 0)
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(MainActivity.EXTRA_ASK_BG, kind.name))
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf(); return
        }
        var types = 0
        if (needCam) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        if (needMic) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        try {
            startForegroundCompat(kind, types)
            Diag.log(this, "service: foreground ok (camera=$needCam mic=$needMic, saveTo=${d.saveTo}, quality=${d.quality}, split=${d.splitMinutes}m, stopAfter=${d.stopAfterMinutes}m, battery<${d.stopBatteryPercent}%, free<${d.stopFreeMb}MB)")
        } catch (e: Exception) {
            // Android refuses to start the camera from the background without a visible window.
            Diag.log(this, "service: Android refused to start the foreground service", e)
            android.widget.Toast.makeText(this, R.string.bg_start_failed, android.widget.Toast.LENGTH_LONG).show()
            BgState.mutable.value = null; Surfaces.refresh(this)
            stopSelf(); return
        }
        val now = SystemClock.elapsedRealtime()
        BgState.mutable.value = BgStatus(kind, now, canSnap = kind == BgKind.PHOTO || d.usesCamera, audioOnly = !d.usesCamera)
        Surfaces.refresh(this)
        feedback(start = true)
        lifecycleScope.launch {
            try {
                if (!d.usesCamera) startAudioOnly(d) else startCamera(d)
                watchLimits(d)
                volumeKeys()
            } catch (e: Exception) {
                Diag.log(this@BackgroundCaptureService, "service: camera/recording failed to start", e)
                finish(getString(R.string.bg_why_camera, e.message ?: e.javaClass.simpleName))
            }
        }
    }

    private fun startForegroundCompat(kind: BgKind, types: Int) {
        ServiceCompat.startForeground(this, NOTE_ID, notification(kind), types)
    }

    private suspend fun startCamera(d: BgDefaults) {
        // A service's lifecycle reaches STARTED a moment after onStartCommand; CameraX only runs once it has.
        withStarted { }
        val r = CameraRig(this).also { rig = it }
        val wantOverlay = d.overlay != Overlay.OFF && Settings.canDrawOverlays(this)
        if (wantOverlay) overlay = FloatingPreview(this, d.overlay, d.kind == BgKind.VIDEO).also { it.show() }
        val info = r.bind(this, RigConfig(
            front = d.front,
            photo = true,
            video = d.kind == BgKind.VIDEO,
            preview = overlay?.surfaceProvider,
            quality = d.quality,
            dual = d.dual,
            fastShutter = !d.highResPhotos,
        ))
        r.awaitOpen()
        r.setZoom(d.zoom)
        when (d.light) {
            Light.TORCH -> r.setTorch(true, d.torchLevel)
            Light.FLASH -> r.setFlash(ImageCapture.FLASH_MODE_ON)
            Light.OFF -> r.setFlash(ImageCapture.FLASH_MODE_OFF)
        }
        BgState.mutable.value = BgState.mutable.value?.copy(canSnap = r.canTakePhoto)
        // Light and zoom changes apply to the running capture straight away; the rest apply to the next one.
        jobs += lifecycleScope.launch {
            prefs.changes.collect { key ->
                if (!key.startsWith("bg.${d.kind.name}.")) return@collect
                val n = prefs.bg(d.kind)
                when (key.substringAfterLast('.')) {
                    "zoom" -> r.setZoom(n.zoom)
                    "overlay" -> {
                        if (overlay != null) overlay?.setVisible(n.overlay != Overlay.OFF)
                        else if (n.overlay != Overlay.OFF) Diag.log(this@BackgroundCaptureService, "preview: turned on mid-capture; shows from the next capture")
                    }
                    "light", "torchLevel" -> when (n.light) {
                        Light.TORCH -> { r.setFlash(ImageCapture.FLASH_MODE_OFF); r.setTorch(true, n.torchLevel) }
                        Light.FLASH -> { r.setTorch(false); r.setFlash(ImageCapture.FLASH_MODE_ON) }
                        Light.OFF -> { r.setTorch(false); r.setFlash(ImageCapture.FLASH_MODE_OFF) }
                    }
                }
            }
        }
        if (d.kind == BgKind.VIDEO) startSegment(d)
        else {
            snap()
            if (d.intervalSeconds > 0) jobs += lifecycleScope.launch {
                while (isActive) { delay(d.intervalSeconds * 1000L); snap() }
            }
        }
        Diag.log(this, "service: ${d.kind} running (dual=${info.dual}, photos=${r.canTakePhoto})")
    }

    /** Records one file; with split files or loop recording, starts the next when this one ends. */
    private fun startSegment(d: BgDefaults) {
        val r = rig ?: return
        segmentStart = SystemClock.elapsedRealtime(); segmentBytes = 0
        val ok = r.startVideo(d.saveTo, prefs.bgFolderUri, audio = d.mic && granted(Manifest.permission.RECORD_AUDIO),
            onEvent = { e ->
                if (e is VideoRecordEvent.Start) Diag.log(this, "video: recording started")
                if (e is VideoRecordEvent.Finalize) Diag.log(this, "video: file finished, error=${e.error} bytes=${e.recordingStats.numBytesRecorded}", e.cause)
                if (e is VideoRecordEvent.Status) {
                    segmentBytes = e.recordingStats.numBytesRecorded
                    BgState.mutable.value = BgState.mutable.value?.copy(bytes = savedBytes + segmentBytes)
                }
            },
            done = { saved ->
                savedBytes += segmentBytes; segmentBytes = 0
                if (saved != null) { failures = 0; segments.addLast(saved); trimLoop(d); bump(files = 1) } else failures++
                when {
                    stopping -> shutDown()
                    failures >= 2 -> finish(getString(R.string.bg_why_video))
                    BgState.running -> startSegment(d)
                }
            })
        if (!ok) { Diag.log(this, "video: couldn't start a recording (no camera video output, or no place to save)"); finish(getString(R.string.bg_why_video)); return }
        val split = when { d.splitMinutes > 0 -> d.splitMinutes; d.loopMinutes > 0 -> 5; else -> 0 }
        if (split > 0) jobs += lifecycleScope.launch {
            delay(split * 60_000L)
            if (!stopping) r.stopVideo() // done{} starts the next file
        }
    }

    /** Loop recording: keeps only the newest files that fit in the loop length. */
    private fun trimLoop(d: BgDefaults) {
        if (d.loopMinutes <= 0) return
        val split = if (d.splitMinutes > 0) d.splitMinutes else 5
        val keep = (d.loopMinutes + split - 1) / split
        while (segments.size > keep) Media.discard(this, segments.removeFirst().uri)
    }

    private fun bump(photos: Int = 0, files: Int = 0) {
        BgState.mutable.value = BgState.mutable.value?.let { it.copy(photos = it.photos + photos, files = it.files + files) }
        val st = BgState.mutable.value ?: return
        getSystemService(NotificationManager::class.java).notify(NOTE_ID, notification(st.kind))
    }

    /** Takes a photo now: every N seconds in Background photo, or on volume up / the notification button. */
    private fun snap() {
        val r = rig ?: return
        val d = defaults ?: return
        if (!r.canTakePhoto) return
        r.takePhoto(d.saveTo, prefs.bgFolderUri, prefs.stripDevice) { saved -> if (saved != null) bump(photos = 1) }
    }

    @SuppressLint("MissingPermission")
    private fun startAudioOnly(d: BgDefaults) {
        val name = Media.name(video = false, audio = true)
        val uri = Media.create(this, d.saveTo, prefs.bgFolderUri, name, video = false, audio = true)
            ?: Media.create(this, SaveTo.PRIVATE, "", name, video = false, audio = true)!!
        val fd = Media.openFd(this, uri) ?: error("Can't open $uri")
        audioUri = uri; audioFd = fd
        audio = (if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()).apply {
            setAudioSource(MediaRecorder.AudioSource.CAMCORDER)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioEncodingBitRate(128_000)
            setAudioSamplingRate(44_100)
            setOutputFile(fd.fileDescriptor)
            prepare(); start()
        }
    }

    /** Stops by itself after the set time, on low battery or when storage runs low. */
    /**
     * The stop conditions, checked every 15 s: time limit, low battery (not charging) and low free space where it
     * saves. A reading that fails or looks wrong never stops a recording, and every decision is in the diagnostics.
     */
    private fun watchLimits(d: BgDefaults) {
        jobs += lifecycleScope.launch {
            val bm = getSystemService(BatteryManager::class.java)
            var logged = false
            while (isActive) {
                delay(15_000)
                val st = BgState.mutable.value ?: break
                val mins = (SystemClock.elapsedRealtime() - st.startedAt) / 60_000
                val battery = runCatching { bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) }.getOrDefault(-1)
                val charging = runCatching { bm.isCharging }.getOrDefault(true)
                // Free space is a disk query (a worker-thread call), so it runs off the main thread.
                val free = withContext(Dispatchers.IO) { Media.freeBytes(this@BackgroundCaptureService, d.saveTo) }
                val freeOk = free <= 0L || free == Long.MAX_VALUE // unknown: don't act on it
                if (!logged) { logged = true; Diag.log(this@BackgroundCaptureService, "limits: battery=$battery% charging=$charging free=${free / 1_000_000}MB (stop at ${d.stopBatteryPercent}% / ${d.stopFreeMb}MB / ${d.stopAfterMinutes}min)") }
                val reason = when {
                    d.stopAfterMinutes > 0 && mins >= d.stopAfterMinutes -> getString(R.string.bg_why_time, d.stopAfterMinutes)
                    d.stopBatteryPercent > 0 && battery in 1..d.stopBatteryPercent && !charging -> getString(R.string.bg_why_battery, battery)
                    // Storage: a warning at your limit, and a real stop only near empty (100 MB), so a nearly full phone
                    // still records for as long as it can.
                    !freeOk && free < HARD_FLOOR -> getString(R.string.bg_why_storage_floor, free / 1_000_000L)
                    else -> null
                }
                if (reason == null && d.stopFreeMb > 0 && !freeOk && free < d.stopFreeMb * 1_000_000L && !warnedStorage) {
                    warnedStorage = true
                    Diag.log(this@BackgroundCaptureService, "limits: storage warning at ${free / 1_000_000}MB")
                    runCatching {
                        val txt = getString(R.string.bg_storage_warning, free / 1_000_000L)
                        getSystemService(NotificationManager::class.java).notify(NOTE_ID + 2, androidx.core.app.NotificationCompat.Builder(this@BackgroundCaptureService, CHANNEL)
                            .setSmallIcon(R.drawable.ic_stat_capture).setContentTitle(getString(R.string.bg_storage_warning_title)).setContentText(txt)
                            .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(txt)).setAutoCancel(true).build())
                    }
                }
                if (reason != null) { Diag.log(this@BackgroundCaptureService, "limits: stop — $reason"); finish(reason); break }
            }
        }
    }

    /** Volume up takes a photo while background capture runs, also with the screen off on most phones. */
    private fun volumeKeys() {
        val d = defaults ?: return
        if (!d.usesCamera) return
        session = MediaSession(this, "FluidCamera background").apply {
            setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
            setPlaybackToRemote(object : VolumeProvider(VOLUME_CONTROL_RELATIVE, 100, 50) {
                override fun onAdjustVolume(direction: Int) { if (direction > 0) snap() }
            })
            isActive = true
        }
    }

    /** Stops; [why] (shown as a notification and logged) is null when you stopped it yourself. */
    private fun finish(why: String?) {
        if (stopping) return
        stopping = true
        Diag.log(this, "service: stopping (${why ?: "by you"})")
        if (why != null) runCatching {
            val n = androidx.core.app.NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_stat_capture)
                .setContentTitle(getString(R.string.bg_stopped_title)).setContentText(why)
                .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(why)).setAutoCancel(true).build()
            getSystemService(NotificationManager::class.java).notify(NOTE_ID + 1, n)
        }
        jobs.forEach { it.cancel() }; jobs.clear()
        session?.release(); session = null
        audio?.let { a ->
            runCatching { a.stop() }; a.release(); audio = null
            runCatching { audioFd?.close() }
            audioUri?.let { Media.publish(this, it) }
        }
        val r = rig
        if (r != null && r.recordingNow) r.stopVideo() // done{} calls shutDown()
        else shutDown()
    }

    private fun shutDown() {
        rig?.setTorch(false)
        rig?.close(); rig = null
        overlay?.hide(); overlay = null
        feedback(start = false)
        BgState.mutable.value = null
        Surfaces.refresh(this)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        Diag.log(this, "service: destroyed (was stopping: $stopping)")
        if (!stopping) { stopping = true; jobs.forEach { it.cancel() }; session?.release(); audio?.runCatching { stop(); release() }; rig?.close(); overlay?.hide() }
        if (BgState.running) { BgState.mutable.value = null; Surfaces.refresh(this) }
        super.onDestroy()
    }

    private fun feedback(start: Boolean) {
        when (defaults?.feedback) {
            Feedback.VIBRATE -> runCatching {
                val v = if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java).defaultVibrator
                        else @Suppress("DEPRECATION") getSystemService(android.os.Vibrator::class.java)
                v.vibrate(if (start) VibrationEffect.createOneShot(80, VibrationEffect.DEFAULT_AMPLITUDE)
                          else VibrationEffect.createWaveform(longArrayOf(0, 60, 90, 60), -1))
            }
            Feedback.SOUND -> runCatching {
                val t = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)
                t.startTone(if (start) ToneGenerator.TONE_PROP_BEEP else ToneGenerator.TONE_PROP_BEEP2, 200)
                lifecycleScope.launch { delay(400); t.release() }
            }
            else -> {}
        }
    }

    private fun notification(kind: BgKind): Notification {
        val st = BgState.status.value
        val open = PendingIntent.getActivity(this, 1,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_BG, kind.name).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val title = getString(if (kind == BgKind.VIDEO) (if (st?.audioOnly == true) R.string.bg_audio else R.string.bg_video) else R.string.bg_photo)
        val text = when {
            kind == BgKind.PHOTO -> resources.getQuantityString(R.plurals.photos_taken, st?.photos ?: 0, st?.photos ?: 0)
            (st?.photos ?: 0) > 0 -> getString(R.string.bg_recording) + " · " + resources.getQuantityString(R.plurals.photos_taken, st!!.photos, st.photos)
            else -> getString(R.string.bg_recording)
        }
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_capture)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open)
            .addAction(0, getString(R.string.stop), action(this, ACTION_STOP))
        if (st != null) b.setUsesChronometer(true).setWhen(System.currentTimeMillis() - (SystemClock.elapsedRealtime() - st.startedAt))
        if (st == null || st.canSnap) b.addAction(0, getString(R.string.take_photo), action(this, ACTION_SNAP))
        return b.build()
    }

    companion object {
        const val ACTION_START = "io.github.lin8x.fluidcamera.bg.START"
        const val ACTION_STOP = "io.github.lin8x.fluidcamera.bg.STOP"
        const val ACTION_SNAP = "io.github.lin8x.fluidcamera.bg.SNAP"
        const val EXTRA_KIND = "kind"
        const val CHANNEL = "background"
        /** Recording always stops with this little space left, whatever the settings, so the phone keeps working. */
        const val HARD_FLOOR = 100_000_000L
        const val NOTE_ID = 7

        fun channel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.channel_background), NotificationManager.IMPORTANCE_LOW).apply {
                    setShowBadge(false)
                })
        }

        /** Starts from a visible screen (the app, or StartActivity for the widget and tiles). */
        fun start(context: Context, kind: BgKind) {
            ContextCompat.startForegroundService(context, Intent(context, BackgroundCaptureService::class.java).setAction(ACTION_START).putExtra(EXTRA_KIND, kind.name))
        }

        fun send(context: Context, action: String) {
            if (!BgState.running && action != ACTION_START) return
            context.startService(Intent(context, BackgroundCaptureService::class.java).setAction(action))
        }

        fun action(context: Context, action: String): PendingIntent = PendingIntent.getService(context, action.hashCode(),
            Intent(context, BackgroundCaptureService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
