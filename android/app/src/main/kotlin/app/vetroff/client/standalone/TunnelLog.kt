package app.vetroff.client.standalone

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal object TunnelLog {
    private val events = ArrayDeque<String>()

    @Synchronized
    fun add(event: String) {
        if (events.size == 60) events.removeFirst()
        val time = SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date())
        events.addLast("$time  $event")
    }

    @Synchronized
    fun text(): String = events.joinToString("\n").ifEmpty { "Событий подключения пока нет." }
}
