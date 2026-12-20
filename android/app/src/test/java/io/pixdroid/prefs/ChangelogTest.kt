package io.pixdroid.prefs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ChangelogTest {
    private val md = """
        ### 3.1.0
        - **Old** thing
        ### 3.10.0
        - Newer thing that
          continues here
        - Another

        ### 3.2.0
        - Middle
    """.trimIndent()

    @Test fun parsesAndSortsNumericallyNewestFirst() {
        val l = Changelog.parse(md)
        assertEquals(listOf("3.10.0", "3.2.0", "3.1.0"), l.map { it.version })
        assertEquals(listOf("Newer thing that continues here", "Another"), l[0].notes)
    }

    @Test fun betweenIsWhatChangedSinceTheInstalledVersion() {
        val l = Changelog.parse(md)
        assertEquals(listOf("3.10.0", "3.2.0"), Changelog.between(l, "3.1.0", "3.10.0").map { it.version })
        assertEquals(listOf("3.2.0"), Changelog.between(l, "3.1.0", "3.2.0").map { it.version })
    }

    @Test fun releaseNotesFromGithubIgnoreTheDownloadLine() {
        val json = """[{"tag_name":"3.21.0","body":"- **New** feature\n\nDownload the APK below and install it."},{"tag_name":"3.2.0","body":"PixDroid 3.2.0 (arm64)."}]"""
        val r = Changelog.parseReleases(json)
        assertEquals(listOf("**New** feature"), r[0].notes)
        // a release with generic notes does not hide the bundled changelog of that version
        val merged = Changelog.merge(r, Changelog.parse(md))
        assertEquals(listOf("Middle"), merged.first { it.version == "3.2.0" }.notes)
    }
}
