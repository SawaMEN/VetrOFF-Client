package app.vetroff.client

import app.vetroff.client.core.AuditOptions
import android.content.Intent
import app.vetroff.client.core.ChainConfig
import app.vetroff.client.core.LanProxyConfig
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
    val lanConfig: LanProxyConfig = LanProxyConfig(),
    val chainExit: Profile? = null,
    val dynamicNotification: Boolean = true,
    val audit: AuditOptions = AuditOptions(),
) {
    val autoRecover get() = settings.autoRecover || settings.autoBalance

    companion object {
        fun parse(intent: Intent): TunnelRequest? = runCatching {
            val id = intent.getStringExtra(TunnelService.PROFILE)?.takeIf { it.isNotBlank() } ?: return null
            val name = intent.getStringExtra("profileName").orEmpty()
            val protocol = Protocol.entries.firstOrNull { it.name == intent.getStringExtra("protocol") } ?: return null
            val link = intent.getStringExtra("link")?.takeIf(protocol::accepts) ?: return null
            val upMbps = intent.getIntExtra("hy2UpMbps", 0).takeIf { protocol == Protocol.HYSTERIA && it in 1..10000 }
            val downMbps = intent.getIntExtra("hy2DownMbps", 0).takeIf { protocol == Protocol.HYSTERIA && it in 1..10000 }
            val defaults = TunnelSettings.DEFAULT
            val mtu = intent.getIntExtra("mtu", defaults.mtu)
            val dns4 = intent.getStringExtra("dns4") ?: defaults.dns4
            val dns6 = intent.getStringExtra("dns6") ?: defaults.dns6
            if (mtu !in TunnelSettings.MTU_RANGE || !TunnelSettings.validDns(dns4, false) ||
                !TunnelSettings.validDns(dns6, true)) return null
            val lan = runCatching {
                LanProxyConfig(
                    enabled = intent.getBooleanExtra("lanEnabled", false),
                    port = intent.getIntExtra("lanPort", LanProxyConfig.DEFAULT_PORT),
                    username = intent.getStringExtra("lanUser").orEmpty().ifBlank { LanProxyConfig.DEFAULT_USER },
                    password = intent.getStringExtra("lanPassword").orEmpty(),
                ).validated()
            }.getOrDefault(LanProxyConfig())
            val primary = Profile(id, name, protocol, link, subscription = intent.getStringExtra("subscriptionId").orEmpty(),
                hysteriaUpMbps = upMbps, hysteriaDownMbps = downMbps)
            val exitId = intent.getStringExtra("chainExitId").orEmpty()
            val exitProto = Protocol.entries.firstOrNull { it.name == intent.getStringExtra("chainExitProtocol") }
            val exitLink = intent.getStringExtra("chainExitLink").orEmpty()
            val exitName = intent.getStringExtra("chainExitName").orEmpty()
            val chainExit = if (exitId.isNotBlank() && exitProto != null && exitProto.accepts(exitLink)) {
                Profile(exitId, exitName, exitProto, exitLink).takeIf { ChainConfig.canChain(primary, it) }
            } else null
            if (intent.getBooleanExtra("chainEnabled", false) && chainExit == null) return null
            TunnelRequest(
                profile = primary,
                settings = TunnelSettings(
                    mtu = mtu,
                    dns4 = dns4,
                    dns6 = dns6,
                    autoRecover = intent.getBooleanExtra("autoRecover", false),
                    autoBalance = intent.getBooleanExtra("autoBalance", false),
                    ipv6 = intent.getBooleanExtra("ipv6", true) || protocol == Protocol.VETROFF,
                    vetroffTcpOnly = intent.getBooleanExtra("vetroffTcpOnly", false),
                ),
                include = intent.getBooleanExtra("include", false),
                apps = intent.getStringArrayListExtra("apps").orEmpty().distinct(),
                excludedRoutes = app.vetroff.client.core.RouteExclusions.parse(
                    intent.getStringArrayListExtra("excludedRoutes").orEmpty().joinToString("\n")
                ),
                dnsFilterRules = app.vetroff.client.core.DnsFilterPolicy.rules(
                    intent.getStringExtra("dnsFilterRules").orEmpty()
                ),
                lanConfig = lan,
                chainExit = chainExit,
                audit = AuditOptions.decode(intent.getStringExtra(AuditOptions.KEY)),
                dynamicNotification = intent.getBooleanExtra("dynamicNotification", true),
            )
        }.getOrNull()
    }
}
