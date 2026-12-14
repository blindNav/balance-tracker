package app.balancetracker.update

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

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

    // --- check(): the real HTTP code against a local server ---

    private var server: HttpServer? = null

    @After
    fun stopServer() {
        server?.stop(0)
    }

    /** Serves [body] with [status] at /latest; returns the URL. */
    private fun serve(status: Int, body: String): String {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/latest") { ex ->
            val bytes = body.toByteArray()
            ex.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        s.start()
        server = s
        return "http://127.0.0.1:${s.address.port}/latest"
    }

    private fun check(current: String, url: String) = runBlocking { UpdateChecker(current, url).check() }

    private val release = """{"tag_name":"v0.6.0","name":"","body":"notes","html_url":"https://github.com/r","assets":[]}"""

    @Test
    fun check_newer_release_is_available() {
        val r = check("0.5.1", serve(200, release))
        assertEquals("0.6.0", (r as UpdateResult.Available).release.version)
    }

    @Test
    fun check_same_version_is_up_to_date() {
        assertEquals(UpdateResult.UpToDate("0.6.0"), check("0.6.0", serve(200, release)))
    }

    @Test
    fun check_404_means_no_releases() {
        assertEquals(UpdateResult.NoReleases, check("0.5.1", serve(404, "")))
    }

    @Test
    fun check_other_status_and_bad_json_fail() {
        assertEquals(UpdateResult.Failed("GitHub answered 403"), check("0.5.1", serve(403, "rate limited")))
        stopServer()
        assertTrue(check("0.5.1", serve(200, "<html>not json</html>")) is UpdateResult.Failed)
    }

    @Test
    fun check_without_connection_fails() {
        val url = serve(200, release)
        stopServer() // nothing listens on the port any more
        val r = check("0.5.1", url)
        assertTrue(r is UpdateResult.Failed && r.reason.startsWith("No connection"))
    }

    // --- automatic check schedule ---

    private val hour = 60 * 60 * 1000L
    private val now = 1_000 * 24 * hour

    @Test
    fun auto_check_once_a_day_and_after_a_failure_once_an_hour() {
        // never checked
        assertTrue(UpdateSchedule.autoCheckDue(true, 0, 0, now))
        // turned off
        assertFalse(UpdateSchedule.autoCheckDue(false, 0, 0, now))
        // checked fine 23 h ago / 25 h ago
        assertFalse(UpdateSchedule.autoCheckDue(true, now - 23 * hour, 0, now))
        assertTrue(UpdateSchedule.autoCheckDue(true, now - 25 * hour, 0, now))
        // last attempt failed 10 minutes ago / 2 hours ago
        assertFalse(UpdateSchedule.autoCheckDue(true, 0, now - hour / 6, now))
        assertTrue(UpdateSchedule.autoCheckDue(true, 0, now - 2 * hour, now))
    }
}
