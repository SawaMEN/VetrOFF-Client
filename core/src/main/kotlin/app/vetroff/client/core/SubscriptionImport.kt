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
    ): List<Entry> {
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
            return parse(text).ifEmpty { throw IOException("No supported subscription profiles") }
        } finally {
            connection.disconnect()
        }
    }

    fun parse(text: String): List<Entry> {
        if (text.length > MAX_BYTES) return emptyList()
        val body = text.trim().removePrefix("\uFEFF")
        if (Protocol.MIERU.accepts(body)) return listOf(Entry(Protocol.MIERU, Protocol.MIERU.label, body))
        return parseLinks(body).ifEmpty {
            runCatching {
                val compact = body.filterNot(Char::isWhitespace).replace('+', '-').replace('/', '_')
                parseLinks(Base64.getUrlDecoder().decode(compact).toString(Charsets.UTF_8))
            }.getOrDefault(emptyList())
        }
    }

    private fun parseLinks(body: String): List<Entry> =
        body.lineSequence().map(String::trim).distinct().mapNotNull { link ->
            val protocol = when {
                link.startsWith("vetroff://") -> Protocol.VETROFF
                link.startsWith("sudoku://") -> Protocol.SUDOKU
                link.startsWith("naive+") -> Protocol.NAIVE
                else -> Protocol.HYSTERIA
            }
            if (!protocol.accepts(link)) return@mapNotNull null
            val label = URI.create(link).fragment.orEmpty().replace(controls, "").trim().take(120)
            Entry(protocol, label.ifEmpty { protocol.label }, link)
        }.take(MAX_PROFILES).toList()
}
