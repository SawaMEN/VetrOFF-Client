package app.vetroff.client.core

import java.net.URI
import org.json.JSONObject

enum class Protocol(val label: String) {
    VETROFF("VetroffProxy"),
    NAIVE("NaiveProxy"),
    SUDOKU("Sudoku"),
    HYSTERIA("Hysteria2"),
    MIERU("Mieru");

    fun accepts(value: String): Boolean {
        if (value.isEmpty() || value.length > 65536) return false
        if (this == MIERU) return runCatching {
            val config = JSONObject(value)
            config.getJSONArray("profiles").length() > 0 && config.getString("activeProfile").isNotEmpty()
        }.getOrDefault(false)
        val uri = runCatching { URI.create(value) }.getOrNull() ?: return false
        return when (this) {
            VETROFF -> value.startsWith("vetroff://") && value.length > "vetroff://".length
            NAIVE -> uri.scheme in naiveSchemes && uri.host != null &&
                uri.rawQuery == null && (uri.path.isEmpty() || uri.path == "/")
            SUDOKU -> sudokuLink.matches(value)
            HYSTERIA -> uri.scheme in hysteriaSchemes && !uri.rawAuthority.isNullOrEmpty()
            MIERU -> false
        }
    }

    fun upstreamUrl(value: String): String {
        val url = value.substringBefore('#')
        return if (this == NAIVE) url.removePrefix("naive+") else url
    }

    companion object {
        private val naiveSchemes = setOf("naive+https", "naive+quic", "https", "quic")
        private val hysteriaSchemes = setOf("hysteria2", "hy2")
        private val sudokuLink = Regex("sudoku://[A-Za-z0-9_-]+")

        fun stored(value: String): Protocol = entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: VETROFF
    }
}
