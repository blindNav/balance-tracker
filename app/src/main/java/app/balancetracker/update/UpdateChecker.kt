package app.balancetracker.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** A published GitHub release. */
data class ReleaseInfo(
    val version: String,
    val name: String,
    val notes: String,
    /** Release page (always present). */
    val pageUrl: String,
    /** Direct link to the .apk asset, if the release has one. */
    val apkUrl: String?,
)

sealed interface UpdateResult {
    data class Available(val release: ReleaseInfo) : UpdateResult
    data class UpToDate(val latest: String) : UpdateResult
    data object NoReleases : UpdateResult
    data class Failed(val reason: String) : UpdateResult
}

/**
 * The ONLY network code in the app (enforced by SourceGuardTest).
 * Sends one GET to the public GitHub API: no account, no app data, no identifiers.
 */
class UpdateChecker(
    private val currentVersion: String,
    /** Overridden only by tests (a local server). */
    private val latestReleaseUrl: String = LATEST_RELEASE_URL,
) {

    suspend fun check(): UpdateResult = withContext(Dispatchers.IO) {
        try {
            val conn = (URL(latestReleaseUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "BalanceTracker-Android")
            }
            try {
                when (val code = conn.responseCode) {
                    200 -> {
                        val release = ReleaseParser.parse(conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) })
                        if (Versions.isNewer(release.version, currentVersion)) UpdateResult.Available(release)
                        else UpdateResult.UpToDate(release.version)
                    }
                    404 -> UpdateResult.NoReleases
                    else -> UpdateResult.Failed("GitHub answered $code")
                }
            } finally {
                conn.disconnect()
            }
        } catch (e: IOException) {
            UpdateResult.Failed("No connection (${e.javaClass.simpleName})")
        } catch (e: Exception) {
            UpdateResult.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    companion object {
        const val REPO = "blindNav/balance-tracker"
        const val RELEASES_PAGE = "https://github.com/$REPO/releases"
        const val LATEST_RELEASE_URL = "https://api.github.com/repos/$REPO/releases/latest"
    }
}

/** When the app checks for updates by itself. */
object UpdateSchedule {
    private const val HOUR_MS = 60 * 60 * 1000L
    private const val DAY_MS = 24 * HOUR_MS

    /**
     * At most once a day after a successful check, only if the user did not turn it off. After a
     * failed attempt (e.g. offline) at most once an hour, not on every return to Home.
     */
    fun autoCheckDue(enabled: Boolean, lastSuccessMillis: Long, lastAttemptMillis: Long, now: Long): Boolean =
        enabled && now - lastSuccessMillis > DAY_MS && now - lastAttemptMillis > HOUR_MS
}

object ReleaseParser {
    /** Parses GitHub's "latest release" JSON. */
    fun parse(json: String): ReleaseInfo {
        val o = JSONObject(json)
        val tag = o.getString("tag_name")
        val assets = o.optJSONArray("assets")
        val apk = assets?.let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }
                ?.optString("browser_download_url")
                ?.takeIf { it.startsWith("https://") }
        }
        return ReleaseInfo(
            version = tag.removePrefix("v").removePrefix("V"),
            name = o.optString("name").ifBlank { tag },
            notes = if (o.isNull("body")) "" else o.optString("body"),
            pageUrl = o.optString("html_url").takeIf { it.startsWith("https://") } ?: UpdateChecker.RELEASES_PAGE,
            apkUrl = apk,
        )
    }
}

object Versions {
    /** "0.10.0" > "0.9.1"; "1.0.0" > "1.0.0-beta"; a leading "v" is ignored. */
    fun isNewer(candidate: String, current: String): Boolean = compare(candidate, current) > 0

    fun compare(a: String, b: String): Int {
        val (an, apre) = split(a)
        val (bn, bpre) = split(b)
        for (i in 0 until maxOf(an.size, bn.size)) {
            val c = (an.getOrElse(i) { 0 }).compareTo(bn.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return when {
            apre == bpre -> 0
            apre == null -> 1 // release beats pre-release
            bpre == null -> -1
            else -> apre.compareTo(bpre)
        }
    }

    private fun split(v: String): Pair<List<Int>, String?> {
        val clean = v.trim().removePrefix("v").removePrefix("V")
        val main = clean.substringBefore('-')
        val pre = clean.substringAfter('-', "").ifEmpty { null }
        return main.split('.').map { it.toIntOrNull() ?: 0 } to pre
    }
}
