package app.vetroff.client.core

import java.net.InetAddress
import java.net.Inet6Address

/** Numeric addresses only: never resolve a hostname or permit zone identifiers. */
object DnsAddress {
    fun valid(value: String, ipv6: Boolean): Boolean {
        if (value.length !in 1..45) return false
        val address = try {
            if (ipv6) {
                if (':' !in value || value.any { it !in "0123456789abcdefABCDEF:." }) return false
                InetAddress.getByName(value).takeIf { it is Inet6Address } ?: return false
            } else {
                val parts = value.split('.')
                if (parts.size != 4 || parts.any { part ->
                        part.isEmpty() || part.length > 3 || part.any { it !in '0'..'9' } ||
                            (part.length > 1 && part.startsWith('0')) || (part.toIntOrNull() ?: -1) !in 0..255
                    }) return false
                InetAddress.getByAddress(parts.map { it.toInt().toByte() }.toByteArray())
            }
        } catch (_: java.net.UnknownHostException) {
            return false
        }
        return !address.isAnyLocalAddress && !address.isLoopbackAddress &&
            !address.isMulticastAddress && !address.isLinkLocalAddress
    }
}
