package io.github.lin8x.fluidcamera

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
    @Test fun versions() {
        assertTrue(Updates.newer("0.2.0", "0.1.0"))
        assertTrue(Updates.newer("v1.2.10", "1.2.9"))
        assertTrue(Updates.newer("1.3.0", "1.3.0-beta.2"))
        assertTrue(Updates.newer("1.3.0-beta.2", "1.3.0-beta.1"))
        assertFalse(Updates.newer("1.3.0-beta.1", "1.3.0"))
        assertFalse(Updates.newer("0.1.0", "0.1.0"))
        assertFalse(Updates.newer("0.0.9", "0.1.0"))
    }

    @Test fun picksThisPhonesApk() {
        val names = listOf("FluidCamera.apk", "FluidCamera-arm64-v8a.apk", "FluidCamera-armeabi-v7a.apk", "FluidCamera-x86_64.apk", "SHA256SUMS")
        assertEquals("FluidCamera-arm64-v8a.apk", Updates.pickApk(names, listOf("arm64-v8a", "armeabi-v7a", "armeabi")))
        assertEquals("FluidCamera-armeabi-v7a.apk", Updates.pickApk(names, listOf("armeabi-v7a", "armeabi")))
        assertEquals("FluidCamera.apk", Updates.pickApk(names, listOf("riscv64")))
        assertNull(Updates.pickApk(listOf("SHA256SUMS"), listOf("arm64-v8a")))
    }

    @Test fun readsChecksums() {
        val sums = """
            0f343b0931126a20f133d67c2b018a3b5a0e3f3e5a1a2b3c4d5e6f708192a3b4  FluidCamera-arm64-v8a.apk
            AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA *FluidCamera.apk
        """.trimIndent()
        assertEquals("0f343b0931126a20f133d67c2b018a3b5a0e3f3e5a1a2b3c4d5e6f708192a3b4", Updates.sumFor(sums, "FluidCamera-arm64-v8a.apk"))
        assertEquals("a".repeat(64), Updates.sumFor(sums, "FluidCamera.apk"))
        assertNull(Updates.sumFor(sums, "FluidCamera-x86_64.apk"))
        // A name that only ends the same way must not match.
        assertNull(Updates.sumFor("abc  NotFluidCamera.apk", "FluidCamera.apk"))
    }

    @Test fun parsesAGitHubRelease() {
        val base = "https://github.com/${BuildConfig.REPO}/releases/download/v0.2.0"
        fun release(arm: String = "$base/FluidCamera-arm64-v8a.apk", size: Int = 4_000_000, sums: String = "SHA256SUMS") =
            JSONObject("""{"tag_name":"v0.2.0","body":"Notes","prerelease":false,"draft":false,"html_url":"https://x",
                "assets":[{"name":"FluidCamera.apk","size":5000000,"browser_download_url":"$base/FluidCamera.apk"},
                          {"name":"FluidCamera-arm64-v8a.apk","size":$size,"browser_download_url":"$arm"},
                          {"name":"$sums","size":400,"browser_download_url":"$base/$sums"}]}""")
        val r = Updates.parse(release(), listOf("arm64-v8a"))!!
        assertEquals("0.2.0", r.version); assertEquals("$base/FluidCamera-arm64-v8a.apk", r.apkUrl); assertEquals("$base/SHA256SUMS", r.sumsUrl)
        // Only files from this repository's own release, with a real size, and never without checksums.
        assertNull(Updates.parse(release(arm = "https://example.org/FluidCamera-arm64-v8a.apk"), listOf("arm64-v8a")))
        assertNull(Updates.parse(release(size = 0), listOf("arm64-v8a")))
        assertNull(Updates.parse(release(sums = "other.txt"), listOf("arm64-v8a")))
        assertNull(Updates.parse(JSONObject("""{"tag_name":"v0.2.0","draft":true,"assets":[]}"""), listOf("x86_64")))
    }

    @Test fun certificateFormats() {
        val hex = "b32b0a2ffe75d9f6b5d4e59e36b33e1847d701bf23adf183a5c5648de3558ce6"
        assertEquals(hex, SigningKey.normalize("B3:2B:0A:2F:FE:75:D9:F6:B5:D4:E5:9E:36:B3:3E:18:47:D7:01:BF:23:AD:F1:83:A5:C5:64:8D:E3:55:8C:E6"))
        assertTrue(SigningKey.colons(hex).startsWith("B3:2B:0A"))
    }
}
