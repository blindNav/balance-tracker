package app.balancetracker

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Keeps the app installable without Play Protect blocking it and keeps data on the phone:
 * fails if notification-listener, SMS, accessibility, screen-capture or network code is added.
 *
 * Unit tests run with the module directory (app/) as working directory.
 */
class SourceGuardTest {

    private val forbidden = listOf(
        // Reading or acting on other apps' notifications / SMS (Play Protect blocks sideloaded apps that do this)
        "NotificationListenerService", "BIND_NOTIFICATION_LISTENER_SERVICE", "StatusBarNotification",
        "cancelAllNotifications", "snoozeNotification",
        "READ_SMS", "RECEIVE_SMS", "Telephony.Sms",
        // Other network libraries / raw sockets (HTTP itself is checked in only_update_checker_uses_network)
        "okhttp", "ktor", "Socket(",
        // Reading other apps / screen
        "AccessibilityService", "BIND_ACCESSIBILITY_SERVICE", "MediaProjection", "QUERY_ALL_PACKAGES", "SYSTEM_ALERT_WINDOW",
    )

    private fun codeLines(): Sequence<Pair<String, String>> =
        File("src/main").walkTopDown()
            .filter { it.isFile && (it.extension == "kt" || it.extension == "xml") }
            .flatMap { f ->
                f.readLines().asSequence()
                    .map { it.trim() }
                    // comments may mention the words; only real code counts
                    .filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") || it.startsWith("<!--") }
                    .map { f.path to it }
            }

    @Test
    fun source_tree_found() {
        assertTrue("run from the app module", File("src/main/AndroidManifest.xml").exists())
    }

    @Test
    fun no_forbidden_calls() {
        val hits = codeLines()
            .flatMap { (path, line) -> forbidden.filter { line.contains(it) }.map { "$path: '$it' in: $line" } }
            .toList()
        assertTrue("Forbidden code found:\n" + hits.joinToString("\n"), hits.isEmpty())
    }

    /** Network code may live only in the update checker, and only talk to api.github.com. */
    @Test
    fun only_update_checker_uses_network() {
        val allowed = File("src/main/java/app/balancetracker/update/UpdateChecker.kt").path
        val netTokens = listOf("java.net.", "HttpURLConnection", "URLConnection", "openConnection", "openStream")
        val hits = codeLines()
            .filter { (path, _) -> path != allowed }
            .flatMap { (path, line) -> netTokens.filter { line.contains(it) }.map { "$path: '$it' in: $line" } }
            .toList()
        assertTrue("Network code outside UpdateChecker:\n" + hits.joinToString("\n"), hits.isEmpty())

        val hosts = Regex("""https?://([^/"$]+)""").findAll(File(allowed).readText()).map { it.groupValues[1] }.toSet()
        assertTrue("UpdateChecker may only call GitHub, found $hosts", hosts.all { it == "api.github.com" || it == "github.com" })
    }

    /** PendingIntent (alarms, notification taps) only in the daily reminder. */
    @Test
    fun only_reminder_uses_pending_intents() {
        val allowed = File("src/main/java/app/balancetracker/reminder/Reminder.kt").path
        val hits = codeLines().filter { (path, line) -> path != allowed && line.contains("PendingIntent") }.toList()
        assertTrue("PendingIntent outside Reminder.kt: $hits", hits.isEmpty())
    }

    @Test
    fun manifest_requests_only_known_permissions() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val perms = Regex("""<uses-permission[^>]*android:name="([^"]+)"""").findAll(manifest).map { it.groupValues[1] }.toSet()
        val allowed = setOf(
            "android.permission.INTERNET",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.RECEIVE_BOOT_COMPLETED",
        )
        assertTrue("Unexpected permissions: ${perms - allowed}", (perms - allowed).isEmpty())
    }
}
