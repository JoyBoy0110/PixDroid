package io.pixdroid.prefs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class UpdaterTest {
    @Test fun versionOrderIsNumeric() {
        assertTrue(Updater.isNewer("3.4.1", "3.4.2"))
        assertTrue(Updater.isNewer("3.4.1", "3.10.0"))
        assertTrue(Updater.isNewer("3.9", "3.9.1"))
        assertFalse(Updater.isNewer("3.4.1", "3.4.1"))
        assertFalse(Updater.isNewer("3.5.0", "3.4.9"))
        assertTrue(Updater.isNewer("3.4.1", "v4.0.0"))
    }

    @Test fun parsesReleaseAndPrefersArm64() {
        val json = """{"tag_name":"3.5.0","body":"notes","assets":[
            {"name":"other.zip","browser_download_url":"https://x/o.zip","size":1},
            {"name":"PixDroid-3.5.0-arm64.apk","browser_download_url":"https://x/a.apk","size":123}]}"""
        val u = Updater.parseRelease(json)!!
        assertEquals("3.5.0", u.version)
        assertEquals("https://x/a.apk", u.apkUrl)
        assertEquals(123L, u.sizeBytes)
    }

    @Test fun releaseWithoutApkIsIgnored() {
        assertNull(Updater.parseRelease("""{"tag_name":"3.5.0","assets":[]}"""))
        assertNull(Updater.parseRelease("not json"))
    }
}
