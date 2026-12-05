package app.vetroff.client.core

/** Protocol capabilities and the exact Android routes/DNS selected for a session. */
data class TunnelRoutePlan(
    val ipv6: Boolean,
    val dns: List<String>,
    val exclusions: RouteExclusions.Plan,
) {
    companion object {
        const val TUN_IPV4 = "198.18.0.1"
        const val TUN_IPV6 = "fd00:1822::1"
        const val NAIVE_DNS = "198.18.0.2"

        fun create(protocol: Protocol, requestedIpv6: Boolean, dns4: String, dns6: String,
                   excluded: List<IpRange>, supportsExclusions: Boolean, lockdown: Boolean): TunnelRoutePlan {
            require(DnsAddress.valid(dns4, false) && DnsAddress.valid(dns6, true))
            val ipv6 = requestedIpv6 || protocol == Protocol.VETROFF
            val dns = when {
                protocol == Protocol.NAIVE -> listOf(NAIVE_DNS)
                ipv6 -> listOf(dns4, dns6)
                else -> listOf(dns4)
            }
            return TunnelRoutePlan(ipv6, dns,
                RouteExclusions.plan(excluded, ipv6, dns, supportsExclusions, lockdown))
        }
    }
}
