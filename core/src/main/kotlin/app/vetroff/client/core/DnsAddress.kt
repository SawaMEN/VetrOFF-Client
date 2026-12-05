package app.vetroff.client.core

import java.net.Inet6Address

/** Numeric addresses only: use the same parser for DNS and CIDR rules. */
object DnsAddress {
    fun valid(value: String, ipv6: Boolean): Boolean {
        val address = IpRange.numeric(value) ?: return false
        if ((address is Inet6Address) != ipv6) return false
        return !address.isAnyLocalAddress && !address.isLoopbackAddress &&
            !address.isMulticastAddress && !address.isLinkLocalAddress
    }
}
