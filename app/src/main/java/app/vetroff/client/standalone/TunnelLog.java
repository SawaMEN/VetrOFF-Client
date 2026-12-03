package app.vetroff.client.standalone;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

final class TunnelLog {
    private static final ArrayDeque<String> EVENTS = new ArrayDeque<>();

    static synchronized void add(String event) {
        if (EVENTS.size() == 60) EVENTS.removeFirst();
        String time = new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date());
        EVENTS.addLast(time + "  " + event);
    }

    static synchronized String text() {
        return EVENTS.isEmpty() ? "Событий подключения пока нет." : String.join("\n", EVENTS);
    }
}
