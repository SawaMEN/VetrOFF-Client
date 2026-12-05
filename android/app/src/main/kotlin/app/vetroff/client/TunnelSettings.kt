package app.vetroff.client

import android.content.Context
import android.net.InetAddresses
import java.net.Inet4Address
import java.net.Inet6Address

internal data class TunnelSettings(val mtu: Int, val dns4: String, val dns6: String, val autoRecover: Boolean = false, val ipv6: Boolean = true) {
    companion object {
        val MTU_RANGE = 1280..1500
        val DEFAULT = TunnelSettings(1500, "9.9.9.9", "2620:fe::fe")

        fun validDns(value: String, ipv6: Boolean): Boolean {
            if ('%' in value) return false
            val address = try {
                InetAddresses.parseNumericAddress(value)
            } catch (_: IllegalArgumentException) {
                return false
            }
            val familyMatches = if (ipv6) address is Inet6Address else address is Inet4Address
            return familyMatches && !address.isAnyLocalAddress && !address.isLoopbackAddress &&
                !address.isMulticastAddress && !address.isLinkLocalAddress
        }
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

    fun save(settings: TunnelSettings) {
        preferences.edit().putInt("mtu", settings.mtu)
            .putString("dns4", settings.dns4).putString("dns6", settings.dns6)
            .putBoolean("autoRecover", settings.autoRecover).putBoolean("ipv6", settings.ipv6).apply()
    }
}
