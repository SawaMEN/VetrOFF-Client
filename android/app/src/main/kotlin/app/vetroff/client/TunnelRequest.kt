package app.vetroff.client

import app.vetroff.client.core.VetroffCongestion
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
            val hy2FastOpen = protocol == Protocol.HYSTERIA && intent.getBooleanExtra("hy2FastOpen", false)
            val hy2Lazy = protocol == Protocol.HYSTERIA && intent.getBooleanExtra("hy2Lazy", false)
            val hy2HopSec = intent.getIntExtra("hy2HopSec", 0).takeIf { protocol == Protocol.HYSTERIA && it in 5..3600 }
            val hy2DisablePmtud = protocol == Protocol.HYSTERIA && intent.getBooleanExtra("hy2DisablePmtud", false)
            val hy2Congestion = intent.getStringExtra("hy2Congestion")
                ?.takeIf { protocol == Protocol.HYSTERIA && it in app.vetroff.client.core.ProtocolOptions.HYSTERIA_CONGESTION }
            val hy2BbrProfile = intent.getStringExtra("hy2BbrProfile")
                ?.takeIf { protocol == Protocol.HYSTERIA && it in app.vetroff.client.core.ProtocolOptions.HYSTERIA_BBR_PROFILES }
            val hy2DisableChromeParrot = protocol == Protocol.HYSTERIA && intent.getBooleanExtra("hy2DisableChromeParrot", false)
            val hy2DisableLossComp = protocol == Protocol.HYSTERIA && intent.getBooleanExtra("hy2DisableLossComp", false)
            val naiveConc = intent.getIntExtra("naiveConc", 0).takeIf { protocol == Protocol.NAIVE && it in 1..4 }
            val naiveNoPq = protocol == Protocol.NAIVE && intent.getBooleanExtra("naiveNoPq", false)
            val naiveHeaders = intent.getStringExtra("naiveHeaders")
                ?.takeIf { protocol == Protocol.NAIVE && it.isNotBlank() && app.vetroff.client.core.ProtocolOptions.validNaiveHeaders(it) }
                ?.let { app.vetroff.client.core.ProtocolOptions.normalizeNaiveHeaders(it) }
            val naiveResolverRules = intent.getStringExtra("naiveResolverRules")
                ?.trim()?.takeIf { protocol == Protocol.NAIVE && it.isNotEmpty() && app.vetroff.client.core.ProtocolOptions.validNaiveHostResolverRules(it) }
            val naiveTunnelTimeout = intent.getIntExtra("naiveTunnelTimeout", 0).takeIf { protocol == Protocol.NAIVE && it in 60..7200 }
            val naiveIdleTimeout = intent.getIntExtra("naiveIdleTimeout", 0).takeIf { protocol == Protocol.NAIVE && it in 30..3600 }
            val mieruMux = intent.getStringExtra("mieruMux")
                ?.takeIf { protocol == Protocol.MIERU && it in app.vetroff.client.core.ProtocolOptions.MIERU_MULTIPLEXING }
            val mieruHandshake = intent.getStringExtra("mieruHandshake")
                ?.takeIf { protocol == Protocol.MIERU && it in app.vetroff.client.core.ProtocolOptions.MIERU_HANDSHAKE_MODES }
            val mieruTcpFragment = when (intent.getIntExtra("mieruTcpFragment", -1)) {
                1 -> true
                0 -> false
                else -> null
            }.takeIf { protocol == Protocol.MIERU }
            val mieruTcpFragmentTarget = intent.getStringExtra("mieruTcpFragmentTarget")
                ?.takeIf { protocol == Protocol.MIERU && it in app.vetroff.client.core.ProtocolOptions.MIERU_TCP_FRAGMENT_TARGETS }
            val mieruLowEntropyMode = intent.getStringExtra("mieruLowEntropyMode")
                ?.takeIf { protocol == Protocol.MIERU && it in app.vetroff.client.core.ProtocolOptions.MIERU_LOW_ENTROPY_MODES }
            val mieruNonceType = intent.getStringExtra("mieruNonceType")
                ?.takeIf { protocol == Protocol.MIERU && it in app.vetroff.client.core.ProtocolOptions.MIERU_NONCE_TYPES }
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
            val primary = Profile(
                id = id,
                name = name,
                protocol = protocol,
                link = link,
                subscription = intent.getStringExtra("subscriptionId").orEmpty(),
                hysteriaUpMbps = upMbps,
                hysteriaDownMbps = downMbps,
                hysteriaFastOpen = hy2FastOpen,
                hysteriaLazy = hy2Lazy,
                hysteriaHopIntervalSec = hy2HopSec,
                hysteriaDisablePmtud = hy2DisablePmtud,
                hysteriaCongestion = hy2Congestion,
                hysteriaBbrProfile = hy2BbrProfile,
                hysteriaDisableChromeParrot = hy2DisableChromeParrot,
                hysteriaDisableLossComp = hy2DisableLossComp,
                naiveConcurrency = naiveConc,
                naiveNoPostQuantum = naiveNoPq,
                naiveExtraHeaders = naiveHeaders,
                naiveHostResolverRules = naiveResolverRules,
                naiveTunnelTimeoutSec = naiveTunnelTimeout,
                naiveIdleTimeoutSec = naiveIdleTimeout,
                mieruMultiplexing = mieruMux,
                mieruHandshakeMode = mieruHandshake,
                mieruTcpFragment = mieruTcpFragment,
                mieruTcpFragmentTarget = mieruTcpFragmentTarget,
                mieruLowEntropyMode = mieruLowEntropyMode,
                mieruNonceType = mieruNonceType,
            )
            val exitId = intent.getStringExtra("chainExitId").orEmpty()
            val exitProto = Protocol.entries.firstOrNull { it.name == intent.getStringExtra("chainExitProtocol") }
            val exitLink = intent.getStringExtra("chainExitLink").orEmpty()
            val exitName = intent.getStringExtra("chainExitName").orEmpty()
            val chainExit = if (exitId.isNotBlank() && exitProto != null && exitProto.accepts(exitLink)) {
                val exitMux = intent.getStringExtra("chainExitMieruMux")
                    ?.takeIf { exitProto == Protocol.MIERU && it in app.vetroff.client.core.ProtocolOptions.MIERU_MULTIPLEXING }
                val exitHs = intent.getStringExtra("chainExitMieruHandshake")
                    ?.takeIf { exitProto == Protocol.MIERU && it in app.vetroff.client.core.ProtocolOptions.MIERU_HANDSHAKE_MODES }
                val exitFrag = when (intent.getIntExtra("chainExitMieruTcpFragment", -1)) {
                    1 -> true
                    0 -> false
                    else -> null
                }.takeIf { exitProto == Protocol.MIERU }
                val exitFragTarget = intent.getStringExtra("chainExitMieruTcpFragmentTarget")
                    ?.takeIf { exitProto == Protocol.MIERU && it in app.vetroff.client.core.ProtocolOptions.MIERU_TCP_FRAGMENT_TARGETS }
                val exitLowEntropy = intent.getStringExtra("chainExitMieruLowEntropyMode")
                    ?.takeIf { exitProto == Protocol.MIERU && it in app.vetroff.client.core.ProtocolOptions.MIERU_LOW_ENTROPY_MODES }
                val exitNonce = intent.getStringExtra("chainExitMieruNonceType")
                    ?.takeIf { exitProto == Protocol.MIERU && it in app.vetroff.client.core.ProtocolOptions.MIERU_NONCE_TYPES }
                Profile(
                    id = exitId,
                    name = exitName,
                    protocol = exitProto,
                    link = exitLink,
                    mieruMultiplexing = exitMux,
                    mieruHandshakeMode = exitHs,
                    mieruTcpFragment = exitFrag,
                    mieruTcpFragmentTarget = exitFragTarget,
                    mieruLowEntropyMode = exitLowEntropy,
                    mieruNonceType = exitNonce,
                ).takeIf { ChainConfig.canChain(primary, it) }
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
                    vetroffQuicCongestion = VetroffCongestion.quic(intent.getStringExtra("vetroffQuicCongestion")),
                    vetroffTcpCongestion = VetroffCongestion.tcp(intent.getStringExtra("vetroffTcpCongestion")),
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
