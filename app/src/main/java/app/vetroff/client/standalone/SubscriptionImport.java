package app.vetroff.client.standalone;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.net.ssl.HttpsURLConnection;

final class SubscriptionImport {
    record Entry(Protocol protocol, String name, String link) {}

    private static final int MAX_BYTES = 1024 * 1024;
    private static final int MAX_PROFILES = 200;

    static boolean acceptsUrl(String text) {
        try {
            URI uri = URI.create(text);
            return "https".equals(uri.getScheme()) && uri.getHost() != null
                && uri.getUserInfo() == null && uri.getFragment() == null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    static List<Entry> fetch(String url) throws IOException {
        if (!acceptsUrl(url)) throw new IOException("Invalid subscription URL");
        HttpsURLConnection connection = (HttpsURLConnection) URI.create(url).toURL().openConnection();
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(10000);
        connection.setInstanceFollowRedirects(false);
        try {
            if (connection.getResponseCode() != 200) throw new IOException("Subscription unavailable");
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream data = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                for (int count; (count = input.read(buffer)) != -1;) {
                    if (data.size() + count > MAX_BYTES) throw new IOException("Subscription too large");
                    data.write(buffer, 0, count);
                }
                List<Entry> profiles = parse(new String(data.toByteArray(), StandardCharsets.UTF_8));
                if (profiles.isEmpty()) throw new IOException("No supported subscription profiles");
                return profiles;
            }
        } finally {
            connection.disconnect();
        }
    }

    static List<Entry> parse(String text) {
        if (text.length() > MAX_BYTES) return Collections.emptyList();
        String body = text.trim();
        if (Protocol.MIERU.accepts(body)) {
            return Collections.singletonList(new Entry(Protocol.MIERU, Protocol.MIERU.label, body));
        }
        List<Entry> entries = parseLinks(body);
        if (!entries.isEmpty()) return entries;
        try {
            String compact = body.replaceAll("\\s", "");
            byte[] decoded = Base64.getUrlDecoder().decode(compact.replace('+', '-').replace('/', '_'));
            return parseLinks(new String(decoded, StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            return Collections.emptyList();
        }
    }

    private static List<Entry> parseLinks(String body) {
        List<Entry> entries = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String line : body.split("\\r?\\n")) {
            String link = line.trim();
            Protocol protocol = fromShareLink(link);
            if (protocol == null || !seen.add(link)) continue;
            entries.add(new Entry(protocol, profileName(protocol, link), link));
            if (entries.size() == MAX_PROFILES) break;
        }
        return entries;
    }

    private static Protocol fromShareLink(String link) {
        if (link.startsWith("vetroff://") && Protocol.VETROFF.accepts(link)) return Protocol.VETROFF;
        if (link.startsWith("sudoku://") && Protocol.SUDOKU.accepts(link)) return Protocol.SUDOKU;
        if (Protocol.HYSTERIA.accepts(link)) return Protocol.HYSTERIA;
        if (link.startsWith("naive+") && Protocol.NAIVE.accepts(link)) return Protocol.NAIVE;
        return null;
    }

    private static String profileName(Protocol protocol, String link) {
        URI uri = URI.create(link);
        String label = uri.getFragment();
        if (label == null || label.trim().isEmpty()) return protocol.label;
        String cleaned = label.replaceAll("[\\p{Cntrl}\\p{Cf}]", "").trim();
        if (cleaned.isEmpty()) return protocol.label;
        return cleaned.substring(0, Math.min(120, cleaned.length()));
    }
}
