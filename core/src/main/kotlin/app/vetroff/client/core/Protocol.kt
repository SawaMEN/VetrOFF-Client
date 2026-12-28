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
            val profiles = config.getJSONArray("profiles")
            val active = config.getString("activeProfile")
            active.isNotBlank() && (0 until profiles.length()).any {
                val entry = profiles.getJSONObject(it)
                entry.optString("profileName") == active && entry.getJSONArray("servers").length() > 0
            }
        }.getOrDefault(false)
        val uri = runCatching { URI.create(value.substringBefore('#')) }.getOrNull() ?: return false
        return when (this) {
            VETROFF -> value.startsWith("vetroff://") && value.length > "vetroff://".length
            NAIVE -> ProfileForm.parseNaive(value) != null
            SUDOKU -> sudokuLink.matches(value.substringBefore('#'))
            HYSTERIA -> uri.scheme in hysteriaSchemes && !uri.rawAuthority.isNullOrEmpty()
            MIERU -> false
        }
    }

    fun upstreamUrl(value: String): String {
        val url = value.substringBefore('#')
        if (this != NAIVE) return url
        val fields = requireNotNull(ProfileForm.parseNaive(url))
        return ProfileForm.buildNaive(fields).removePrefix("naive+")
    }

    companion object {
        private val hysteriaSchemes = setOf("hysteria2", "hy2")
        private val sudokuLink = Regex("sudoku://[A-Za-z0-9_-]+")

        fun stored(value: String): Protocol = entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: VETROFF
    }
}
