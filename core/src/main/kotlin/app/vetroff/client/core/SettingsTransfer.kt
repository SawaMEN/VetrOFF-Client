package app.vetroff.client.core

import org.json.JSONException
import org.json.JSONObject

/**
 * Portable JSON backup/restore for client & tunnel settings (excluding profiles/subscriptions).
 * Supports anonymous export (stripping LAN sharing password) and full export.
 */
data class AppSettingsSnapshot(
    val theme: Int = 0,
    val accent: String = "GRAY",
    val language: String = "SYSTEM",
    val reduceMotion: Boolean = false,
    val haptics: Boolean = true,
    val dynamicNotification: Boolean = true,
    val releaseChannel: ReleaseChannel = ReleaseChannel.STABLE,
    val mtu: Int = 1500,
    val dns4: String = "9.9.9.9",
    val dns6: String = "2620:fe::fe",
    val ipv6: Boolean = true,
    val autoRecover: Boolean = false,
    val autoBalance: Boolean = false,
    val vetroffTcpOnly: Boolean = false,
    val vetroffQuicCongestion: String = "auto",
    val vetroffTcpCongestion: String = "auto",
    val excludedRoutes: List<String> = emptyList(),
    val blockAds: Boolean = false,
    val blockTelemetry: Boolean = false,
    val blockMalware: Boolean = false,
    val dnsCustomRules: String = "",
    val lanEnabled: Boolean = false,
    val lanPort: Int = LanProxyConfig.DEFAULT_PORT,
    val lanUser: String = LanProxyConfig.DEFAULT_USER,
    val lanPassword: String = "",
)

object SettingsTransfer {
    const val MAX_BYTES = 256 * 1024
    private const val FORMAT = "vetroff-client-settings"
    private const val VERSION = 1

    fun encode(snapshot: AppSettingsSnapshot, includeSecrets: Boolean): ByteArray {
        val obj = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("theme", snapshot.theme.coerceIn(0, 3))
            .put("accent", snapshot.accent)
            .put("language", snapshot.language)
            .put("reduceMotion", snapshot.reduceMotion)
            .put("haptics", snapshot.haptics)
            .put("dynamicNotification", snapshot.dynamicNotification)
            .put("releaseChannel", snapshot.releaseChannel.name)
            .put("mtu", snapshot.mtu)
            .put("dns4", snapshot.dns4)
            .put("dns6", snapshot.dns6)
            .put("ipv6", snapshot.ipv6)
            .put("autoRecover", snapshot.autoRecover)
            .put("autoBalance", snapshot.autoBalance)
            .put("vetroffTcpOnly", snapshot.vetroffTcpOnly)
            .put("vetroffQuicCongestion", snapshot.vetroffQuicCongestion)
            .put("vetroffTcpCongestion", snapshot.vetroffTcpCongestion)
            .put("excludedRoutes", snapshot.excludedRoutes.joinToString("\n"))
            .put("blockAds", snapshot.blockAds)
            .put("blockTelemetry", snapshot.blockTelemetry)
            .put("blockMalware", snapshot.blockMalware)
            .put("dnsCustomRules", snapshot.dnsCustomRules)
            .put("lanEnabled", snapshot.lanEnabled)
            .put("lanPort", snapshot.lanPort)
            .put("lanUser", snapshot.lanUser)
            .put("lanPassword", if (includeSecrets) snapshot.lanPassword else "")
        val bytes = obj.toString(2).toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_BYTES) { "Settings document too large" }
        return bytes
    }

    fun decode(document: String): AppSettingsSnapshot {
        val obj = JSONObject(document.removePrefix("\uFEFF"))
        if (obj.optString("format") != FORMAT || obj.optInt("version") != VERSION) {
            throw JSONException("Unsupported settings format")
        }
        val mtu = obj.optInt("mtu", 1500)
        if (mtu !in 1280..1500) throw JSONException("Invalid MTU")
        val dns4 = obj.optString("dns4", "9.9.9.9")
        val dns6 = obj.optString("dns6", "2620:fe::fe")
        if (!DnsAddress.valid(dns4, false) || !DnsAddress.valid(dns6, true)) {
            throw JSONException("Invalid DNS address")
        }
        val routes = runCatching { RouteExclusions.parse(obj.optString("excludedRoutes")) }
            .getOrElse { throw JSONException("Invalid excluded routes") }
            .map { it.toString() }
        val customRules = runCatching { DnsFilterPolicy.rules(obj.optString("dnsCustomRules")) }
            .getOrElse { throw JSONException("Invalid DNS filter rules") }
        val lan = runCatching {
            LanProxyConfig(
                enabled = obj.optBoolean("lanEnabled", false),
                port = obj.optInt("lanPort", LanProxyConfig.DEFAULT_PORT),
                username = obj.optString("lanUser", LanProxyConfig.DEFAULT_USER).ifBlank { LanProxyConfig.DEFAULT_USER },
                password = obj.optString("lanPassword", ""),
            ).validated()
        }.getOrElse { throw JSONException("Invalid LAN proxy settings") }
        val channel = ReleaseChannel.entries.firstOrNull { it.name == obj.optString("releaseChannel") }
            ?: ReleaseChannel.STABLE
        val theme = obj.optInt("theme", 0)
        if (theme !in 0..3) throw JSONException("Invalid theme")
        val language = obj.optString("language", "SYSTEM").takeIf { it in setOf("SYSTEM", "RU", "EN") } ?: "SYSTEM"
        val accent = obj.optString("accent", "GRAY").takeIf { it.matches(Regex("[A-Z_]{2,16}")) } ?: "GRAY"
        return AppSettingsSnapshot(
            theme = theme,
            accent = accent,
            language = language,
            reduceMotion = obj.optBoolean("reduceMotion", false),
            haptics = obj.optBoolean("haptics", true),
            dynamicNotification = obj.optBoolean("dynamicNotification", true),
            releaseChannel = channel,
            mtu = mtu,
            dns4 = dns4,
            dns6 = dns6,
            ipv6 = obj.optBoolean("ipv6", true),
            autoRecover = obj.optBoolean("autoRecover", false),
            autoBalance = obj.optBoolean("autoBalance", false),
            vetroffTcpOnly = obj.optBoolean("vetroffTcpOnly", false),
            vetroffQuicCongestion = VetroffCongestion.quic(obj.optString("vetroffQuicCongestion")),
            vetroffTcpCongestion = VetroffCongestion.tcp(obj.optString("vetroffTcpCongestion")),
            excludedRoutes = routes,
            blockAds = obj.optBoolean("blockAds", false),
            blockTelemetry = obj.optBoolean("blockTelemetry", false),
            blockMalware = obj.optBoolean("blockMalware", false),
            dnsCustomRules = customRules,
            lanEnabled = lan.enabled,
            lanPort = lan.port,
            lanUser = lan.username,
            lanPassword = lan.password,
        )
    }
}
