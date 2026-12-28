package app.vetroff.client.core

import java.net.URI
import java.net.URLDecoder
import org.json.JSONArray
import org.json.JSONObject

/** Simple sharing links use parallel, repeated port and protocol fields. */
object MieruLink {
    fun toJson(value: String): String? = runCatching {
        if (value.length > 65536) return null
        val uri = URI.create(value.substringBefore('#'))
        if (uri.scheme != "mierus" || uri.port != -1 || uri.path !in listOf("", "/")) return null
        val host = uri.host?.removeSurrounding("[", "]") ?: return null
        val auth = uri.rawUserInfo?.split(':', limit = 2) ?: return null
        if (auth.size != 2 || auth.any { it.isEmpty() }) return null
        val user = JSONObject().put("name", decodeUserInfo(auth[0])).put("password", decodeUserInfo(auth[1]))
        val params = uri.rawQuery.orEmpty().split('&').groupBy(
            { URLDecoder.decode(it.substringBefore('='), "UTF-8") },
            { URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") },
        )
        if (params.containsKey("traffic-pattern")) return null // protobuf, not JSON
        val ports = params["port"] ?: return null
        val protocols = params["protocol"] ?: return null
        if (ports.size != protocols.size) return null
        val bindings = JSONArray()
        for ((i, port) in ports.withIndex()) {
            val transport = protocols[i].uppercase()
            if (transport !in setOf("TCP", "UDP")) return null
            val binding = JSONObject().put("protocol", transport)
            val range = port.split('-').map { it.toInt() }
            if (range.size !in 1..2 || range.first() !in 1..65535 || range.last() !in range.first()..65535) return null
            if (range.size == 1) binding.put("port", range.first())
            else binding.put("portRange", range.joinToString("-"))
            bindings.put(binding)
        }
        val server = JSONObject().put(if (IpRange.numeric(host) != null) "ipAddress" else "domainName", host)
            .put("portBindings", bindings)
        fun field(name: String) = params[name]?.firstOrNull()?.takeIf(String::isNotBlank)
        val name = field("profile") ?: "default"
        val profile = JSONObject().put("profileName", name).put("user", user)
            .put("servers", JSONArray().put(server))
        field("mtu")?.let { profile.put("mtu", it.toInt().also { n -> require(n in 1280..1500) }) }
        field("multiplexing")?.let {
            require(it in setOf("MULTIPLEXING_DEFAULT", "MULTIPLEXING_OFF", "MULTIPLEXING_LOW", "MULTIPLEXING_MIDDLE", "MULTIPLEXING_HIGH"))
            profile.put("multiplexing", JSONObject().put("level", it))
        }
        (field("handshake-mode") ?: field("handshakemode"))?.let {
            require(it in setOf("HANDSHAKE_DEFAULT", "HANDSHAKE_STANDARD", "HANDSHAKE_NO_WAIT"))
            profile.put("handshakeMode", it)
        }
        JSONObject().put("profiles", JSONArray().put(profile)).put("activeProfile", name).toString()
    }.getOrNull()
}
