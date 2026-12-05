package app.vetroff.client.core

import java.net.Inet6Address
import java.net.InetAddress

/** Numeric CIDR only; never resolve host names. */
data class IpRange private constructor(val address: InetAddress, val length: Int) {
    val ipv6 get() = address is Inet6Address

    fun contains(other: InetAddress): Boolean =
        other.address.size == address.address.size && mask(other.address, length).contentEquals(address.address)

    fun overlaps(other: IpRange): Boolean = contains(other.address) || other.contains(address)

    override fun toString(): String = "${address.hostAddress}/$length"

    companion object {
        internal fun numeric(value: String): InetAddress? = runCatching {
            if (value.length !in 1..45) return null
            if (':' in value) {
                if (value.any { it !in "0123456789abcdefABCDEF:." }) return null
                InetAddress.getByName(value).takeIf { it is Inet6Address }
            } else {
                val parts = value.split('.')
                if (parts.size != 4 || parts.any { part ->
                        part.isEmpty() || part.length > 3 || part.any { it !in '0'..'9' } ||
                            (part.length > 1 && part.startsWith('0')) || (part.toIntOrNull() ?: -1) !in 0..255
                    }) return null
                InetAddress.getByAddress(parts.map { it.toInt().toByte() }.toByteArray())
            }
        }.getOrNull()

        fun parse(value: String): IpRange? {
            val parts = value.split('/')
            if (parts.size != 2 || parts[1].isEmpty() || parts[1].any { it !in '0'..'9' }) return null
            val address = numeric(parts[0]) ?: return null
            val length = parts[1].toIntOrNull() ?: return null
            if (length !in 1..(address.address.size * 8)) return null
            return IpRange(InetAddress.getByAddress(mask(address.address, length)), length)
        }

        private fun mask(bytes: ByteArray, length: Int): ByteArray = ByteArray(bytes.size) { i ->
            val bits = (length - i * 8).coerceIn(0, 8)
            (bytes[i].toInt() and (0xff shl (8 - bits))).toByte()
        }
    }
}

object RouteExclusions {
    const val LIMIT = 128
    private val protected = listOf("198.18.0.0/15", "fd00:1822::/64").map { checkNotNull(IpRange.parse(it)) }

    fun parse(text: String): List<IpRange> {
        require(text.length <= 8192) { "Too many route characters" }
        val lines = text.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
        require(lines.size <= LIMIT) { "Too many routes" }
        return lines.map { line ->
            val range = requireNotNull(IpRange.parse(line)) { "Invalid CIDR: $line" }
            require(protected.none(range::overlaps)) { "Reserved tunnel range: $line" }
            range
        }.distinct()
    }

    /** Never exclude the active DNS resolver or enable a disabled IP family. */
    fun effective(ranges: List<IpRange>, ipv6: Boolean, dns: List<String>, supported: Boolean,
                  lockdown: Boolean): List<IpRange> {
        if (!supported || lockdown) return emptyList()
        val resolvers = dns.map { requireNotNull(IpRange.numeric(it)) }
        return ranges.filter { range ->
            (!range.ipv6 || ipv6) && protected.none(range::overlaps) && resolvers.none(range::contains)
        }
    }
}
