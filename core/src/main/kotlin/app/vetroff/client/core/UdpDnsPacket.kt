package app.vetroff.client.core

import java.net.InetAddress

/** Only complete, unfragmented IPv4/IPv6 UDP packets addressed to configured DNS resolvers. */
class UdpDnsPacket private constructor(
    private val source: ByteArray,
    private val destination: ByteArray,
    private val sourcePort: Int,
    val resolver: InetAddress,
    val payload: ByteArray,
) {
    fun reply(dns: ByteArray, mtu: Int): ByteArray? {
        val v6 = source.size == 16
        val header = if (v6) 40 else 20
        if (dns.size < 12 || dns.size + header + 8 > mtu) return null
        val result = ByteArray(header + 8 + dns.size)
        val udpSize = dns.size + 8
        if (v6) {
            result[0] = 0x60
            put16(result, 4, udpSize)
            result[6] = 17
            result[7] = 64
            destination.copyInto(result, 8)
            source.copyInto(result, 24)
        } else {
            result[0] = 0x45
            put16(result, 2, result.size)
            result[6] = 0x40
            result[8] = 64
            result[9] = 17
            destination.copyInto(result, 12)
            source.copyInto(result, 16)
            put16(result, 10, checksum(sum(result, 0, 20)))
        }
        put16(result, header, 53)
        put16(result, header + 2, sourcePort)
        put16(result, header + 4, udpSize)
        dns.copyInto(result, header + 8)
        val pseudo = sum(source, 0, source.size) + sum(destination, 0, destination.size) + udpSize + 17
        val check = checksum(pseudo + sum(result, header, udpSize))
        put16(result, header + 6, if (check == 0) 65535 else check)
        return result
    }

    companion object {
        fun parse(bytes: ByteArray, size: Int, resolvers: Set<InetAddress>): UdpDnsPacket? = runCatching {
            require(size in 28..bytes.size)
            val version = (bytes[0].toInt() and 255) ushr 4
            val h: Int
            val start: Int
            val addressSize: Int
            when (version) {
                4 -> {
                    h = (bytes[0].toInt() and 15) * 4
                    require(h in 20..60 && h + 8 <= size && u16(bytes, 2) == size)
                    require(u16(bytes, 6) and 0x3fff == 0 && bytes[9].toInt() == 17)
                    start = 12; addressSize = 4
                }
                6 -> {
                    h = 40
                    require(size >= h + 8 && u16(bytes, 4) + 40 == size && bytes[6].toInt() == 17)
                    start = 8; addressSize = 16
                }
                else -> return null
            }
            val source = bytes.copyOfRange(start, start + addressSize)
            val destination = bytes.copyOfRange(start + addressSize, start + 2 * addressSize)
            val resolver = InetAddress.getByAddress(destination)
            if (resolver !in resolvers || u16(bytes, h + 2) != 53) return null
            require(u16(bytes, h + 4) == size - h && size - h >= 20)
            val sourcePort = u16(bytes, h)
            require(sourcePort > 0)
            UdpDnsPacket(source, destination, sourcePort, resolver, bytes.copyOfRange(h + 8, size))
        }.getOrNull()

        private fun u16(bytes: ByteArray, offset: Int): Int =
            ((bytes[offset].toInt() and 255) shl 8) or (bytes[offset + 1].toInt() and 255)
        private fun put16(bytes: ByteArray, offset: Int, value: Int) {
            bytes[offset] = (value ushr 8).toByte()
            bytes[offset + 1] = value.toByte()
        }
        private fun sum(bytes: ByteArray, offset: Int, size: Int): Int {
            var result = 0
            var i = offset
            while (i + 1 < offset + size) {
                result += u16(bytes, i); i += 2
            }
            if (i < offset + size) result += (bytes[i].toInt() and 255) shl 8
            return result
        }
        private fun checksum(value: Int): Int {
            var sum = value
            while (sum ushr 16 != 0) sum = (sum and 65535) + (sum ushr 16)
            return sum.inv() and 65535
        }
    }
}
