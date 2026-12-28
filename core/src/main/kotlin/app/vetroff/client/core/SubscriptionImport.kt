package app.vetroff.client.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.net.URL
import java.util.concurrent.TimeUnit
import java.util.Base64
import javax.net.ssl.HttpsURLConnection

object SubscriptionImport {
    data class Entry(val protocol: Protocol, val name: String, val link: String)
    data class Response(val profiles: List<Entry>, val usage: SubscriptionUsage?)
    data class Batch(
        val entries: List<Entry> = emptyList(),
        val repeated: Int = 0,
        val unrecognized: Int = 0,
        val limited: Boolean = false,
    )

    private const val MAX_BYTES = 1024 * 1024
    private const val MAX_PROFILES = 200
    private val controls = Regex("[\\p{Cntrl}\\p{Cf}]")

    fun acceptsUrl(text: String): Boolean = runCatching {
        val uri = URI.create(text)
        uri.scheme == "https" && uri.host != null && uri.userInfo == null && uri.fragment == null
    }.getOrDefault(false)

    fun fetch(
        url: String,
        openConnection: (URL) -> HttpsURLConnection = { it.openConnection() as HttpsURLConnection },
    ): Response {
        if (!acceptsUrl(url)) throw IOException("Invalid subscription URL")
        val connection = openConnection(URI.create(url).toURL())
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(25)
        connection.connectTimeout = 10000
        connection.readTimeout = 10000
        connection.instanceFollowRedirects = false
        try {
            if (connection.responseCode != 200) throw IOException("Subscription unavailable")
            val text = connection.inputStream.use { input ->
                val data = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    if (Thread.currentThread().isInterrupted || System.nanoTime() >= deadline) {
                        throw IOException("Subscription request cancelled or timed out")
                    }
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (data.size() + count > MAX_BYTES) throw IOException("Subscription too large")
                    data.write(buffer, 0, count)
                }
                data.toByteArray().toString(Charsets.UTF_8)
            }
            val profiles = parse(text).ifEmpty { throw IOException("No supported subscription profiles") }
            return Response(profiles, SubscriptionUsage.parse(connection.getHeaderField("subscription-userinfo")))
        } finally {
            connection.disconnect()
        }
    }

    fun parse(text: String): List<Entry> = parseBatch(text).entries

    fun parseBatch(text: String): Batch {
        if (text.length > MAX_BYTES) return Batch()
        val body = text.trim().removePrefix("\uFEFF").trimStart()
        val plain = parseBody(body)
        if (plain.entries.isNotEmpty()) return plain
        val compact = body.filterNot(Char::isWhitespace).replace('+', '-').replace('/', '_')
        val decoded = runCatching { Base64.getUrlDecoder().decode(compact).toString(Charsets.UTF_8) }.getOrNull()
        return decoded?.let(::parseBody)?.takeIf { it.entries.isNotEmpty() } ?: plain
    }

    private fun parseBody(body: String): Batch {
        if (Protocol.MIERU.accepts(body)) return Batch(listOf(Entry(Protocol.MIERU, Protocol.MIERU.label, body)))
        val entries = mutableListOf<Entry>()
        val seen = mutableSetOf<String>()
        var repeated = 0
        var unrecognized = 0
        for (line in body.lineSequence()) {
            val raw = line.trim()
            if (raw.isEmpty()) continue
            val link = if (raw.startsWith("mierus://")) MieruLink.toJson(raw) else raw
            if (link == null) {
                unrecognized++
                continue
            }
            val protocol = when {
                link.startsWith("vetroff://") -> Protocol.VETROFF
                link.startsWith("sudoku://") -> Protocol.SUDOKU
                link.startsWith("naive+") || link.startsWith("naive://") -> Protocol.NAIVE
                link.startsWith("{") -> Protocol.MIERU
                else -> Protocol.HYSTERIA
            }
            if (!protocol.accepts(link)) {
                unrecognized++
                continue
            }
            if (!seen.add(link)) {
                repeated++
                continue
            }
            if (entries.size == MAX_PROFILES) return Batch(entries, repeated, unrecognized, limited = true)
            val label = if (raw.startsWith("{")) "" else runCatching {
                decodeUserInfo(raw.substringAfter('#', ""))
            }.getOrDefault("").replace(controls, "").trim().take(120)
            entries += Entry(protocol, label.ifEmpty { protocol.label }, link)
        }
        return Batch(entries, repeated, unrecognized)
    }
}
