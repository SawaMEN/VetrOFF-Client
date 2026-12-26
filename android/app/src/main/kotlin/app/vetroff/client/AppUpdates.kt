package app.vetroff.client

import android.content.Context
import app.vetroff.client.core.ClientRelease
import app.vetroff.client.core.ReleaseChannel
import app.vetroff.client.core.ReleaseVersion
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

/** Manual update check against the project's GitHub Releases. Nothing is downloaded or installed. */
internal object AppUpdates {
    sealed interface Result {
        data class Available(val release: ClientRelease) : Result
        data object UpToDate : Result
        data object NoReleases : Result
        data object Failed : Result
    }

    private const val LATEST = "https://api.github.com/repos/SawaMEN/VetrOFF-Client/releases/latest"
    private const val ALL_RELEASES = "https://api.github.com/repos/SawaMEN/VetrOFF-Client/releases?per_page=15"
    const val RELEASES = "https://github.com/SawaMEN/VetrOFF-Client/releases"
    private const val MAX_BYTES = 1_000_000

    fun check(installed: String, channel: ReleaseChannel = ReleaseChannel.STABLE): Result = try {
        val url = if (channel == ReleaseChannel.PRERELEASE) ALL_RELEASES else LATEST
        val connection = URL(url).openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "VetrOFF-Client/$installed")
            when (connection.responseCode) {
                404 -> Result.NoReleases
                200 -> {
                    val body = connection.inputStream.use { stream ->
                        val data = readBounded(stream, MAX_BYTES + 1)
                        if (data.size > MAX_BYTES) throw IOException("Release document is too large")
                        String(data, Charsets.UTF_8)
                    }
                    val release = if (channel == ReleaseChannel.PRERELEASE) {
                        ReleaseVersion.latestFromList(body, channel)
                    } else {
                        ReleaseVersion.latest(body)
                    }
                    when {
                        release == null -> if (channel == ReleaseChannel.PRERELEASE && body.trim() == "[]") Result.NoReleases else Result.Failed
                        ReleaseVersion.newer(installed, release) != null -> Result.Available(release)
                        else -> Result.UpToDate
                    }
                }
                else -> Result.Failed
            }
        } finally {
            connection.disconnect()
        }
    } catch (_: IOException) {
        Result.Failed
    } catch (_: RuntimeException) {
        Result.Failed
    }

    /** Pinned protocol cores bundled with this APK, read from assets/cores.lock.json. */
    fun bundledCores(context: Context): List<Pair<String, String>> = runCatching {
        val text = context.assets.open("cores.lock.json").use { String(it.readBytes(), Charsets.UTF_8) }
        val root = JSONObject(text)
        root.keys().asSequence().map { name ->
            val entry = root.getJSONObject(name)
            name to "${entry.getString("tag")} · ${entry.getString("repository")}"
        }.toList()
    }.getOrDefault(emptyList())

    fun licenses(context: Context): List<String> =
        runCatching { context.assets.list("licenses")?.sorted().orEmpty() }.getOrDefault(emptyList())

    fun license(context: Context, name: String): String? = runCatching {
        require(name.matches(Regex("[A-Za-z0-9._-]+")))
        context.assets.open("licenses/$name").use { String(readBounded(it, 256 * 1024), Charsets.UTF_8) }
    }.getOrNull()

    private fun readBounded(stream: java.io.InputStream, limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (output.size() < limit) {
            val read = stream.read(buffer, 0, minOf(buffer.size, limit - output.size()))
            if (read < 0) break
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }
}
