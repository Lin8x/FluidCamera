package io.github.lin8x.fluidcamera

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/** Where new photos and videos go. */
enum class SaveTo { PRIVATE, GALLERY, SD_CARD, FOLDER }

/** What the volume keys do on the camera screen. */
enum class VolumeAction { SHUTTER, ZOOM, VOLUME }

/** What a long press of volume down does on the camera screen. */
enum class LongPressAction { BG_VIDEO, BG_PHOTO, NOTHING }

enum class UpdateInterval { DAILY, WEEKLY, MANUAL }

/** Aspect ratios for photos. Videos are always 16:9. */
enum class Ratio(val w: Int, val h: Int) { R4_3(3, 4), R16_9(9, 16), R1_1(1, 1) }

enum class BgKind { VIDEO, PHOTO }

enum class BgCamera { REAR, FRONT, AUDIO_ONLY }

enum class Light { OFF, FLASH, TORCH }

enum class Feedback { SILENT, VIBRATE, SOUND }

enum class Overlay { OFF, TINY, SMALL }

/** Video qualities, best first. CameraX falls back to the nearest one the camera has. */
enum class VideoQuality { UHD, FHD, HD, SD }

/**
 * The saved defaults of one kind of background capture (Background video or Background photo).
 * Every field is a plain value so the widget, tiles and service can read them without the UI.
 */
data class BgDefaults(
    val kind: BgKind,
    val camera: BgCamera = BgCamera.REAR,
    val zoom: Float = 1f,
    val dual: Boolean = false,
    val quality: VideoQuality = VideoQuality.FHD,
    val highResPhotos: Boolean = true,
    val mic: Boolean = true,
    val light: Light = Light.OFF,
    val torchLevel: Int = 0,
    val saveTo: SaveTo = SaveTo.PRIVATE,
    val loopMinutes: Int = 0,
    /** New file every N minutes (0 = one file). 15 by default, so a crash or a killed app loses at most one part. */
    val splitMinutes: Int = 15,
    /** Seconds between photos; 0 = one photo per volume-up press (and the notification button). */
    val intervalSeconds: Int = 10,
    val stopAfterMinutes: Int = 0,
    /** Stop when the battery is this low and not charging (0 = never). 5 % by default: record as long as possible. */
    val stopBatteryPercent: Int = 5,
    /** Stop when only this many MB are left where it saves (0 = never). 250 MB keeps the phone usable. */
    val stopFreeMb: Int = 250,
    val feedback: Feedback = Feedback.VIBRATE,
    val overlay: Overlay = Overlay.TINY,
) {
    val usesCamera get() = camera != BgCamera.AUDIO_ONLY
    val front get() = camera == BgCamera.FRONT
}

/**
 * All settings, in one SharedPreferences file. Reads are cheap (the file is cached in memory after the
 * first read, which Application.onCreate starts off the main thread).
 */
/** Ways to open a hidden Background mode. None of them shows anything until it works. */
enum class BgOpen { TAPS, HOLD, PATTERN, WIDGET_ONLY }

class Prefs(context: Context) {
    val sp: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val app = context.applicationContext

    /**
     * Every change, as it happens, so screens, the running capture, the widget and the tiles all follow at once.
     * [changes] gets the key; [version] is a Compose state that bumps on any change (read it to recompose).
     */
    private val _changes = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 64)
    val changes: kotlinx.coroutines.flow.SharedFlow<String> = _changes
    var version by androidx.compose.runtime.mutableIntStateOf(0); private set
    // Held here: SharedPreferences only keeps a weak reference to its listeners.
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null) return@OnSharedPreferenceChangeListener
        version++
        _changes.tryEmit(key)
        if (key.startsWith("bg.") || key == "hideBg" || key == "bgName" || key == "lockBgMode") Surfaces.refresh(app)
    }
    init { sp.registerOnSharedPreferenceChangeListener(listener) }

    private inline fun <reified E : Enum<E>> enumOf(key: String, def: E): E =
        sp.getString(key, null)?.let { s -> enumValues<E>().firstOrNull { it.name == s } } ?: def

    // Privacy
    var stripDevice: Boolean
        get() = sp.getBoolean("stripDevice", true)
        set(v) = sp.edit { putBoolean("stripDevice", v) }

    // Editing: package name of the default editor, or "" to ask every time
    var editor: String
        get() = sp.getString("editor", "") ?: ""
        set(v) = sp.edit { putString("editor", v) }

    // Saving (camera screen)
    var saveTo: SaveTo
        get() = enumOf("saveTo", SaveTo.GALLERY).let { if (it == SaveTo.PRIVATE) SaveTo.GALLERY else it }
        set(v) = sp.edit { putString("saveTo", v.name) }
    var folderUri: String
        get() = sp.getString("folderUri", "") ?: ""
        set(v) = sp.edit { putString("folderUri", v) }
    var bgFolderUri: String
        get() = sp.getString("bgFolderUri", "") ?: ""
        set(v) = sp.edit { putString("bgFolderUri", v) }
    var shutterSound: Boolean
        get() = sp.getBoolean("shutterSound", true)
        set(v) = sp.edit { putBoolean("shutterSound", v) }
    var shutterKind: ShutterSound
        get() = enumOf("shutterKind", ShutterSound.CLASSIC)
        set(v) = sp.edit { putString("shutterKind", v.name) }
    /** Media volume by default, so the shutter is heard even with the phone on vibrate. */
    var soundOutput: SoundOutput
        get() = enumOf("soundOutput", SoundOutput.MEDIA)
        set(v) = sp.edit { putString("soundOutput", v.name) }
    var videoSounds: Boolean
        get() = sp.getBoolean("videoSounds", true)
        set(v) = sp.edit { putBoolean("videoSounds", v) }

    // Buttons and gestures
    var volumeKeys: VolumeAction
        get() = enumOf("volumeKeys", VolumeAction.SHUTTER)
        set(v) = sp.edit { putString("volumeKeys", v.name) }
    var volumeLong: LongPressAction
        // Off unless turned on in Settings: holding volume down shouldn't start a recording by surprise.
        get() = enumOf("volumeLong", LongPressAction.NOTHING)
        set(v) = sp.edit { putString("volumeLong", v.name) }
    var swipeModes: Boolean
        get() = sp.getBoolean("swipeModes", true)
        set(v) = sp.edit { putBoolean("swipeModes", v) }

    // Lock and privacy
    var thumbMain: ThumbMode
        get() = enumOf("thumbMain", ThumbMode.SHOW)
        set(v) = sp.edit { putString("thumbMain", v.name) }
    var thumbBg: ThumbMode
        get() = enumOf("thumbBg", ThumbMode.SHOW)
        set(v) = sp.edit { putString("thumbBg", v.name) }
    /** Background mode as a whole (switching to it, its settings, its captures) needs the Background lock. */
    var lockBgMode: Boolean
        get() = sp.getBoolean("lockBgMode", false)
        set(v) = sp.edit { putBoolean("lockBgMode", v) }
    /** What Background mode is called in the mode row ("" = the default name). */
    var bgName: String
        get() = sp.getString("bgName", "") ?: ""
        set(v) = sp.edit { putString("bgName", v.take(16)) }
    /** Hidden from the mode rows and Settings; a 1-second hold on the Photo/Video switch reveals it. */
    var hideBg: Boolean
        get() = sp.getBoolean("hideBg", false)
        set(v) = sp.edit { putBoolean("hideBg", v) }
    /** How a hidden Background mode opens from the camera screen. */
    var bgOpen: BgOpen
        get() = enumOf("bgOpen", BgOpen.TAPS)
        set(v) = sp.edit { putString("bgOpen", v.name) }
    /** For [BgOpen.TAPS]: how many quick taps (3 to 7). */
    var bgTaps: Int
        get() = sp.getInt("bgTaps", 5).coerceIn(3, 7)
        set(v) = sp.edit { putInt("bgTaps", v.coerceIn(3, 7)) }
    /** True: every launch and return lands on Photo > Normal. False: the last used mode. */
    var openToPhoto: Boolean
        get() = sp.getBoolean("openToPhoto", true)
        set(v) = sp.edit { putBoolean("openToPhoto", v) }

    // Camera screen
    var timelapseMs: Long
        get() = sp.getLong("timelapseMs", 500L)
        set(v) = sp.edit { putLong("timelapseMs", v) }
    var smallPhotos: Boolean
        get() = sp.getBoolean("smallPhotos", false)
        set(v) = sp.edit { putBoolean("smallPhotos", v) }
    // On-device enhancement
    var enhance: Boolean
        get() = sp.getBoolean("enhance", true)
        set(v) = sp.edit { putBoolean("enhance", v) }
    var enhanceLevels: Boolean
        get() = sp.getBoolean("enhanceLevels", true)
        set(v) = sp.edit { putBoolean("enhanceLevels", v) }
    var enhanceLowLight: Boolean
        get() = sp.getBoolean("enhanceLowLight", true)
        set(v) = sp.edit { putBoolean("enhanceLowLight", v) }
    var enhanceSharpen: Boolean
        get() = sp.getBoolean("enhanceSharpen", true)
        set(v) = sp.edit { putBoolean("enhanceSharpen", v) }
    var enhanceKeepOriginal: Boolean
        get() = sp.getBoolean("enhanceKeepOriginal", false)
        set(v) = sp.edit { putBoolean("enhanceKeepOriginal", v) }
    /** The photo frame in use ("" = none), and whether a copy without it is kept too. */
    var frameId: String
        get() = sp.getString("frameId", "") ?: ""
        set(v) = sp.edit { putString("frameId", v) }
    var frameKeepPlain: Boolean
        get() = sp.getBoolean("frameKeepPlain", true)
        set(v) = sp.edit { putBoolean("frameKeepPlain", v) }
    var qrInPhoto: Boolean
        get() = sp.getBoolean("qrInPhoto", true)
        set(v) = sp.edit { putBoolean("qrInPhoto", v) }
    var hdr: Boolean
        get() = sp.getBoolean("hdr", false)
        set(v) = sp.edit { putBoolean("hdr", v) }
    var proRaw: Boolean
        get() = sp.getBoolean("proRaw", false)
        set(v) = sp.edit { putBoolean("proRaw", v) }
    var grid: Boolean
        get() = sp.getBoolean("grid", false)
        set(v) = sp.edit { putBoolean("grid", v) }
    var haptics: Boolean
        get() = sp.getBoolean("haptics", true)
        set(v) = sp.edit { putBoolean("haptics", v) }
    var ratio: Ratio
        get() = enumOf("ratio", Ratio.R4_3)
        set(v) = sp.edit { putString("ratio", v.name) }
    var flash: Int // 0 off, 1 auto, 2 on
        get() = sp.getInt("flash", 0)
        set(v) = sp.edit { putInt("flash", v) }
    var timer: Int
        get() = sp.getInt("timer", 0)
        set(v) = sp.edit { putInt("timer", v) }
    var videoQuality: VideoQuality
        get() = enumOf("videoQuality", VideoQuality.UHD)
        set(v) = sp.edit { putString("videoQuality", v.name) }
    var mic: Boolean
        get() = sp.getBoolean("mic", true)
        set(v) = sp.edit { putBoolean("mic", v) }
    var torchLevel: Int // 0 = the camera's default
        get() = sp.getInt("torchLevel", 0)
        set(v) = sp.edit { putInt("torchLevel", v) }
    var lastCategory: String
        get() = sp.getString("lastCategory", "photo") ?: "photo"
        set(v) = sp.edit { putString("lastCategory", v) }

    /** What the camera reported last time, so the widget can offer the same lens stops. */
    var rearMinZoom: Float
        get() = sp.getFloat("rearMinZoom", 1f)
        set(v) = sp.edit { putFloat("rearMinZoom", v) }
    var hasFront: Boolean
        get() = sp.getBoolean("hasFront", true)
        set(v) = sp.edit { putBoolean("hasFront", v) }
    var dualSupported: Boolean
        get() = sp.getBoolean("dualSupported", false)
        set(v) = sp.edit { putBoolean("dualSupported", v) }

    // Updates
    var updateInterval: UpdateInterval
        get() = enumOf("updateInterval", UpdateInterval.DAILY)
        set(v) = sp.edit { putString("updateInterval", v.name) }
    var autoDownload: Boolean
        get() = sp.getBoolean("autoDownload", false)
        set(v) = sp.edit { putBoolean("autoDownload", v) }
    var beta: Boolean
        get() = sp.getBoolean("beta", false)
        set(v) = sp.edit { putBoolean("beta", v) }
    var lastCheck: Long
        get() = sp.getLong("lastCheck", 0)
        set(v) = sp.edit { putLong("lastCheck", v) }
    /** Check GitHub once a day when FluidCamera opens (an old "Manual" interval setting means off). */
    var autoUpdateCheck: Boolean
        get() = sp.getBoolean("autoUpdateCheck", sp.getString("updateInterval", null) != UpdateInterval.MANUAL.name)
        set(v) = sp.edit { putBoolean("autoUpdateCheck", v) }
    var nextUpdateCheck: Long
        get() = sp.getLong("nextUpdateCheck", 0)
        set(v) = sp.edit { putLong("nextUpdateCheck", v) }
    /** The last version the update dialog was shown for, so it asks only once per version. */
    var lastUpdatePrompt: String
        get() = sp.getString("lastUpdatePrompt", "") ?: ""
        set(v) = sp.edit { putString("lastUpdatePrompt", v) }
    var lastSeenVersion: String
        get() = sp.getString("lastSeenVersion", "") ?: ""
        set(v) = sp.edit { putString("lastSeenVersion", v) }

    // Background capture defaults
    fun bg(kind: BgKind): BgDefaults {
        val p = "bg.${kind.name}."
        val d = BgDefaults(kind)
        return BgDefaults(
            kind = kind,
            camera = enumOf(p + "camera", d.camera).let { if (kind == BgKind.PHOTO && it == BgCamera.AUDIO_ONLY) BgCamera.REAR else it },
            zoom = sp.getFloat(p + "zoom", d.zoom),
            dual = sp.getBoolean(p + "dual", d.dual),
            quality = enumOf(p + "quality", d.quality),
            highResPhotos = sp.getBoolean(p + "highRes", d.highResPhotos),
            mic = sp.getBoolean(p + "mic", d.mic),
            light = enumOf(p + "light", d.light).let { if (kind == BgKind.VIDEO && it == Light.FLASH) Light.TORCH else it },
            torchLevel = sp.getInt(p + "torchLevel", d.torchLevel),
            saveTo = enumOf(p + "saveTo", d.saveTo),
            loopMinutes = sp.getInt(p + "loop", d.loopMinutes),
            splitMinutes = sp.getInt(p + "split", d.splitMinutes),
            intervalSeconds = sp.getInt(p + "interval", d.intervalSeconds),
            stopAfterMinutes = sp.getInt(p + "stopAfter", d.stopAfterMinutes),
            // New keys (0.4.6): the old 15 % and 1 GB limits stopped recordings on fuller phones after the first check.
            stopBatteryPercent = sp.getInt(p + "stopBatteryPct", d.stopBatteryPercent),
            stopFreeMb = sp.getInt(p + "stopFreeMb", d.stopFreeMb),
            feedback = enumOf(p + "feedback", d.feedback),
            // One size now (tiny): an old "Small" setting counts as on.
            overlay = enumOf(p + "overlay", d.overlay).let { if (it == Overlay.SMALL) Overlay.TINY else it },
        )
    }

    fun setBg(b: BgDefaults) {
        val p = "bg.${b.kind.name}."
        sp.edit {
            putString(p + "camera", b.camera.name)
            putFloat(p + "zoom", b.zoom)
            putBoolean(p + "dual", b.dual)
            putString(p + "quality", b.quality.name)
            putBoolean(p + "highRes", b.highResPhotos)
            putBoolean(p + "mic", b.mic)
            putString(p + "light", b.light.name)
            putInt(p + "torchLevel", b.torchLevel)
            putString(p + "saveTo", b.saveTo.name)
            putInt(p + "loop", b.loopMinutes)
            putInt(p + "split", b.splitMinutes)
            putInt(p + "interval", b.intervalSeconds)
            putInt(p + "stopAfter", b.stopAfterMinutes)
            putInt(p + "stopBatteryPct", b.stopBatteryPercent)
            putInt(p + "stopFreeMb", b.stopFreeMb)
            putString(p + "feedback", b.feedback.name)
            putString(p + "overlay", b.overlay.name)
        }
    }

    companion object {
        @Volatile private var instance: Prefs? = null
        fun get(context: Context): Prefs = instance ?: synchronized(this) {
            instance ?: Prefs(context.applicationContext).also { instance = it }
        }
    }
}
