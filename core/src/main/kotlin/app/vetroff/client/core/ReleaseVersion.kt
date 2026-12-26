package app.vetroff.client.core

import org.json.JSONArray
import org.json.JSONObject

enum class ReleaseChannel { STABLE, PRERELEASE }

/** Release published on GitHub for the client. Only https://github.com pages are accepted. */
data class ClientRelease(val version: String, val page: String, val prerelease: Boolean = false)

object ReleaseVersion {
    private val pattern = Regex("v?(\\d{1,6})(?:\\.(\\d{1,6})){0,3}(?:-[A-Za-z0-9.]+)?")

    /** Numeric components of a version such as "0.7.32" or "v0.7.32"; null for anything else. */
    fun parse(value: String): List<Int>? = parseWithSuffix(value)?.takeIf { it.second == null }?.first

    /** Parses numeric components and optional pre-release suffix. */
    fun parseWithSuffix(value: String): Pair<List<Int>, String?>? {
        val text = value.trim()
        if (!pattern.matches(text)) return null
        val clean = text.removePrefix("v")
        val dash = clean.indexOf('-')
        val core = if (dash >= 0) clean.substring(0, dash) else clean
        val suffix = if (dash >= 0) clean.substring(dash + 1) else null
        return core.split('.').map(String::toInt) to suffix
    }

    /** Positive when [left] is newer than [right]; missing components count as zero. */
    fun compare(left: List<Int>, right: List<Int>): Int {
        for (index in 0 until maxOf(left.size, right.size)) {
            val difference = left.getOrElse(index) { 0 }.compareTo(right.getOrElse(index) { 0 })
            if (difference != 0) return difference
        }
        return 0
    }

    private fun parseReleaseObject(root: JSONObject, allowPrerelease: Boolean): ClientRelease? = runCatching {
        if (root.optBoolean("draft")) return null
        val pre = root.optBoolean("prerelease")
        if (pre && !allowPrerelease) return null
        val tag = root.getString("tag_name")
        val page = root.getString("html_url")
        val parsed = if (allowPrerelease) parseWithSuffix(tag) else parse(tag)?.let { it to null }
        if (parsed == null || !page.startsWith("https://github.com/")) return null
        ClientRelease(tag.removePrefix("v"), page, pre)
    }.getOrNull()

    /** Parses the GitHub "latest release" document. Drafts, pre-releases and foreign links are rejected. */
    fun latest(json: String): ClientRelease? = runCatching {
        if (json.length > 1_000_000) return null
        parseReleaseObject(JSONObject(json), allowPrerelease = false)
    }.getOrNull()

    /** Parses GitHub releases list and returns the newest release matching [channel]. */
    fun latestFromList(json: String, channel: ReleaseChannel): ClientRelease? = runCatching {
        if (json.length > 1_000_000) return null
        val items = JSONArray(json)
        val allowPre = channel == ReleaseChannel.PRERELEASE
        var best: ClientRelease? = null
        for (i in 0 until items.length()) {
            val candidate = parseReleaseObject(items.getJSONObject(i), allowPre) ?: continue
            if (best == null || isNewerVersion(candidate.version, best.version)) best = candidate
        }
        best
    }.getOrNull()

    private fun isNewerVersion(candidate: String, current: String): Boolean {
        val (candNum, candPre) = parseWithSuffix(candidate) ?: return false
        val (curNum, curPre) = parseWithSuffix(current) ?: return false
        val cmp = compare(candNum, curNum)
        if (cmp != 0) return cmp > 0
        if (curPre != null && candPre == null) return true
        if (curPre == null && candPre != null) return false
        return if (curPre != null && candPre != null) candPre > curPre else false
    }

    /** The release when it is strictly newer than [installed]; otherwise null. */
    fun newer(installed: String, release: ClientRelease?): ClientRelease? {
        if (release == null) return null
        return release.takeIf { isNewerVersion(it.version, installed) }
    }
}
