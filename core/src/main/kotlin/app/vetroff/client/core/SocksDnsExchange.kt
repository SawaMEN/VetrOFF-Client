package app.vetroff.client.core

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** DNS over TCP through an authenticated local SOCKS5 listener; never connect directly to DNS. */
class SocksDnsExchange(private val port: Int, private val username: String, private val password: String,
                       resolver: String, private val timeoutMillis: Long = 5000) : DnsExchange {
    private val address = requireNotNull(IpRange.numeric(resolver)).also {
        require(DnsAddress.valid(resolver, it.address.size == 16))
    }.address

    init { require(port in 1..65535 && timeoutMillis in 100..30000) }

    override fun exchange(packet: ByteArray): ByteArray {
        require(packet.size in 12..65535)
        Socket().use { socket ->
            val timeout = deadlines.schedule({ runCatching { socket.close() }; Unit }, timeoutMillis, TimeUnit.MILLISECONDS)
            try {
                socket.soTimeout = timeoutMillis.toInt()
                socket.connect(InetSocketAddress(ProxyConfig.HOST, port), timeoutMillis.toInt())
                ServerLatency.authenticate(socket, username, password)
                val output = DataOutputStream(socket.getOutputStream())
                val input = DataInputStream(socket.getInputStream())
                output.write(byteArrayOf(5, 1, 0, if (address.size == 4) 1 else 4))
                output.write(address)
                output.writeShort(53)
                output.flush()
                if (input.readUnsignedByte() != 5 || input.readUnsignedByte() != 0 ||
                    input.readUnsignedByte() != 0) throw IOException("SOCKS DNS connect failed")
                val addressSize = when (input.readUnsignedByte()) {
                    1 -> 4
                    3 -> input.readUnsignedByte()
                    4 -> 16
                    else -> throw IOException("Invalid SOCKS address")
                }
                input.readFully(ByteArray(addressSize + 2))
                output.writeShort(packet.size)
                output.write(packet)
                output.flush()
                val size = input.readUnsignedShort()
                if (size < 12) throw IOException("Truncated DNS response")
                return ByteArray(size).also(input::readFully)
            } finally {
                timeout.cancel(false)
            }
        }
    }

    companion object {
        private val deadlines by lazy {
            ScheduledThreadPoolExecutor(1) { task ->
                Thread(task, "DnsExchangeDeadline").apply { isDaemon = true }
            }.apply { removeOnCancelPolicy = true }
        }
    }
}
