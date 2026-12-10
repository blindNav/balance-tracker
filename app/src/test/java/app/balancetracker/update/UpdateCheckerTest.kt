package app.balancetracker.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun version_compare() {
        assertTrue(Versions.isNewer("0.4.0", "0.3.0"))
        assertTrue(Versions.isNewer("v0.10.0", "0.9.9"))
        assertTrue(Versions.isNewer("1.0", "0.99.99"))
        assertTrue(Versions.isNewer("1.0.0", "1.0.0-beta"))
        assertFalse(Versions.isNewer("0.3.0", "0.3.0"))
        assertFalse(Versions.isNewer("0.3", "0.3.0"))
        assertFalse(Versions.isNewer("0.2.9", "0.3.0"))
        assertFalse(Versions.isNewer("1.0.0-beta", "1.0.0"))
    }

    @Test
    fun parses_github_latest_release() {
        val json = """
            {
              "tag_name": "v0.4.0",
              "name": "Balance Tracker 0.4.0",
              "html_url": "https://github.com/blindNav/balance-tracker/releases/tag/v0.4.0",
              "body": "- Day view\n- Update check",
              "assets": [
                {"name": "checksums.txt", "browser_download_url": "https://github.com/x/checksums.txt"},
                {"name": "balance-tracker-v0.4.0.apk", "browser_download_url": "https://github.com/blindNav/balance-tracker/releases/download/v0.4.0/balance-tracker-v0.4.0.apk"}
              ]
            }
        """.trimIndent()
        val r = ReleaseParser.parse(json)
        assertEquals("0.4.0", r.version)
        assertEquals("Balance Tracker 0.4.0", r.name)
        assertEquals("- Day view\n- Update check", r.notes)
        assertEquals("https://github.com/blindNav/balance-tracker/releases/download/v0.4.0/balance-tracker-v0.4.0.apk", r.apkUrl)
    }

    @Test
    fun release_without_apk_or_body() {
        val r = ReleaseParser.parse("""{"tag_name":"v1.0.0","name":"","body":null,"html_url":"https://github.com/r","assets":[]}""")
        assertEquals("1.0.0", r.version)
        assertEquals("v1.0.0", r.name)
        assertEquals("", r.notes)
        assertNull(r.apkUrl)
    }
}
