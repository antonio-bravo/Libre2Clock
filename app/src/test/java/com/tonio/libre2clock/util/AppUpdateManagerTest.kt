package com.tonio.libre2clock.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateManagerTest {

    @Test
    fun `isRemoteVersionNewer detects newer timestamped version`() {
        assertTrue(
            AppUpdateManager.isRemoteVersionNewer(
                currentVersion = "1.20261204.221300",
                remoteVersion = "v1.20261205.100000"
            )
        )
    }

    @Test
    fun `isRemoteVersionNewer returns false for same version with v prefix`() {
        assertFalse(
            AppUpdateManager.isRemoteVersionNewer(
                currentVersion = "1.20261204.221300",
                remoteVersion = "v1.20261204.221300"
            )
        )
    }

    @Test
    fun `isRemoteVersionNewer returns false when remote is older`() {
        assertFalse(
            AppUpdateManager.isRemoteVersionNewer(
                currentVersion = "1.20261205.100000",
                remoteVersion = "v1.20261204.221300"
            )
        )
    }

    @Test
    fun `isRemoteVersionNewer treats local dev version as older than release`() {
        assertTrue(
            AppUpdateManager.isRemoteVersionNewer(
                currentVersion = "1.local",
                remoteVersion = "v1.20261204.221300"
            )
        )
    }

    @Test
    fun `parseReleaseJson extracts release and debug apk assets`() {
        val json = """
            {
              "tag_name": "v1.20261204.221300",
              "name": "Libre2Clock v1.20261204.221300",
              "body": "- Fix bug\n- Add feature",
              "html_url": "https://github.com/antonio-bravo/Libre2Clock/releases/tag/v1.20261204.221300",
              "published_at": "2026-12-04T22:15:00Z",
              "assets": [
                {
                  "name": "libre2clock-v1.20261204.221300.apk",
                  "browser_download_url": "https://github.com/antonio-bravo/Libre2Clock/releases/download/v1.20261204.221300/libre2clock-v1.20261204.221300.apk",
                  "size": 14000000
                },
                {
                  "name": "libre2clock-v1.20261204.221300_debug.apk",
                  "browser_download_url": "https://github.com/antonio-bravo/Libre2Clock/releases/download/v1.20261204.221300/libre2clock-v1.20261204.221300_debug.apk",
                  "size": 18500000
                }
              ]
            }
        """.trimIndent()

        val release = AppUpdateManager.parseReleaseJson(json)

        assertEquals("v1.20261204.221300", release.tagName)
        assertEquals("1.20261204.221300", release.versionName)
        assertEquals("- Fix bug\n- Add feature", release.releaseNotes)
        assertNotNull(release.releaseAsset)
        assertNotNull(release.debugAsset)
        assertEquals(ApkVariant.RELEASE, release.releaseAsset?.variant)
        assertEquals(ApkVariant.DEBUG, release.debugAsset?.variant)
        assertEquals(14000000L, release.releaseAsset?.sizeBytes)
        assertEquals(18500000L, release.debugAsset?.sizeBytes)
    }

    @Test
    fun `parseReleaseJson handles missing debug asset`() {
        val json = """
            {
              "tag_name": "v1.20261204.221300",
              "assets": [
                {
                  "name": "libre2clock-v1.20261204.221300.apk",
                  "browser_download_url": "https://example.com/app.apk",
                  "size": 123456
                }
              ]
            }
        """.trimIndent()

        val release = AppUpdateManager.parseReleaseJson(json)
        assertNotNull(release.releaseAsset)
        assertNull(release.debugAsset)
        assertEquals(listOf(ApkVariant.RELEASE), release.availableVariants())
    }
}
