package app.vetroff.client.core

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
            Protocol.NAIVE -> JSONObject().put("listen", "socks://$USER:$password@$address")
                .put("proxy", profile.protocol.upstreamUrl(profile.link))
            Protocol.HYSTERIA -> {
                val socks = JSONObject().put("listen", address).put("username", USER).put("password", password)
                JSONObject().put("server", profile.protocol.upstreamUrl(HysteriaTls.effectiveLink(profile))).put("socks5", socks).apply {
                    if (profile.hysteriaUpMbps != null || profile.hysteriaDownMbps != null) {
                        val bw = JSONObject()
                        profile.hysteriaUpMbps?.let { bw.put("up", "$it mbps") }
                        profile.hysteriaDownMbps?.let { bw.put("down", "$it mbps") }
                        put("bandwidth", bw)
                    }
                }
            }
            Protocol.SUDOKU -> JSONObject().put("share", profile.link).put("port", port)
            Protocol.MIERU -> {
                val input = JSONObject(profile.link)
                val auth = JSONObject().put("user", USER).put("password", password)
                JSONObject().put("profiles", input.getJSONArray("profiles"))
                    .put("activeProfile", input.getString("activeProfile"))
                    .put("rpcPort", 0).put("socks5Port", port).put("socks5ListenLAN", false)
                    .put("socks5Authentication", JSONArray().put(auth))
            }
            Protocol.VETROFF -> error("VetroffProxy uses a platform TUN adapter")
        }.toString()
    }
}
