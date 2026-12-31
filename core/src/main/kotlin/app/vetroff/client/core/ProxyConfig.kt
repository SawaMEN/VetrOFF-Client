package app.vetroff.client.core

import java.net.URLDecoder
import org.json.JSONArray
import org.json.JSONObject

/**
 * Configuration of the upstream proxy clients. Each platform supplies a local port
 * and temporary credentials, then starts its own copy of the binary.
 */
object ProxyConfig {
    const val HOST = "127.0.0.1"
    const val USER = "vetroff"

    fun create(profile: Profile, port: Int, password: String): String {
        require(port in 1024..65535)
        val address = "$HOST:$port"
        return when (profile.protocol) {
            Protocol.NAIVE -> {
                val fields = requireNotNull(ProfileForm.parseNaive(profile.link))
                val tlsHost = fields.sni.ifEmpty { fields.host }
                // Chromium uses the proxy URL hostname for certificate checks. Resolve only
                // that hostname to the advertised address, without overriding destination DNS.
                val url = ProfileForm.buildNaive(fields.copy(host = tlsHost, sni = "")).removePrefix("naive+")
                JSONObject().put("listen", "socks://$USER:$password@$address").put("proxy", url).apply {
                    val rules = listOfNotNull(
                        if (!tlsHost.equals(fields.host, ignoreCase = true)) "MAP $tlsHost ${fields.host}" else null,
                        profile.naiveHostResolverRules?.trim()?.takeIf { it.isNotEmpty() },
                    )
                    if (rules.isNotEmpty()) put("host-resolver-rules", rules.joinToString(", "))
                    profile.naiveConcurrency?.takeIf { it in 2..4 }?.let { put("insecure-concurrency", it) }
                    if (profile.naiveNoPostQuantum) put("no-post-quantum", true)
                    ProtocolOptions.normalizeNaiveHeaders(profile.naiveExtraHeaders)?.let { put("extra-headers", it) }
                    profile.naiveTunnelTimeoutSec?.let { put("tunnel-timeout", it) }
                    profile.naiveIdleTimeoutSec?.let { put("idle-timeout", it) }
                }
            }
            Protocol.HYSTERIA -> {
                val socks = JSONObject().put("listen", address).put("username", USER).put("password", password)
                val serverUri = normalizeHysteriaMport(profile.protocol.upstreamUrl(HysteriaTls.effectiveLink(profile)))
                JSONObject().put("server", serverUri).put("socks5", socks).apply {
                    if (profile.hysteriaUpMbps != null || profile.hysteriaDownMbps != null || profile.hysteriaDisableLossComp) {
                        val bw = JSONObject()
                        profile.hysteriaUpMbps?.let { bw.put("up", "$it mbps") }
                        profile.hysteriaDownMbps?.let { bw.put("down", "$it mbps") }
                        if (profile.hysteriaDisableLossComp) bw.put("disableLossCompensation", true)
                        put("bandwidth", bw)
                    }
                    if (profile.hysteriaCongestion != null || profile.hysteriaBbrProfile != null) {
                        val congType = profile.hysteriaCongestion ?: "bbr"
                        val cong = JSONObject().put("type", congType)
                        if (congType == "bbr" && profile.hysteriaBbrProfile != null) {
                            cong.put("bbrProfile", profile.hysteriaBbrProfile)
                        }
                        put("congestion", cong)
                    }
                    if (profile.hysteriaFastOpen) put("fastOpen", true)
                    if (profile.hysteriaLazy) put("lazy", true)
                    profile.hysteriaHopIntervalSec?.let { sec ->
                        put("transport", JSONObject().put("type", "udp").put("udp", JSONObject().put("hopInterval", "${sec}s")))
                    }
                    if (profile.hysteriaDisablePmtud || profile.hysteriaDisableChromeParrot) {
                        val quic = JSONObject()
                        if (profile.hysteriaDisablePmtud) quic.put("disablePathMTUDiscovery", true)
                        if (profile.hysteriaDisableChromeParrot) quic.put("disableChromeParrot", true)
                        put("quic", quic)
                    }
                }
            }
            Protocol.SUDOKU -> JSONObject().put("share", profile.link.substringBefore('#')).put("port", port)
            Protocol.MIERU -> buildMieruConfig(profile, port, password)
            Protocol.VETROFF -> error("VetroffProxy uses a platform TUN adapter")
        }.toString()
    }

    /**
     * Hysteria2 v2.14.1's parseURI() reads port-hopping ranges from the URI authority
     * (`host:20000-50000`) and ignores `?mport=...`. Translate `?mport=...` into the
     * authority host:port when present so port hopping works natively with the official binary.
     */
    internal fun normalizeHysteriaMport(uriStr: String): String {
        val qIdx = uriStr.indexOf('?')
        if (qIdx < 0) return uriStr
        val rawQuery = uriStr.substring(qIdx + 1)
        var mport: String? = null
        val kept = mutableListOf<String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isEmpty()) continue
            val key = runCatching { URLDecoder.decode(pair.substringBefore('='), "UTF-8") }.getOrDefault("")
            if (key == "mport") {
                val value = runCatching { URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8") }.getOrDefault("").trim()
                if (value.isNotEmpty() && value.all { it.isDigit() || it == '-' || it == ',' }) {
                    mport = value
                }
            } else {
                kept.add(pair)
            }
        }
        val range = mport ?: return uriStr
        val beforeQuery = uriStr.substring(0, qIdx)
        val schemeEnd = beforeQuery.indexOf("://")
        if (schemeEnd < 0) return uriStr
        val schemePrefix = beforeQuery.substring(0, schemeEnd + 3)
        val afterScheme = beforeQuery.substring(schemeEnd + 3)
        val pathIdx = afterScheme.indexOf('/')
        val authority = if (pathIdx >= 0) afterScheme.substring(0, pathIdx) else afterScheme
        val path = if (pathIdx >= 0) afterScheme.substring(pathIdx) else ""
        val atIdx = authority.lastIndexOf('@')
        val userPart = if (atIdx >= 0) authority.substring(0, atIdx + 1) else ""
        val hostPort = if (atIdx >= 0) authority.substring(atIdx + 1) else authority
        val host = when {
            hostPort.startsWith("[") -> {
                val close = hostPort.indexOf(']')
                if (close < 0) return uriStr
                hostPort.substring(0, close + 1)
            }
            ':' in hostPort -> hostPort.substringBefore(':')
            else -> hostPort
        }
        if (host.isEmpty()) return uriStr
        val querySuffix = if (kept.isEmpty()) "" else "?" + kept.joinToString("&")
        return "$schemePrefix$userPart$host:$range$path$querySuffix"
    }

    internal fun applyMieruOverrides(activeItem: JSONObject, profile: Profile) {
        profile.mieruMultiplexing?.let { level ->
            activeItem.put("multiplexing", JSONObject().put("level", level))
        }
        profile.mieruHandshakeMode?.let { mode ->
            activeItem.put("handshakeMode", mode)
        }
        val needTrafficPattern = profile.mieruTcpFragment != null ||
            profile.mieruTcpFragmentTarget != null ||
            profile.mieruLowEntropyMode != null ||
            profile.mieruNonceType != null
        if (needTrafficPattern) {
            val pattern = activeItem.optJSONObject("trafficPattern")
                ?.let { JSONObject(it.toString()) } ?: JSONObject()
            if (profile.mieruTcpFragment != null || profile.mieruTcpFragmentTarget != null) {
                val fragment = pattern.optJSONObject("tcpFragment")
                    ?.let { JSONObject(it.toString()) } ?: JSONObject()
                profile.mieruTcpFragment?.let { fragment.put("enable", it) }
                profile.mieruTcpFragmentTarget?.let { fragment.put("target", it) }
                pattern.put("tcpFragment", fragment)
            }
            profile.mieruLowEntropyMode?.let { mode ->
                val lowEntropy = pattern.optJSONObject("lowEntropy")
                    ?.let { JSONObject(it.toString()) } ?: JSONObject()
                lowEntropy.put("mode", mode)
                pattern.put("lowEntropy", lowEntropy)
            }
            profile.mieruNonceType?.let { type ->
                val nonce = pattern.optJSONObject("nonce")
                    ?.let { JSONObject(it.toString()) } ?: JSONObject()
                nonce.put("type", type)
                pattern.put("nonce", nonce)
            }
            activeItem.put("trafficPattern", pattern)
        }
    }

    private fun buildMieruConfig(profile: Profile, port: Int, password: String): JSONObject {
        val input = JSONObject(profile.link)
        val activeName = input.getString("activeProfile")
        val sourceProfiles = input.getJSONArray("profiles")
        val profilesOut = JSONArray()
        for (i in 0 until sourceProfiles.length()) {
            val item = JSONObject(sourceProfiles.getJSONObject(i).toString())
            if (item.optString("profileName") == activeName) {
                applyMieruOverrides(item, profile)
            }
            profilesOut.put(item)
        }
        val auth = JSONObject().put("user", USER).put("password", password)
        return JSONObject().put("profiles", profilesOut)
            .put("activeProfile", activeName)
            .put("rpcPort", 0).put("socks5Port", port).put("socks5ListenLAN", false)
            .put("socks5Authentication", JSONArray().put(auth))
            .put("advancedSettings", JSONObject().put("noCheckUpdate", true))
    }
}
