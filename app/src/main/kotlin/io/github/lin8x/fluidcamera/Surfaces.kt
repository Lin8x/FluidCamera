package io.github.lin8x.fluidcamera

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat

/** Keeps the home screen widget and the quick settings tiles in step with background capture. */
object Surfaces {
    fun refresh(context: Context) {
        CaptureWidget.updateAll(context)
        runCatching {
            TileService.requestListeningState(context, ComponentName(context, BgVideoTile::class.java))
            TileService.requestListeningState(context, ComponentName(context, BgPhotoTile::class.java))
        }
    }

    /** Short labels for the widget's quick controls and the camera screen's background pills. */
    fun cameraLabel(context: Context, d: BgDefaults): String = when (d.camera) {
        BgCamera.AUDIO_ONLY -> context.getString(R.string.audio_only)
        BgCamera.FRONT -> context.getString(R.string.front_zoom, Zoom.label(d.zoom))
        BgCamera.REAR -> context.getString(R.string.rear_zoom, Zoom.label(d.zoom))
    }
    fun qualityLabel(context: Context, q: VideoQuality): String = context.getString(when (q) {
        VideoQuality.UHD -> R.string.q_uhd; VideoQuality.FHD -> R.string.q_fhd; VideoQuality.HD -> R.string.q_hd; VideoQuality.SD -> R.string.q_sd })
    fun micLabel(context: Context, on: Boolean) = context.getString(if (on) R.string.mic_on else R.string.mic_off)
    fun overlayLabel(context: Context, o: Overlay) = context.getString(when (o) {
        Overlay.OFF -> R.string.preview_off; Overlay.TINY, Overlay.SMALL -> R.string.preview_on })
    fun lightLabel(context: Context, l: Light) = context.getString(when (l) {
        Light.OFF -> R.string.no_light; Light.FLASH -> R.string.light_flash; Light.TORCH -> R.string.light_torch })
    fun intervalLabel(context: Context, s: Int) =
        if (s <= 0) context.getString(R.string.interval_volume) else context.getString(R.string.interval_every_s, s)

    /** The camera and zoom choices the widget cycles through. */
    fun cameraChoices(context: Context, kind: BgKind): List<Pair<BgCamera, Float>> {
        val p = Prefs.get(context)
        val list = mutableListOf<Pair<BgCamera, Float>>(BgCamera.REAR to 1f)
        if (p.rearMinZoom < 0.95f) list += BgCamera.REAR to ((p.rearMinZoom * 10).toInt() / 10f)
        list += BgCamera.REAR to 2f
        list += BgCamera.REAR to 5f
        if (p.hasFront) list += BgCamera.FRONT to 1f
        if (kind == BgKind.VIDEO) list += BgCamera.AUDIO_ONLY to 1f
        return list
    }

    fun <T> next(list: List<T>, cur: T): T = list[(list.indexOf(cur) + 1).mod(list.size)]

    fun needsPermission(context: Context, kind: BgKind): Boolean {
        val d = Prefs.get(context).bg(kind)
        fun no(p: String) = ContextCompat.checkSelfPermission(context, p) != PackageManager.PERMISSION_GRANTED
        return (d.usesCamera && no(Manifest.permission.CAMERA)) || (kind == BgKind.VIDEO && (d.mic || !d.usesCamera) && no(Manifest.permission.RECORD_AUDIO))
    }

    fun startIntent(context: Context, kind: BgKind) =
        Intent(context, StartActivity::class.java).setAction("start.${kind.name}").putExtra(BackgroundCaptureService.EXTRA_KIND, kind.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
}

/**
 * A see-through screen that starts background capture and closes at once. Android lets an app start the camera
 * in a foreground service only while one of its screens is visible, so the widget and tiles go through here.
 */
class StartActivity : Activity() {
    private var acted = false
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    /**
     * The start happens once this see-through screen is really showing (onResume), and the screen stays until the
     * capture is running (or 2.5 s pass). Before, it closed itself in onCreate, before Android counted it as
     * visible, so Android refused the camera and the capture stopped about a second after it started.
     */
    override fun onResume() {
        super.onResume()
        if (acted) return
        acted = true
        val kind = runCatching { BgKind.valueOf(intent.getStringExtra(BackgroundCaptureService.EXTRA_KIND) ?: "") }.getOrDefault(BgKind.VIDEO)
        Diag.log(this, "start screen: $kind tapped (running: ${BgState.status.value?.kind}, needs permission: ${Surfaces.needsPermission(this, kind)})")
        when {
            BgState.status.value?.kind == kind -> { BackgroundCaptureService.send(this, BackgroundCaptureService.ACTION_STOP); close() }
            BgState.running -> close()
            Surfaces.needsPermission(this, kind) -> { startActivity(Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_ASK_BG, kind.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); close() }
            else -> {
                BackgroundCaptureService.start(this, kind)
                // Stay visible until the capture is running and has had a moment to open the camera (max 2.5 s).
                val started = android.os.SystemClock.elapsedRealtime()
                fun check() {
                    val t = android.os.SystemClock.elapsedRealtime() - started
                    if ((BgState.running && t >= 700) || t >= 2500) close() else handler.postDelayed(::check, 100)
                }
                handler.postDelayed(::check, 100)
            }
        }
    }

    private fun close() {
        handler.removeCallbacksAndMessages(null)
        if (!isFinishing) { finish(); @Suppress("DEPRECATION") overridePendingTransition(0, 0) }
    }
}

/** Home screen widget: a Video row and a Photo row, each with start/stop and three quick controls. */
class CaptureWidget : AppWidgetProvider() {
    // Every way Android can (re)show the widget gets the buttons wired up, not just onUpdate.
    override fun onEnabled(context: Context) { Diag.log(context, "widget: enabled"); updateAll(context) }
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle) { updateAll(context) }
    override fun onRestored(context: Context, oldIds: IntArray, newIds: IntArray) { updateAll(context) }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        Diag.log(context, "widget: update for ${ids.size} widget(s)")
        val views = build(context)
        ids.forEach { manager.updateAppWidget(it, views) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_CYCLE) {
            val kind = runCatching { BgKind.valueOf(intent.getStringExtra("kind") ?: "") }.getOrNull() ?: return
            val field = intent.getStringExtra("field") ?: return
            Diag.log(context, "widget: $kind $field tapped (running: ${BgState.running})")
            // Preview and light change a running capture live; camera, quality and mic need the next one.
            if (BgState.running && field !in setOf("overlay", "light")) { android.widget.Toast.makeText(context, R.string.widget_locked_running, android.widget.Toast.LENGTH_SHORT).show(); return }
            val p = Prefs.get(context)
            val d = p.bg(kind)
            val n = when (field) {
                "camera" -> {
                    val choices = Surfaces.cameraChoices(context, kind)
                    val cur = choices.indexOfFirst { it.first == d.camera && (it.first == BgCamera.AUDIO_ONLY || kotlin.math.abs(it.second - d.zoom) < 0.05f) }
                    val nx = choices[(cur + 1).mod(choices.size)]
                    d.copy(camera = nx.first, zoom = nx.second)
                }
                "quality" -> d.copy(quality = Surfaces.next(listOf(VideoQuality.FHD, VideoQuality.UHD, VideoQuality.HD), d.quality))
                "mic" -> d.copy(mic = !d.mic)
                "overlay" -> d.copy(overlay = if (d.overlay == Overlay.OFF) Overlay.TINY else Overlay.OFF)
                "light" -> d.copy(light = Surfaces.next(Light.entries, d.light))
                else -> d
            }
            p.setBg(n)
            Diag.log(context, "widget: $kind $field is now ${when (field) { "overlay" -> n.overlay; "light" -> n.light; "mic" -> n.mic; "quality" -> n.quality; else -> n.camera }}")
            updateAll(context)
            // The preview needs "Display over other apps"; ask through a visible screen if it's missing.
            if (field == "overlay" && n.overlay != Overlay.OFF && !android.provider.Settings.canDrawOverlays(context)) runCatching {
                context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            // Say what changed, so a tap never seems to do nothing.
            val said = when (field) {
                "camera" -> Surfaces.cameraLabel(context, n); "quality" -> Surfaces.qualityLabel(context, n.quality); "mic" -> Surfaces.micLabel(context, n.mic)
                "overlay" -> Surfaces.overlayLabel(context, n.overlay); "light" -> Surfaces.lightLabel(context, n.light); else -> ""
            }
            if (said.isNotEmpty()) android.widget.Toast.makeText(context, said, android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        super.onReceive(context, intent)
    }

    companion object {
        const val ACTION_CYCLE = "io.github.lin8x.fluidcamera.widget.CYCLE"

        fun updateAll(context: Context) {
            val m = AppWidgetManager.getInstance(context)
            val ids = m.getAppWidgetIds(ComponentName(context, CaptureWidget::class.java))
            if (ids.isEmpty()) return
            val views = build(context)
            ids.forEach { m.updateAppWidget(it, views) }
        }

        private fun cycle(context: Context, kind: BgKind, field: String): PendingIntent = PendingIntent.getBroadcast(context,
            (kind.name + field).hashCode(),
            Intent(context, CaptureWidget::class.java).setAction(ACTION_CYCLE).putExtra("kind", kind.name).putExtra("field", field),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        internal fun build(context: Context): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget_capture)
            val p = Prefs.get(context)
            val st = BgState.status.value
            v.setOnClickPendingIntent(R.id.w_settings, PendingIntent.getActivity(context, 3,
                Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_BG_SETTINGS, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            for (kind in BgKind.entries) {
                val d = p.bg(kind)
                val video = kind == BgKind.VIDEO
                val on = st?.kind == kind
                val start = if (video) R.id.w_video_start else R.id.w_photo_start
                val label = if (video) R.id.w_video_label else R.id.w_photo_label
                val icon = if (video) R.id.w_video_icon else R.id.w_photo_icon
                val chrono = if (video) R.id.w_video_time else R.id.w_photo_time
                val q = if (video) intArrayOf(R.id.w_video_q1, R.id.w_video_q2, R.id.w_video_q3) else intArrayOf(R.id.w_photo_q1, R.id.w_photo_q2, R.id.w_photo_q3)
                val snap = if (video) R.id.w_video_snap else R.id.w_photo_snap
                v.setOnClickPendingIntent(start, PendingIntent.getActivity(context, kind.ordinal + 10, Surfaces.startIntent(context, kind),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                v.setImageViewResource(icon, if (on) R.drawable.ic_stop else if (video) R.drawable.ic_videocam else R.drawable.ic_photo_camera)
                v.setInt(start, "setBackgroundResource", if (on) R.drawable.widget_start_on else R.drawable.widget_start)
                v.setViewVisibility(label, if (on) View.GONE else View.VISIBLE)
                v.setViewVisibility(chrono, if (on) View.VISIBLE else View.GONE)
                if (on) v.setChronometer(chrono, st!!.startedAt, null, true) else v.setChronometer(chrono, SystemClock.elapsedRealtime(), null, false)
                v.setContentDescription(start, context.getString(if (on) R.string.stop else if (video) R.string.start_bg_video else R.string.start_bg_photo))
                v.setBoolean(start, "setEnabled", st == null || on)
                val labels = if (video) listOf(Surfaces.cameraLabel(context, d), Surfaces.qualityLabel(context, d.quality), Surfaces.micLabel(context, d.mic))
                             else listOf(Surfaces.cameraLabel(context, d), Surfaces.overlayLabel(context, d.overlay), Surfaces.lightLabel(context, d.light))
                val fields = if (video) listOf("camera", "quality", "mic") else listOf("camera", "overlay", "light")
                val showSnap = on && st!!.canSnap
                for (i in 0..2) {
                    v.setViewVisibility(q[i], if (showSnap) View.GONE else View.VISIBLE)
                    v.setTextViewText(q[i], labels[i])
                    v.setBoolean(q[i], "setEnabled", st == null || fields[i] == "overlay" || fields[i] == "light")
                    v.setOnClickPendingIntent(q[i], cycle(context, kind, fields[i]))
                }
                v.setViewVisibility(snap, if (showSnap) View.VISIBLE else View.GONE)
                v.setOnClickPendingIntent(snap, BackgroundCaptureService.action(context, BackgroundCaptureService.ACTION_SNAP))
            }
            return v
        }
    }
}

abstract class BgTile(private val kind: BgKind) : TileService() {
    override fun onStartListening() {
        val t = qsTile ?: return
        val st = BgState.status.value
        t.state = when { st?.kind == kind -> Tile.STATE_ACTIVE; st != null -> Tile.STATE_UNAVAILABLE; else -> Tile.STATE_INACTIVE }
        val d = Prefs.get(this).bg(kind)
        t.subtitle = if (st?.kind == kind) getString(R.string.tile_running) else
            if (kind == BgKind.VIDEO) Surfaces.cameraLabel(this, d) + " · " + Surfaces.qualityLabel(this, d.quality)
            else Surfaces.cameraLabel(this, d) + " · " + Surfaces.intervalLabel(this, d.intervalSeconds)
        t.updateTile()
    }

    override fun onClick() {
        Diag.log(this, "tile: ${kind} tapped (running: ${BgState.status.value?.kind})")
        val st = BgState.status.value
        if (st?.kind == kind) { BackgroundCaptureService.send(this, BackgroundCaptureService.ACTION_STOP); return }
        if (st != null) return
        val intent = Surfaces.startIntent(this, kind)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, kind.ordinal + 20, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION") @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated") startActivityAndCollapse(intent)
        }
    }
}

class BgVideoTile : BgTile(BgKind.VIDEO)
class BgPhotoTile : BgTile(BgKind.PHOTO)
