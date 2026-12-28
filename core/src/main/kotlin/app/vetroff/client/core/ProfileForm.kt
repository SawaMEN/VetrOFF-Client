package app.vetroff.client.core

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64
import org.json.JSONObject

// URI user info is not form data. A literal '+' is part of the credential.
internal fun decodeUserInfo(value: String): String = URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")

/** Structured fields and safe summaries for editing and inspecting profiles of all five protocols. */
object ProfileForm {
    data class HysteriaFields(
        val host: String,
        val port: Int,
        val auth: String,
        val sni: String = "",
        val obfs: String = "",
        val obfsPassword: String = "",
        val pinSha256: String = "",
        val insecure: Boolean = false,
    )

    data class NaiveFields(
        val scheme: String, // "naive+https" or "naive+quic"
        val host: String,
        val port: Int,
        val username: String,
        val password: String,
        val sni: String = "",
    )

    fun parseHysteria(link: String): HysteriaFields? = runCatching {
        val uri = URI.create(link.substringBefore('#'))
        if (uri.scheme !in setOf("hysteria2", "hy2")) return null
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        val port = if (uri.port > 0) uri.port else 443
        val auth = uri.rawUserInfo?.let(::decodeUserInfo).orEmpty()
        val query = parseQuery(uri.rawQuery)
        HysteriaFields(
            host = host,
            port = port,
            auth = auth,
            sni = query["sni"].orEmpty(),
            obfs = query["obfs"].orEmpty(),
            obfsPassword = query["obfs-password"].orEmpty(),
            pinSha256 = query["pinSHA256"].orEmpty(),
            insecure = query["insecure"] == "1" || query["insecure"].equals("true", ignoreCase = true),
        )
    }.getOrNull()

    fun buildHysteria(fields: HysteriaFields, name: String = ""): String {
        val host = fields.host.trim()
        require(host.isNotEmpty() && fields.port in 1..65535) { "Invalid Hysteria2 host or port" }
        val formattedHost = if (':' in host && !host.startsWith("[")) "[$host]" else host
        val authPart = if (fields.auth.isNotEmpty()) "${encode(fields.auth)}@" else ""
        val params = mutableListOf<String>()
        if (fields.sni.isNotBlank()) params.add("sni=${encode(fields.sni.trim())}")
        if (fields.obfs.isNotBlank()) params.add("obfs=${encode(fields.obfs.trim())}")
        if (fields.obfsPassword.isNotBlank()) params.add("obfs-password=${encode(fields.obfsPassword.trim())}")
        if (fields.pinSha256.isNotBlank()) params.add("pinSHA256=${encode(fields.pinSha256.trim())}")
        if (fields.insecure) params.add("insecure=1")
        val query = if (params.isEmpty()) "" else "?" + params.joinToString("&")
        val fragment = if (name.isNotBlank()) "#${encode(name.trim())}" else ""
        return "hysteria2://$authPart$formattedHost:${fields.port}$query$fragment"
    }

    fun parseNaive(link: String): NaiveFields? = runCatching {
        val uri = URI.create(link.substringBefore('#'))
        if (uri.path !in listOf("", "/") || uri.port != -1 && uri.port !in 1..65535 ||
            uri.rawAuthority?.endsWith(':') != false) return null
        val query = parseQuery(uri.rawQuery)
        if (query.keys.any { it !in setOf("sni", "quic", "host", "quic_congestion_control") }) return null
        val quic = when (query["quic"]?.lowercase()) {
            "true", "1" -> true
            "false", "0" -> false
            null -> null
            else -> return null
        }
        val scheme = when (uri.scheme) {
            "naive" -> if (quic == true) "naive+quic" else "naive+https"
            "naive+https", "https" -> if (quic == true) return null else "naive+https"
            "naive+quic", "quic" -> if (quic == false) return null else "naive+quic"
            else -> return null
        }
        val host = uri.host?.takeIf { it.isNotBlank() && '%' !in it } ?: return null
        val sni = query["sni"].orEmpty()
        if (sni.isNotEmpty() && !HysteriaTls.validSni(sni)) return null
        val userInfo = uri.rawUserInfo.orEmpty()
        val user = decodeUserInfo(userInfo.substringBefore(':'))
        val pass = decodeUserInfo(userInfo.substringAfter(':', ""))
        if (user.isEmpty() && pass.isNotEmpty()) return null
        NaiveFields(scheme, host, if (uri.port == -1) 443 else uri.port, user, pass, sni)
    }.getOrNull()

    fun buildNaive(fields: NaiveFields, name: String = ""): String {
        val host = fields.host.trim()
        require(fields.scheme in setOf("naive+https", "naive+quic"))
        require(host.isNotEmpty() && fields.port in 1..65535) { "Invalid NaiveProxy host or port" }
        val formattedHost = if (':' in host && !host.startsWith("[")) "[$host]" else host
        require(fields.username.isNotEmpty() || fields.password.isEmpty())
        require(fields.sni.isEmpty() || HysteriaTls.validSni(fields.sni))
        val query = if (fields.sni.isEmpty()) "" else "?sni=${encode(fields.sni)}"
        val userInfo = when {
            fields.username.isNotEmpty() && fields.password.isNotEmpty() ->
                "${encode(fields.username)}:${encode(fields.password)}@"
            fields.username.isNotEmpty() -> "${encode(fields.username)}@"
            else -> ""
        }
        val fragment = if (name.isNotBlank()) "#${encode(name.trim())}" else ""
        val link = "${fields.scheme}://$userInfo$formattedHost:${fields.port}$query$fragment"
        require(parseNaive(link)?.host == formattedHost)
        return link
    }

    /** Formats a Mieru JSON configuration nicely with 2-space indentation, or returns null if invalid. */
    fun formatMieruJson(json: String): String? = runCatching {
        if (!Protocol.MIERU.accepts(json)) return null
        JSONObject(json).toString(2)
    }.getOrNull()

    /** Returns a non-secret endpoint summary (host:port / transport) for display in Profile Details. */
    fun endpointSummary(profile: Profile): String? = when (profile.protocol) {
        Protocol.HYSTERIA -> parseHysteria(profile.link)?.let {
            "${it.host}:${it.port}" + (if (it.sni.isNotBlank()) " · SNI ${it.sni}" else "")
        }
        Protocol.NAIVE -> parseNaive(profile.link)?.let {
            val proto = if (it.scheme == "naive+quic") "QUIC" else "HTTPS"
            "${it.host}:${it.port} · $proto"
        }
        Protocol.SUDOKU -> runCatching {
            val raw = Base64.getUrlDecoder().decode(profile.link.substringBefore('#').removePrefix("sudoku://"))
            val obj = JSONObject(String(raw, Charsets.UTF_8))
            val host = obj.optString("h")
            val port = obj.optInt("p")
            val aead = obj.optString("e").ifBlank { "chacha20-poly1305" }
            if (host.isNotBlank() && port > 0) "$host:$port · $aead" else null
        }.getOrNull()
        Protocol.MIERU -> runCatching {
            val root = JSONObject(profile.link)
            val active = root.getString("activeProfile")
            val profiles = root.getJSONArray("profiles")
            val entry = (0 until profiles.length()).asSequence().map { profiles.getJSONObject(it) }
                .firstOrNull { it.optString("profileName") == active } ?: return null
            val server = entry.optJSONArray("servers")?.optJSONObject(0) ?: return null
            val host = server.optString("ipAddress").ifBlank { server.optString("domainName") }
            val binding = server.optJSONArray("portBindings")?.optJSONObject(0)
            val port = binding?.optInt("port", 0)?.takeIf { it > 0 }?.toString()
                ?: binding?.optString("portRange").orEmpty()
            val transport = binding?.optString("protocol").orEmpty()
            listOfNotNull(
                if (host.isNotBlank() && port.isNotBlank()) "$host:$port" else host.takeIf { it.isNotBlank() },
                transport.takeIf { it.isNotBlank() },
            ).joinToString(" · ").takeIf { it.isNotBlank() }
        }.getOrNull()
        Protocol.VETROFF -> runCatching {
            val uri = URI.create(profile.link.substringBefore('#'))
            val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
            if (uri.port > 0) "$host:${uri.port}" else host
        }.getOrNull()
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split('&').mapNotNull { pair ->
            if (pair.isEmpty()) return@mapNotNull null
            val eq = pair.indexOf('=')
            if (eq < 0) URLDecoder.decode(pair, "UTF-8") to ""
            else URLDecoder.decode(pair.substring(0, eq), "UTF-8") to URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
        }.toMap()
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
