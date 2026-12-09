package io.github.lin8x.fluidcamera

import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.util.Base64
import androidx.compose.runtime.mutableStateMapOf
import androidx.core.content.edit
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** What a lock protects. Each has its own PIN or password, so they can match or differ. */
enum class LockArea(val key: String) { PHOTOS("lock.photos"), BACKGROUND("lock.bg") }

enum class LockKind { OFF, PIN, PASSWORD }

/** How the last-capture preview shows: as the picture, blurred, or not at all (a plain icon). */
enum class ThumbMode { SHOW, BLUR, HIDE }

/**
 * The PIN or password locks on the review screen and on Background captures.
 *
 * Stored as PBKDF2-HMAC-SHA256 (310,000 rounds, 16-byte random salt), never in plain text and never logged.
 * PBKDF2 is built into Android, so it adds nothing to the APK; Argon2id would need a native library.
 * Wrong tries: after 5 misses each further miss waits 30 s, doubling up to 15 minutes. A correct entry resets it.
 * Unlocks last until FluidCamera leaves the screen (app in the background or screen off), then everything locks again.
 */
object Lock {
    private const val ROUNDS = 310_000
    const val FREE_TRIES = 5
    val PIN_RANGE = 4..12
    val PASSWORD_RANGE = 12..64

    /** Areas unlocked in this visit. Cleared by [lockAll]. */
    private val unlocked = mutableStateMapOf<LockArea, Boolean>()

    private fun sp(c: Context) = Prefs.get(c).sp

    fun kind(c: Context, a: LockArea): LockKind =
        runCatching { LockKind.valueOf(sp(c).getString("${a.key}.kind", null) ?: "OFF") }.getOrDefault(LockKind.OFF)
    fun biometric(c: Context, a: LockArea) = sp(c).getBoolean("${a.key}.bio", false)
    fun setBiometric(c: Context, a: LockArea, on: Boolean) = sp(c).edit { putBoolean("${a.key}.bio", on) }

    fun isOpen(c: Context, a: LockArea) = kind(c, a) == LockKind.OFF || unlocked[a] == true
    fun lockAll() = unlocked.clear()
    fun markOpen(a: LockArea) { unlocked[a] = true }

    /** Saves a new PIN or password (call off the main thread: hashing takes a moment on purpose). */
    fun set(c: Context, a: LockArea, kind: LockKind, secret: CharArray) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = derive(secret, salt)
        secret.fill('\u0000')
        sp(c).edit {
            putString("${a.key}.kind", kind.name)
            putString("${a.key}.salt", b64(salt)); putString("${a.key}.hash", b64(hash))
            putInt("${a.key}.fails", 0); putLong("${a.key}.until", 0)
        }
        markOpen(a)
    }

    fun turnOff(c: Context, a: LockArea) = sp(c).edit {
        remove("${a.key}.kind"); remove("${a.key}.salt"); remove("${a.key}.hash"); remove("${a.key}.bio")
        remove("${a.key}.fails"); remove("${a.key}.until")
    }

    /** Milliseconds to wait before the next try, or 0. */
    fun waitMs(c: Context, a: LockArea): Long = (sp(c).getLong("${a.key}.until", 0) - System.currentTimeMillis()).coerceAtLeast(0)
    fun fails(c: Context, a: LockArea) = sp(c).getInt("${a.key}.fails", 0)

    /** Checks [secret] (off the main thread). Returns true and unlocks if it's right. */
    fun check(c: Context, a: LockArea, secret: CharArray): Boolean {
        if (waitMs(c, a) > 0) { secret.fill('\u0000'); return false }
        val p = sp(c)
        val salt = p.getString("${a.key}.salt", null)?.let(::unb64)
        val want = p.getString("${a.key}.hash", null)?.let(::unb64)
        // Always derive once, so a check takes the same time whatever is stored.
        val got = derive(secret, salt ?: ByteArray(16))
        secret.fill('\u0000')
        val ok = want != null && MessageDigest.isEqual(got, want)
        if (ok) { p.edit { putInt("${a.key}.fails", 0); putLong("${a.key}.until", 0) }; markOpen(a); return true }
        val fails = p.getInt("${a.key}.fails", 0) + 1
        val wait = if (fails < FREE_TRIES) 0L else (30_000L shl (fails - FREE_TRIES).coerceAtMost(5)).coerceAtMost(15 * 60_000L)
        p.edit { putInt("${a.key}.fails", fails); putLong("${a.key}.until", System.currentTimeMillis() + wait) }
        return false
    }

    private fun derive(secret: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(secret, salt, ROUNDS, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
    }
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

    /** A rule the new PIN or password breaks, as a string resource, or null if it's fine. */
    fun problem(kind: LockKind, s: String): Int? = when (kind) {
        LockKind.PIN -> when {
            s.length !in PIN_RANGE || !s.all(Char::isDigit) -> R.string.lock_rule_pin
            else -> null
        }
        LockKind.PASSWORD -> when {
            s.length !in PASSWORD_RANGE -> R.string.lock_rule_password
            s.lowercase() in COMMON || s.toSet().size <= 2 -> R.string.lock_rule_common
            else -> null
        }
        LockKind.OFF -> null
    }

    /** True for PINs that are easy to guess (all one digit, or counting up or down). Allowed, with a warning. */
    fun weakPin(s: String): Boolean {
        if (s.length < 2) return false
        if (s.toSet().size == 1) return true
        val d = s.zipWithNext { x, y -> y - x }.toSet()
        return d == setOf(1) || d == setOf(-1)
    }

    private val COMMON = setOf(
        "password1234", "123456789012", "qwertyuiopas", "passwordpassword", "iloveyou1234", "abcdefghijkl",
        "letmein12345", "welcome12345", "administrator", "password123!", "qwerty123456", "1q2w3e4r5t6y",
    )

    /** Fingerprint or face unlock is possible on this phone (strong biometrics enrolled). */
    fun biometricAvailable(c: Context): Boolean {
        val bm = c.getSystemService(BiometricManager::class.java) ?: return false
        return if (Build.VERSION.SDK_INT >= 30) bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
        else @Suppress("DEPRECATION") bm.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
    }

    /** Shows Android's own fingerprint/face sheet (no Google Play Services). [ok] runs on success. */
    fun promptBiometric(c: Context, a: LockArea, title: String, cancel: String, ok: () -> Unit) {
        val b = BiometricPrompt.Builder(c).setTitle(title)
        if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        b.setNegativeButton(cancel, c.mainExecutor) { _, _ -> }
        runCatching {
            b.build().authenticate(CancellationSignal(), c.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { markOpen(a); ok() }
            })
        }
    }
}
