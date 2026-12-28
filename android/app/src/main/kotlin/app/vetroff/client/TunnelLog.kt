package app.vetroff.client

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal object TunnelLog {
    enum class Level(val title: String) {
        DEBUG("Отладка"),
        INFO("Информация"),
        WARN("Предупреждение"),
        ERROR("Ошибка"),
    }

    enum class Source(val title: String) {
        VPN("VPN"),
        CORE("Ядро"),
        DNS("DNS"),
        LAN("LAN"),
        SUBSCRIPTION("Подписки"),
        APP("Клиент"),
    }

    data class Entry(
        val time: String,
        val level: Level,
        val source: Source,
        val message: String,
    ) {
        fun text(): String = "$time  [${source.title}]  ${level.title}  $message"
    }

    private const val CAPACITY = 300
    private val events = ArrayDeque<Entry>(CAPACITY)
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.ROOT)
    private var revision = 0L

    private val credentialPattern = Regex(
        """((?:vetroff|mierus|naive|naive\+https|naive\+quic|https|quic|hysteria2|hy2|socks5?|http)://)[^\s"'<>@]+@""",
        RegexOption.IGNORE_CASE,
    )
    private val sudokuPattern = Regex("""sudoku://[A-Za-z0-9_-]+""", RegexOption.IGNORE_CASE)
    private val secretFieldPattern = Regex(
        """("(?:password|pass|auth|token|key|secret|obfs-password)"\s*:\s*")[^"]*(")""",
        RegexOption.IGNORE_CASE,
    )

    fun sanitize(raw: String): String {
        val trimmed = raw.trim().take(400)
        if (trimmed.isEmpty()) return ""
        return trimmed
            .replace(credentialPattern, "$1***@")
            .replace(sudokuPattern, "sudoku://***")
            .replace(secretFieldPattern, "$1***$2")
    }

    @Synchronized
    fun add(event: String, level: Level = Level.INFO, source: Source = Source.VPN) {
        val clean = sanitize(event)
        if (clean.isEmpty()) return
        if (events.size >= CAPACITY) events.removeFirst()
        events.addLast(Entry(clock.format(Date()), level, source, clean))
        revision++
    }

    @Synchronized
    fun snapshot(): List<Entry> = events.toList()

    @Synchronized
    fun snapshotSince(knownRevision: Long): Pair<Long, List<Entry>?> =
        revision to if (revision == knownRevision) null else events.toList()

    @Synchronized
    fun clear() {
        events.clear()
        revision++
    }
}
