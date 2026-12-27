package com.larpgps.app.net

import com.larpgps.app.data.ErrorLog
import com.larpgps.app.data.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.net.URI
import java.time.Instant

/** A semantic version. Numbers compare as numbers, and 1.2.0-beta sorts before 1.2.0. */
data class Version(val major: Int, val minor: Int, val patch: Int, val pre: List<String> = emptyList()) : Comparable<Version> {
    override fun compareTo(other: Version): Int {
        compareValuesBy(this, other, Version::major, Version::minor, Version::patch).let { if (it != 0) return it }
        if (pre.isEmpty() || other.pre.isEmpty()) return other.pre.size.coerceAtMost(1) - pre.size.coerceAtMost(1)
        for ((a, b) in pre.zip(other.pre)) {
            val x = a.toLongOrNull()
            val y = b.toLongOrNull()
            val c = when { x != null && y != null -> x.compareTo(y); x != null -> -1; y != null -> 1; else -> a.compareTo(b) }
            if (c != 0) return c
        }
        return pre.size - other.pre.size
    }

    override fun toString() = "$major.$minor.$patch" + if (pre.isEmpty()) "" else pre.joinToString(".", "-")

    companion object {
        private val pattern = Regex("""[vV]?(\d{1,6})\.(\d{1,6})(?:\.(\d{1,6}))?(?:-([0-9A-Za-z-]{1,20}(?:\.[0-9A-Za-z-]{1,20}){0,5}))?(?:\+[0-9A-Za-z.-]{1,40})?""")

        /** Null for anything that is not a version, so a strange tag can never look like an update. */
        fun parse(tag: String): Version? = pattern.matchEntire(tag.trim())?.groupValues?.let { g ->
            Version(g[1].toInt(), g[2].toInt(), g[3].ifEmpty { "0" }.toInt(), g[4].split('.').filter { it.isNotEmpty() })
        }
    }
}

enum class UpdateProblem(val text: String) {
    OFFLINE("No internet connection."),
    NO_RELEASE("No published release found."),
    LIMITED("Unable to check for updates. GitHub asked us to wait a while."),
    FAILED("Unable to check for updates."),
}

/** What is remembered between checks. A failed check keeps the last good answer but always shows its [problem]. */
data class UpdateInfo(
    val auto: Boolean = true,
    val tag: String = "", val url: String = "", val published: Long = 0, val notes: String = "",
    val checkedAt: Long = 0, val attemptAt: Long = 0, val retryAt: Long = 0,
    val etag: String = "", val dismissed: String = "", val problem: UpdateProblem? = null,
) {
    fun available(installed: String): Boolean {
        val latest = Version.parse(tag) ?: return false
        return latest > (Version.parse(installed) ?: return false)
    }

    fun status(installed: String): String = when {
        problem != null -> problem.text
        checkedAt == 0L -> "Not checked yet."
        available(installed) -> "Update available."
        else -> "You're up to date."
    }

    fun toJson(): JSONObject = JSONObject().put("auto", auto).put("tag", tag).put("url", url).put("published", published).put("notes", notes)
        .put("checkedAt", checkedAt).put("attemptAt", attemptAt).put("retryAt", retryAt).put("etag", etag).put("dismissed", dismissed)
        .put("problem", problem?.name.orEmpty())

    companion object {
        fun fromJson(j: JSONObject?) = if (j == null) UpdateInfo() else UpdateInfo(
            j.optBoolean("auto", true), j.optString("tag"), j.optString("url"), j.optLong("published"), j.optString("notes"),
            j.optLong("checkedAt"), j.optLong("attemptAt"), j.optLong("retryAt"), j.optString("etag"), j.optString("dismissed"),
            UpdateProblem.entries.firstOrNull { it.name == j.optString("problem") })
    }
}

/**
 * Asks GitHub which release is the latest. Sends no token, device details or location, and
 * never downloads or installs anything: the user is only ever shown the release page.
 */
class Updater(
    private val settings: SettingsStore,
    private val repo: String,
    private val installed: String,
    private val online: () -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
    private val fetch: suspend (String, Map<String, String>) -> Reply = Http::get,
) {
    val checking = MutableStateFlow(false)
    val releasesPage = "https://github.com/$repo/releases"

    /** The release page to open: GitHub's own link when it points at our repository, else one built from the tag. */
    fun pageFor(tag: String, link: String): String = link.takeIf(::trusted) ?: if (Version.parse(tag) != null) "$releasesPage/tag/$tag" else releasesPage

    fun trusted(link: String): Boolean = runCatching {
        val u = URI(link)
        u.scheme == "https" && u.host == "github.com" && u.port == -1 && u.userInfo == null &&
            u.normalize().path.startsWith("/$repo/releases/tag/", ignoreCase = true)
    }.getOrDefault(false)

    private fun due(info: UpdateInfo): Boolean {
        val since = now() - info.attemptAt
        // A negative gap means the clock was changed; check again rather than waiting for it to catch up.
        return since < 0 || since >= if (info.problem == null) DAY else HOUR
    }

    /** [manual] checks skip the daily interval but still respect GitHub's limits. */
    suspend fun check(manual: Boolean) {
        val info = settings.value.updates
        if (!manual && (!info.auto || !due(info))) return
        if (!checking.compareAndSet(expect = false, update = true)) return
        try {
            val time = now()
            if (info.retryAt - time in 1..DAY) return save { it.copy(problem = UpdateProblem.LIMITED) }
            if (manual && info.problem == null && time - info.checkedAt in 0..30_000) return
            if (!online()) return save { it.copy(attemptAt = time, problem = UpdateProblem.OFFLINE) }
            val headers = buildMap {
                put("Accept", "application/vnd.github+json")
                put("X-GitHub-Api-Version", "2022-11-28")
                put("User-Agent", "LarpGPS")
                if (info.etag.isNotEmpty() && info.tag.isNotEmpty()) put("If-None-Match", info.etag)
            }
            val reply = fetch("https://api.github.com/repos/$repo/releases/latest", headers)
            save { handle(it.copy(attemptAt = time, retryAt = 0), reply, time) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorLog.add("Updates", e)
            save { it.copy(attemptAt = now(), problem = UpdateProblem.FAILED) }
        } finally {
            checking.value = false
        }
    }

    private fun save(change: (UpdateInfo) -> UpdateInfo) = settings.update { it.copy(updates = change(it.updates)) }

    private fun handle(info: UpdateInfo, reply: Reply, time: Long): UpdateInfo = when (reply.code) {
        200 -> read(info, reply, time)
        304 -> if (info.tag.isEmpty()) info.copy(problem = UpdateProblem.FAILED, etag = "") else info.copy(checkedAt = time, problem = null)
        404 -> info.copy(tag = "", url = "", notes = "", published = 0, etag = "", problem = UpdateProblem.NO_RELEASE)
        403, 429 -> {
            val seconds = reply.header("Retry-After")?.toLongOrNull()
            val reset = reply.header("X-RateLimit-Reset")?.toLongOrNull()?.times(1000)
            val until = if (seconds != null) time + seconds * 1000 else reset ?: (time + HOUR)
            info.copy(problem = UpdateProblem.LIMITED, retryAt = until.coerceIn(time + 60_000, time + DAY))
        }
        else -> info.copy(problem = UpdateProblem.FAILED)
    }

    private fun read(info: UpdateInfo, reply: Reply, time: Long): UpdateInfo {
        val j = runCatching { JSONObject(reply.body) }.getOrNull() ?: return info.copy(problem = UpdateProblem.FAILED, etag = "")
        if (j.optBoolean("draft") || j.optBoolean("prerelease")) return info.copy(problem = UpdateProblem.NO_RELEASE, etag = "")
        val tag = j.optString("tag_name").trim()
        if (Version.parse(tag)?.pre?.isEmpty() != true) return info.copy(problem = UpdateProblem.FAILED, etag = "")
        return info.copy(
            tag = tag, url = pageFor(tag, j.optString("html_url")),
            published = runCatching { Instant.parse(j.optString("published_at")).toEpochMilli() }.getOrDefault(0),
            notes = if (j.isNull("body")) "" else j.optString("body").take(4000),
            checkedAt = time, etag = reply.header("ETag").orEmpty().take(200), problem = null,
        )
    }

    companion object {
        const val HOUR = 3_600_000L
        const val DAY = 24 * HOUR
    }
}
