package com.triread.app.domain.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateTest {
    @Test
    fun compareVersionsHandlesPrefixAndSegments() {
        assertTrue(compareVersions("1.2.0", "v1.1.0") > 0)
        assertTrue(compareVersions("v1.2.1", "1.2.0") > 0)
        assertEquals(0, compareVersions("1.2", "v1.2.0"))
        assertTrue(compareVersions("1.2.0", "2.0.0") < 0)
    }

    @Test
    fun parseLatestReleaseExtractsApkAssetAndFallback() {
        val jsonWithApk = """
            {"tag_name":"v1.3.0","name":"TriReader 1.3.0","body":"- 优化性能","html_url":"https://github.com/aokamudedao/TriReader/releases/tag/v1.3.0",
             "assets":[{"name":"TriReader-1.3.0-release.apk","size":15500000,"browser_download_url":"https://example.com/app.apk"}]}
        """.trimIndent()
        val rel = parseLatestRelease(jsonWithApk)
        assertEquals("1.3.0", rel.versionName)
        assertEquals("https://example.com/app.apk", rel.apkUrl)
        assertEquals(15500000L, rel.apkSizeBytes)
        assertTrue(rel.notes.contains("优化性能"))

        val jsonNoAsset = """{"tag_name":"v1.2.0","name":"","body":"","html_url":"https://example.com/r","assets":[]}""".trimIndent()
        val rel2 = parseLatestRelease(jsonNoAsset)
        assertNull(rel2.apkUrl)
        assertEquals("v1.2.0", rel2.title)
    }
}
