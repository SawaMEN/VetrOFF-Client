package app.vetroff.client.core

import org.json.JSONObject

/** Display only fields from ClientSnapshot. A selected HTTP route is not proof of Internet access. */
data class VetroffStatus(
    val closed: Boolean,
    val transport: String?,
    val lastRoute: String?,
    val security: String?,
    val browser: String?,
    val tcp: Int?,
    val udp: Int?,
    val pending: Int?,
    val limit: Int?,
    val networkChanges: Int?,
) {
    companion object {
        private val firefox = Regex("firefox-[0-9]{2,3}(?:\\.[0-9]{1,3}){0,2}")

        fun parse(json: String?): VetroffStatus? = runCatching {
            if (json.isNullOrBlank() || json.length > 32_768) return null
            val root = JSONObject(json)
            val info = root.optJSONObject("transport") ?: return null
            fun JSONObject.count(key: String) = optInt(key, -1).takeIf { it >= 0 }
            val transport = when (info.optString("transport")) {
                "h2-connect" -> "HTTP/2 CONNECT"
                "h3-connect" -> "HTTP/3 CONNECT"
                "h2-post" -> "HTTP/2 POST"
                "h3-post" -> "HTTP/3 POST"
                "wss" -> "WebSocket (WSS)"
                "xhttp-stream-up" -> "XHTTP Stream Up"
                "xhttp-stream-one" -> "XHTTP Stream One"
                "xhttp-packet-up" -> "XHTTP Packet Up"
                else -> null
            }
            val route = when (info.optString("state")) {
                "h2-selected" -> "HTTP/2"
                "h3-selected" -> "HTTP/3"
                else -> null
            }
            val security = when (info.optString("security")) {
                "tls" -> "TLS"
                "reality" -> "REALITY"
                else -> null
            }
            val backend = when (info.optString("tls_backend")) {
                "nss" -> "Mozilla NSS"
                "go" -> "Go TLS"
                else -> null
            }
            val browser = info.optString("browser_profile").takeIf(firefox::matches)?.replace("firefox-", "Firefox ")
            VetroffStatus(
                root.optBoolean("closed"), transport, route,
                security?.let { listOfNotNull(it, backend).joinToString(" · ") },
                browser, root.count("tcp_connections"), root.count("udp_connections"),
                root.count("pending"), root.count("limit")?.takeIf { it > 0 }, info.count("network_changes"),
            )
        }.getOrNull()
    }
}
