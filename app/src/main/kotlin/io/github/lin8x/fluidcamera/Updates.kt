package io.github.lin8x.fluidcamera

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** The signing certificate check shown in About and used before installing an update. */
object SigningKey {
    val OFFICIAL: String = BuildConfig.OFFICIAL_CERT_SHA256.lowercase(Locale.ROOT)

    fun hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun normalize(s: String) = s.filter { it.isLetterOrDigit() }.lowercase(Locale.ROOT)

    fun colons(s: String) = normalize(s).uppercase(Locale.ROOT).chunked(2).joinToString(":")

    /** The certificate this copy of FluidCamera was signed with. */
    fun installed(context: Context): String = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
        hex(info!!.apkContentsSigners[0].toByteArray())
    }.getOrDefault("")

    /** The certificate a downloaded APK is signed with, or "" if it isn't a valid signed APK. */
    fun ofApk(context: Context, file: File): Pair<String, String> = runCatching {
        val info = context.packageManager.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)!!
        val signers = info.signingInfo!!.apkContentsSigners
        require(signers.size == 1)
        info.packageName to hex(signers[0].toByteArray())
    }.getOrDefault("" to "")

    fun isOfficial(hex: String) = OFFICIAL.length == 64 && normalize(hex) == OFFICIAL
}

/** How this copy was installed, which decides how it updates. */
enum class Source { GITHUB, FDROID, OBTAINIUM, OTHER_STORE }

data class Release(val version: String, val notes: String, val prerelease: Boolean, val apkUrl: String, val apkName: String, val sumsUrl: String, val page: String,
    /** Exact size GitHub lists for the APK, and GitHub's own SHA-256 of it when it gives one ("" otherwise). */
    val size: Long = -1, val digest: String = "")

/**
 * In-app updates from GitHub Releases: check (daily with jitter by default), download the APK for this phone's
 * processor, check its SHA-256 against SHA256SUMS and its signing certificate against the official one, then hand
 * it to Android's installer. F-Droid and Obtainium installs hand off to those apps instead.
 */
object Updates {
    private const val API = "https://api.github.com/repos/" + BuildConfig.REPO
    private const val MAX_APK = 200L * 1024 * 1024
    private val ASSET_HOSTS = setOf("github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com")

    /** F-Droid, Obtainium and app stores deliver updates themselves, so the app doesn't check (like FluidMessages). */
    fun managed(context: Context) = source(context) != Source.GITHUB
    const val CHANNEL = "updates"

    fun source(context: Context): Source {
        if (BuildConfig.FDROID) return Source.FDROID
        val installer = runCatching {
            if (Build.VERSION.SDK_INT >= 30) context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
            else @Suppress("DEPRECATION") context.packageManager.getInstallerPackageName(context.packageName)
        }.getOrNull()
        return when {
            installer == null -> Source.GITHUB
            installer.startsWith("org.fdroid.") || installer in setOf("com.looker.droidify", "com.machiav3lli.fdroid", "in.sunilpaulmathew.izzyondroid") -> Source.FDROID
            installer.startsWith("dev.imranr.obtainium") -> Source.OBTAINIUM
            installer in setOf("com.android.packageinstaller", "com.google.android.packageinstaller", "com.android.shell",
                "org.lsposed.lspatch", context.packageName) -> Source.GITHUB
            else -> Source.OTHER_STORE
        }
    }

    /** 1.2.10 > 1.2.9; 1.3.0 > 1.3.0-beta.2. */
    fun newer(a: String, b: String): Boolean {
        fun parts(v: String) = v.removePrefix("v").substringBefore("-").split(".").map { it.toIntOrNull() ?: 0 }.let { it + List(3 - it.size.coerceAtMost(3)) { 0 } }
        val pa = parts(a); val pb = parts(b)
        for (i in 0 until 3) if (pa[i] != pb[i]) return pa[i] > pb[i]
        val sa = a.substringAfter("-", ""); val sb = b.substringAfter("-", "")
        if (sa.isEmpty() != sb.isEmpty()) return sa.isEmpty()
        return sa > sb
    }

    /** The asset for this phone: FluidCamera-<abi>.apk, falling back to the universal FluidCamera.apk. */
    fun pickApk(names: List<String>, abis: List<String>): String? {
        for (abi in abis) names.firstOrNull { it == "FluidCamera-$abi.apk" }?.let { return it }
        return names.firstOrNull { it == "FluidCamera.apk" }
    }

    fun parse(json: JSONObject, abis: List<String>): Release? {
        if (json.optBoolean("draft")) return null
        val assets = json.optJSONArray("assets") ?: JSONArray()
        val byName = (0 until assets.length()).associate { assets.getJSONObject(it).let { a -> a.getString("name") to a } }
        val tag = json.getString("tag_name")
        // Only files on this repository's own release page, over HTTPS, at a sensible size.
        fun url(name: String) = byName[name]?.optString("browser_download_url")?.takeIf {
            runCatching { URL(it) }.getOrNull()?.let { u -> u.protocol == "https" && u.host == "github.com" && u.query == null &&
                u.path.equals("/${BuildConfig.REPO}/releases/download/$tag/$name", ignoreCase = true) } == true
        }
        val apk = pickApk(byName.keys.toList(), abis) ?: return null
        val apkUrl = url(apk) ?: return null
        val sums = url("SHA256SUMS") ?: return null
        val size = byName[apk]!!.optLong("size", -1)
        if (size < 1 || size > MAX_APK) return null
        val digest = byName[apk]!!.optString("digest", "").removePrefix("sha256:").lowercase(Locale.ROOT).takeIf { it.matches(Regex("[0-9a-f]{64}")) } ?: ""
        return Release(tag.removePrefix("v"), json.optString("body"), json.optBoolean("prerelease"), apkUrl, apk, sums, json.optString("html_url"), size, digest)
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 30_000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "FluidCamera-updater") // no device or personal data
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().readText()
        } finally { c.disconnect() }
    }

    /** The newest release on the chosen channel, if it's newer than this one. */
    suspend fun check(context: Context): Release? = withContext(Dispatchers.IO) {
        val prefs = Prefs.get(context)
        val abis = Build.SUPPORTED_ABIS.toList()
        // The repo also publishes other platforms (Linux), so "latest" isn't trusted: look at recent releases and keep
        // the ones that carry an APK for this phone and SHA256SUMS (parse() returns null otherwise).
        val arr = JSONArray(get("$API/releases?per_page=30"))
        val best = (0 until arr.length()).map { arr.getJSONObject(it) }
            .filter { j -> prefs.beta || !j.optBoolean("prerelease") }
            .mapNotNull { parse(it, abis) }
            .maxWithOrNull { a, b -> if (newer(a.version, b.version)) 1 else -1 }
        prefs.lastCheck = System.currentTimeMillis()
        best?.takeIf { newer(it.version, BuildConfig.VERSION_NAME) }
    }

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { s -> val buf = ByteArray(1 shl 16); while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** "<hash>  <name>" lines, as sha256sum writes them. */
    fun sumFor(sums: String, name: String): String? = sums.lineSequence().map { it.trim() }
        .firstOrNull { it.endsWith(" $name") || it.endsWith("*$name") }?.substringBefore(' ')?.lowercase(Locale.ROOT)

    sealed interface Check { data object Ok : Check; data class Failed(val why: Int) : Check }

    /** Every check a downloaded APK must pass before it's installed. */
    fun verify(context: Context, apk: File, expectedSha: String?): Check {
        if (expectedSha == null || expectedSha.length != 64) return Check.Failed(R.string.verify_no_sum)
        if (sha256(apk) != expectedSha) return Check.Failed(R.string.verify_bad_sum)
        val (pkg, cert) = SigningKey.ofApk(context, apk)
        if (pkg != context.packageName) return Check.Failed(R.string.verify_bad_package)
        if (!SigningKey.isOfficial(cert) || cert != SigningKey.installed(context)) return Check.Failed(R.string.verify_bad_cert)
        val newer = runCatching {
            val pm = context.packageManager
            pm.getPackageArchiveInfo(apk.path, 0)!!.longVersionCode > pm.getPackageInfo(context.packageName, 0).longVersionCode
        }.getOrDefault(false)
        if (!newer) return Check.Failed(R.string.verify_not_newer)
        return Check.Ok
    }

    /**
     * Downloads and verifies [r]. Returns the APK, or throws with a reason. [progress] gets bytes done and the total.
     * Checks, in order: GitHub hosts only (redirects too), the exact size GitHub lists, GitHub's own SHA-256 when it
     * gives one, the SHA-256 in the signed SHA256SUMS, then the package name, a newer version and the official
     * signing certificate (the same one this copy has).
     */
    suspend fun download(context: Context, r: Release, progress: (Long, Long) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val sums = get(r.sumsUrl)
        val out = File(dir, r.apkName)
        var url = URL(r.apkUrl)
        var got = false
        for (hop in 0..4) {
            if (url.protocol != "https" || url.host.lowercase(Locale.ROOT) !in ASSET_HOSTS || url.userInfo != null) throw UpdateException(R.string.update_download_failed)
            val c = url.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15_000; c.readTimeout = 60_000
            c.setRequestProperty("User-Agent", "FluidCamera-updater") // no device or personal data
            try {
                val code = c.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) { url = URL(url, c.getHeaderField("Location") ?: throw UpdateException(R.string.update_download_failed)); continue }
                if (code != 200) error("HTTP $code")
                val total = if (r.size > 0) r.size else c.contentLengthLong.coerceAtLeast(1)
                val md = MessageDigest.getInstance("SHA-256")
                var done = 0L
                c.inputStream.use { inp -> out.outputStream().use { o ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        val n = inp.read(buf); if (n < 0) break
                        done += n
                        if (r.size > 0 && done > r.size) throw UpdateException(R.string.update_download_failed)
                        md.update(buf, 0, n); o.write(buf, 0, n); progress(done, total)
                    }
                } }
                if (r.size > 0 && done != r.size) throw UpdateException(R.string.update_download_failed)
                if (r.digest.isNotEmpty() && md.digest().joinToString("") { "%02x".format(it) } != r.digest) { out.delete(); throw UpdateException(R.string.verify_bad_sum) }
                got = true
            } finally { c.disconnect() }
            break
        }
        if (!got) { out.delete(); throw UpdateException(R.string.update_download_failed) }
        when (val v = verify(context, out, sumFor(sums, r.apkName))) {
            is Check.Failed -> { out.delete(); throw UpdateException(v.why) }
            Check.Ok -> out
        }
    }

    class UpdateException(val why: Int) : Exception()

    /** Hands a verified APK to Android's installer, which asks the user to confirm. */
    fun install(context: Context, apk: File) {
        val pi = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            // Always Android's own "Update this app?" screen, so an update never happens without you seeing it.
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
            if (Build.VERSION.SDK_INT >= 34) setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
        }
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("FluidCamera.apk", 0, apk.length()).use { o -> apk.inputStream().use { it.copyTo(o) }; s.fsync(o) }
            val status = PendingIntent.getBroadcast(context, id, Intent(context, InstallReceiver::class.java),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            s.commit(status.intentSender)
        }
    }

    fun canInstall(context: Context) = context.packageManager.canRequestPackageInstalls()

    /** F-Droid or Obtainium: open that app, which does the update. */
    fun handOff(context: Context, source: Source) {
        val pm = context.packageManager
        val intent = when (source) {
            Source.FDROID -> Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${context.packageName}"))
            Source.OBTAINIUM -> listOf("dev.imranr.obtainium.fdroid", "dev.imranr.obtainium").firstNotNullOfOrNull { pm.getLaunchIntentForPackage(it) }
            else -> null
        } ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${BuildConfig.REPO}/releases/latest"))
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /**
     * Checks now happen in the app when you open it (see [UpdateFlow]), like FluidMessages, so the old background
     * check and its notifications are switched off.
     */
    fun schedule(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork("update-check")
    }

    @Suppress("unused")
    private fun scheduleBackground(context: Context) {
        val wm = WorkManager.getInstance(context)
        val p = Prefs.get(context)
        if (p.updateInterval == UpdateInterval.MANUAL || BuildConfig.FDROID) { wm.cancelUniqueWork("update-check"); return }
        val days = if (p.updateInterval == UpdateInterval.WEEKLY) 7L else 1L
        val req = PeriodicWorkRequestBuilder<UpdateWorker>(days, TimeUnit.DAYS, 6, TimeUnit.HOURS)
            .setInitialDelay(Random.nextLong(30, 6 * 60), TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
            .build()
        wm.enqueueUniquePeriodicWork("update-check", ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun notify(context: Context, title: String, text: String) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.channel_updates), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 5, Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_ABOUT, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        nm.notify(9, NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_stat_capture).setContentTitle(title).setContentText(text)
            .setContentIntent(open).setAutoCancel(true).build())
    }
}

/** Kept so a check scheduled by an older version ends quietly; it does nothing now. */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = Result.success()

    @Suppress("unused")
    private suspend fun oldWork(): Result {
        val ctx = applicationContext
        val src = Updates.source(ctx)
        if (src == Source.FDROID || src == Source.OTHER_STORE) return Result.success()
        val r = runCatching { Updates.check(ctx) }.getOrElse { return Result.retry() } ?: return Result.success()
        val p = Prefs.get(ctx)
        if (p.lastSeenVersion == r.version) return Result.success() // told once is enough
        p.lastSeenVersion = r.version
        if (src == Source.GITHUB && p.autoDownload) {
            runCatching { Updates.download(ctx, r) { _, _ -> } }.onSuccess {
                Updates.notify(ctx, ctx.getString(R.string.update_ready_title, r.version), ctx.getString(R.string.update_ready_text))
                return Result.success()
            }
        }
        Updates.notify(ctx, ctx.getString(R.string.update_found_title, r.version), ctx.getString(R.string.update_found_text))
        return Result.success()
    }
}

/** Android's installer reports here; if it needs the user to confirm, show its screen. */
class InstallReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> {}
            else -> Updates.notify(context, context.getString(R.string.update_failed_title), intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "")
        }
    }
}
