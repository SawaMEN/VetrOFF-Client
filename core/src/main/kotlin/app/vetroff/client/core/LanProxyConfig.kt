package app.vetroff.client.core

import java.net.URLEncoder

/** Settings for sharing the active SOCKS-backed VPN session over local Wi-Fi / LAN. */
data class LanProxyConfig(
    val enabled: Boolean = false,
    val port: Int = DEFAULT_PORT,
    val username: String = DEFAULT_USER,
    val password: String = "",
) {
    fun validated(): LanProxyConfig {
        require(port in PORT_RANGE) { "Port must be in 1024..65535" }
        require(username.length in 1..64 && username.none { it.isISOControl() || it == ':' || it == '@' || it.isWhitespace() }) {
            "Invalid LAN proxy username"
        }
        require(password.length <= 128 && password.none(Char::isISOControl)) {
            "Invalid LAN proxy password"
        }
        return this
    }

    fun socksUrl(host: String): String = buildUrl("socks5", host)

    fun httpUrl(host: String): String = buildUrl("http", host)

    private fun buildUrl(scheme: String, host: String): String {
        val safeHost = host.trim().ifEmpty { ProxyConfig.HOST }
        val formattedHost = if (':' in safeHost && !safeHost.startsWith("[")) "[$safeHost]" else safeHost
        val auth = if (password.isNotEmpty()) {
            "${encode(username)}:${encode(password)}@"
        } else ""
        return "$scheme://$auth$formattedHost:$port"
    }

    companion object {
        const val DEFAULT_PORT = 10808
        const val DEFAULT_USER = "vetroff"
        val PORT_RANGE = 1024..65535

        fun supported(protocol: Protocol): Boolean = protocol != Protocol.VETROFF

        fun isLocalOnly(host: String?): Boolean {
            val clean = host?.trim().orEmpty()
            return clean.isEmpty() || clean == "127.0.0.1" || clean == "::1" || clean == "0.0.0.0"
        }

        fun isPrivateIpv4(host: String): Boolean {
            val parts = host.split('.')
            if (parts.size != 4) return false
            val octets = parts.map { it.toIntOrNull() ?: return false }
            if (octets.any { it !in 0..255 }) return false
            return octets[0] == 10 ||
                (octets[0] == 172 && octets[1] in 16..31) ||
                (octets[0] == 192 && octets[1] == 168)
        }

        private fun encode(value: String): String =
            URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }
}
