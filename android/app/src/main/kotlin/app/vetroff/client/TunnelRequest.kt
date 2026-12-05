package app.vetroff.client

import android.content.Intent
import app.vetroff.client.core.Profile
import app.vetroff.client.core.Protocol

/** Immutable, validated arguments for a VPN session, reused unchanged on recovery. */
internal data class TunnelRequest(
    val profile: Profile,
    val settings: TunnelSettings,
    val include: Boolean,
    val apps: List<String>,
    val excludedRoutes: List<app.vetroff.client.core.IpRange>,
    val dnsFilterRules: String,
) {
    val autoRecover get() = settings.autoRecover

    companion object {
        fun parse(intent: Intent): TunnelRequest? = runCatching {
            val id = intent.getStringExtra(TunnelService.PROFILE)?.takeIf { it.isNotBlank() } ?: return null
            val protocol = Protocol.entries.firstOrNull { it.name == intent.getStringExtra("protocol") } ?: return null
            val link = intent.getStringExtra("link")?.takeIf(protocol::accepts) ?: return null
            val defaults = TunnelSettings.DEFAULT
            val mtu = intent.getIntExtra("mtu", defaults.mtu)
            val dns4 = intent.getStringExtra("dns4") ?: defaults.dns4
            val dns6 = intent.getStringExtra("dns6") ?: defaults.dns6
            if (mtu !in TunnelSettings.MTU_RANGE || !TunnelSettings.validDns(dns4, false) ||
                !TunnelSettings.validDns(dns6, true)) return null
            TunnelRequest(Profile(id, "", protocol, link),
                TunnelSettings(mtu, dns4, dns6, intent.getBooleanExtra("autoRecover", false),
                    intent.getBooleanExtra("ipv6", true) || protocol == Protocol.VETROFF),
                intent.getBooleanExtra("include", false),
                intent.getStringArrayListExtra("apps").orEmpty().distinct(),
                app.vetroff.client.core.RouteExclusions.parse(
                    intent.getStringArrayListExtra("excludedRoutes").orEmpty().joinToString("\n")),
                app.vetroff.client.core.DnsFilterPolicy.rules(intent.getStringExtra("dnsFilterRules").orEmpty()))
        }.getOrNull()
    }
}
