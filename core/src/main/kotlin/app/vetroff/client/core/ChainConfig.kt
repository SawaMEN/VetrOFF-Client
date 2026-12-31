package app.vetroff.client.core

import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/**
 * Compatibility and target extraction for 2-hop proxy chains using the five official cores.
 *
 * - Entry hop (Hop 1): any SOCKS5-exposing core (NaiveProxy, Sudoku, Hysteria2, Mieru).
 * - Exit hop (Hop 2): TCP-transport core whose outbound endpoint can be relayed through
 *   Hop 1's authenticated loopback SOCKS5 without breaking TLS verification:
 *   Sudoku (TCP + AEAD/ECDH, preserving original HTTPMask Host/SNI) and Mieru (TCP profile).
 * - VetroffProxy uses direct TUN AAR and cannot be chained through local SOCKS5.
 * - Hysteria2 uses QUIC/UDP and NaiveProxy dials fixed URL ports; both work as Entry hops.
 */
object ChainConfig {
    data class ExitTarget(val host: String, val port: Int)

    fun canBeEntry(protocol: Protocol): Boolean = protocol != Protocol.VETROFF

    fun canBeExit(profile: Profile): Boolean = extractExitTarget(profile) != null

    fun canChain(entry: Profile, exit: Profile): Boolean =
        entry.id != exit.id &&
            !entry.removedFromSubscription &&
            !exit.removedFromSubscription &&
            canBeEntry(entry.protocol) &&
            canBeExit(exit)

    /** Extracts the remote TCP host:port for a supported exit profile, or null if unsupported. */
    fun extractExitTarget(profile: Profile): ExitTarget? = when (profile.protocol) {
        Protocol.SUDOKU -> extractSudokuTarget(profile.link)
        Protocol.MIERU -> extractMieruTcpTarget(profile.link)
        else -> null
    }

    private fun extractSudokuTarget(link: String): ExitTarget? = runCatching {
        if (!link.startsWith("sudoku://")) return null
        val encoded = link.substringBefore('#').removePrefix("sudoku://")
        val raw = Base64.getUrlDecoder().decode(encoded)
        val obj = JSONObject(String(raw, Charsets.UTF_8))
        val host = obj.optString("h").trim()
        val port = obj.optInt("p", 0)
        if (host.isNotEmpty() && port in 1..65535) ExitTarget(host, port) else null
    }.getOrNull()

    private fun extractMieruTcpTarget(json: String): ExitTarget? = runCatching {
        val root = JSONObject(json)
        val activeName = root.getString("activeProfile")
        val profiles = root.getJSONArray("profiles")
        val active = (0 until profiles.length()).asSequence()
            .map { profiles.getJSONObject(it) }
            .firstOrNull { it.optString("profileName") == activeName }
            ?: return null
        val servers = active.optJSONArray("servers") ?: return null
        if (servers.length() != 1) return null
        val server = servers.getJSONObject(0)
        val host = server.optString("ipAddress").ifBlank { server.optString("domainName") }.trim()
        if (host.isEmpty()) return null
        val bindings = server.optJSONArray("portBindings") ?: return null
        if (bindings.length() != 1) return null
        val binding = bindings.getJSONObject(0)
        val proto = binding.optString("protocol").uppercase()
        val port = binding.optInt("port", 0)
        if (proto == "TCP" && port in 1..65535) ExitTarget(host, port) else null
    }.getOrNull()

    /**
     * Produces the upstream client config for [exit] pointed at the local TCP relay
     * `127.0.0.1:[relayPort]` while listening on `127.0.0.1:[socksPort]`.
     */
    fun createExitProxyConfig(exit: Profile, socksPort: Int, password: String, relayPort: Int): String {
        require(socksPort in 1024..65535 && relayPort in 1024..65535)
        return when (exit.protocol) {
            Protocol.SUDOKU -> JSONObject()
                .put("share", exit.link.substringBefore('#'))
                .put("port", socksPort)
                .put("serverOverride", "${ProxyConfig.HOST}:$relayPort")
                .toString()
            Protocol.MIERU -> rewriteMieruConfig(exit, socksPort, password, relayPort)
            else -> error("Unsupported exit protocol for chaining: ${exit.protocol}")
        }
    }

    private fun rewriteMieruConfig(exit: Profile, socksPort: Int, password: String, relayPort: Int): String {
        val input = JSONObject(exit.link)
        val activeName = input.getString("activeProfile")
        val profiles = input.getJSONArray("profiles")
        val rewritten = JSONArray()
        for (i in 0 until profiles.length()) {
            val item = JSONObject(profiles.getJSONObject(i).toString())
            if (item.optString("profileName") == activeName) {
                val servers = item.getJSONArray("servers")
                val server = JSONObject(servers.getJSONObject(0).toString())
                server.remove("domainName")
                server.put("ipAddress", ProxyConfig.HOST)
                val binding = JSONObject(server.getJSONArray("portBindings").getJSONObject(0).toString())
                binding.remove("portRange")
                binding.put("port", relayPort)
                binding.put("protocol", "TCP")
                server.put("portBindings", JSONArray().put(binding))
                item.put("servers", JSONArray().put(server))
                ProxyConfig.applyMieruOverrides(item, exit)
            }
            rewritten.put(item)
        }
        val auth = JSONObject().put("user", ProxyConfig.USER).put("password", password)
        return JSONObject()
            .put("profiles", rewritten)
            .put("activeProfile", activeName)
            .put("rpcPort", 0)
            .put("socks5Port", socksPort)
            .put("socks5ListenLAN", false)
            .put("socks5Authentication", JSONArray().put(auth))
            .put("advancedSettings", JSONObject().put("noCheckUpdate", true))
            .toString()
    }
}
