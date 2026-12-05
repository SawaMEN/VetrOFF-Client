package app.vetroff.client

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal object TunnelLog {
    enum class Level(val title: String) {
        INFO("Информация"), ERROR("Ошибка"),
    }

    data class Entry(val time: String, val level: Level, val message: String) {
        fun text(): String = "$time  ${level.title}  $message"
    }

    private val events = ArrayDeque<Entry>()
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.ROOT)
    private var revision = 0L

    @Synchronized
    fun add(event: String, level: Level = Level.INFO) {
        if (events.size == 60) events.removeFirst()
        events.addLast(Entry(clock.format(Date()), level, event))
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
