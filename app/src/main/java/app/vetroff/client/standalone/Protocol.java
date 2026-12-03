package app.vetroff.client.standalone;

import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.util.Locale;

enum Protocol {
    VETROFF("VetroffProxy", "Ссылка vetroff://"),
    NAIVE("NaiveProxy", "Ссылка naive+https:// или naive+quic://"),
    SUDOKU("Sudoku", "Ссылка sudoku://"),
    HYSTERIA("Hysteria2", "Ссылка hysteria2:// или hy2://"),
    MIERU("Mieru", "Конфигурация клиента JSON");

    final String label;
    final String hint;

    Protocol(String label, String hint) {
        this.label = label;
        this.hint = hint;
    }

    boolean accepts(String value) {
        if (value.isEmpty() || value.length() > 65536) return false;
        if (this == MIERU) {
            try {
                JSONObject config = new JSONObject(value);
                return config.getJSONArray("profiles").length() > 0 && !config.getString("activeProfile").isEmpty();
            } catch (JSONException e) {
                return false;
            }
        }
        try {
            URI uri = URI.create(value);
            String scheme = uri.getScheme();
            if (scheme == null) return false;
            return switch (this) {
                case VETROFF -> value.startsWith("vetroff://") && value.length() > "vetroff://".length();
                case NAIVE -> (scheme.equals("naive+https") || scheme.equals("naive+quic")
                    || scheme.equals("https") || scheme.equals("quic")) && uri.getHost() != null
                    && uri.getRawQuery() == null && (uri.getPath().isEmpty() || uri.getPath().equals("/"));
                case SUDOKU -> value.matches("sudoku://[A-Za-z0-9_-]+");
                case HYSTERIA -> (scheme.equals("hysteria2") || scheme.equals("hy2"))
                    && uri.getRawAuthority() != null && !uri.getRawAuthority().isEmpty();
                case MIERU -> false;
            };
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    String upstreamUrl(String value) {
        int comment = value.indexOf('#');
        String url = comment < 0 ? value : value.substring(0, comment);
        return this == NAIVE && url.startsWith("naive+") ? url.substring("naive+".length()) : url;
    }

    static Protocol stored(String value) {
        try {
            return valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return VETROFF;
        }
    }
}
