package com.pocketfiles.explorer

import com.pocketfiles.explorer.updater.RepoSlugValidator
import com.pocketfiles.explorer.updater.UpdateManifestParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateManifestTest {

    @Test
    fun repoSlugValidator_normalizesValidUrlsAndRejectsInvalid() {
        assertEquals("octocat/pocketfiles", RepoSlugValidator.normalize("octocat/pocketfiles"))
        assertEquals(
            "octocat/pocketfiles-releases",
            RepoSlugValidator.normalize("https://github.com/octocat/pocketfiles-releases.git")
        )
        assertNull(RepoSlugValidator.normalize("invalid"))
        assertNull(RepoSlugValidator.normalize("a/b/c"))
    }

    @Test
    fun updateManifestParser_parsesVersionJson() {
        val json = """
            {
              "packageName": "com.pocketfiles.explorer",
              "versionCode": 2,
              "versionName": "1.1.0",
              "apkName": "pocketfiles-v1.1.0-release.apk",
              "apkUrl": "https://github.com/octocat/pocketfiles/releases/download/v1.1.0/pocketfiles-v1.1.0-release.apk",
              "apkSha256": "abc123",
              "apkSizeBytes": 4096,
              "releaseNotes": "Added ZIP preview.\nFixed bugs."
            }
        """.trimIndent()

        val manifest = UpdateManifestParser.parseVersionJson(json)
        assertEquals("com.pocketfiles.explorer", manifest.packageName)
        assertEquals(2L, manifest.versionCode)
        assertEquals("1.1.0", manifest.versionName)
        assertEquals("abc123", manifest.apkSha256)
        assertEquals(4096L, manifest.apkSizeBytes)
        assertEquals("Added ZIP preview.\nFixed bugs.", manifest.releaseNotes)
    }

    @Test(expected = IllegalArgumentException::class)
    fun updateManifestParser_rejectsHttpApkUrl() {
        val json = """
            {
              "packageName": "com.pocketfiles.explorer",
              "versionCode": 2,
              "versionName": "1.1.0",
              "apkUrl": "http://example.com/app.apk"
            }
        """.trimIndent()
        UpdateManifestParser.parseVersionJson(json)
    }
}
