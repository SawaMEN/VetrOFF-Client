package app.vetroff.client

import android.content.Context
import app.vetroff.client.core.DnsAddress

internal data class TunnelSettings(val mtu: Int, val dns4: String, val dns6: String, val autoRecover: Boolean = false, val ipv6: Boolean = true) {
    companion object {
        val MTU_RANGE = 1280..1500
        val DEFAULT = TunnelSettings(1500, "9.9.9.9", "2620:fe::fe")

        fun validDns(value: String, ipv6: Boolean): Boolean = DnsAddress.valid(value, ipv6)
    }
}

internal class TunnelSettingsStore(context: Context) {
    private val preferences = context.getSharedPreferences("tunnel", Context.MODE_PRIVATE)

    fun read(): TunnelSettings {
        val default = TunnelSettings.DEFAULT
        return TunnelSettings(
            preferences.getInt("mtu", default.mtu).takeIf { it in TunnelSettings.MTU_RANGE } ?: default.mtu,
            preferences.getString("dns4", null)?.takeIf { TunnelSettings.validDns(it, false) } ?: default.dns4,
            preferences.getString("dns6", null)?.takeIf { TunnelSettings.validDns(it, true) } ?: default.dns6,
            preferences.getBoolean("autoRecover", false),
            preferences.getBoolean("ipv6", true),
        )
    }

    fun excludedRoutes(): List<app.vetroff.client.core.IpRange> = runCatching {
        app.vetroff.client.core.RouteExclusions.parse(preferences.getString("excludedRoutes", "").orEmpty())
    }.getOrDefault(emptyList())

    fun saveExcludedRoutes(ranges: List<app.vetroff.client.core.IpRange>) {
        val text = ranges.joinToString("\n")
        val validated = app.vetroff.client.core.RouteExclusions.parse(text)
        preferences.edit().putString("excludedRoutes", validated.joinToString("\n")).apply()
    }

    fun dnsFilterRules(): String = runCatching {
        app.vetroff.client.core.DnsFilterPolicy.rules(preferences.getString("dnsFilterRules", "").orEmpty())
    }.getOrDefault("")

    fun saveDnsFilterRules(text: String) {
        preferences.edit().putString("dnsFilterRules", app.vetroff.client.core.DnsFilterPolicy.rules(text)).apply()
    }

    fun save(settings: TunnelSettings) {
        preferences.edit().putInt("mtu", settings.mtu)
            .putString("dns4", settings.dns4).putString("dns6", settings.dns6)
            .putBoolean("autoRecover", settings.autoRecover).putBoolean("ipv6", settings.ipv6).apply()
    }
}
