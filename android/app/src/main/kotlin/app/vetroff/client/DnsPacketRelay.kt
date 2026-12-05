package app.vetroff.client

import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import app.vetroff.client.core.DnsHandler
import app.vetroff.client.core.DnsWire
import app.vetroff.client.core.UdpDnsPacket
import java.io.FileDescriptor
import java.net.InetAddress
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Experimental packet relay. A datagram socket pair preserves packet boundaries for HEV.
 * Only ordinary UDP DNS to the configured resolvers is intercepted; other traffic stays on HEV.
 */
internal class DnsPacketRelay(private val tun: ParcelFileDescriptor,
                              private val peer: FileDescriptor,
                              private val bridge: ParcelFileDescriptor,
                              private val mtu: Int,
                              private val handlers: Map<InetAddress, DnsHandler>) : AutoCloseable {
    private val replies = ArrayBlockingQueue<ByteArray>(64)
    private val workers = ThreadPoolExecutor(2, 2, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(32))
    @Volatile private var closed = false
    @Volatile private var failed = false
    private val thread = Thread(::loop, "VetrOFF-DnsRelay")

    val bridgeFd get() = bridge.fd
    val running get() = !closed && !failed && thread.isAlive

    fun start() { thread.start() }

    private fun loop() {
        val input = ByteArray(65535)
        val fds = arrayOf(
            StructPollfd().apply { fd = tun.fileDescriptor; events = OsConstants.POLLIN.toShort() },
            StructPollfd().apply { fd = peer; events = OsConstants.POLLIN.toShort() }
        )
        try {
            while (!closed) {
                repeat(32) {
                    val response = replies.poll() ?: return@repeat
                    write(tun.fileDescriptor, response, response.size)
                }
                Os.poll(fds, 50)
                for (i in fds.indices) {
                    val events = fds[i].revents.toInt()
                    if (events and (OsConstants.POLLERR or OsConstants.POLLHUP or OsConstants.POLLNVAL) != 0) {
                        throw java.io.IOException("Packet relay descriptor failed")
                    }
                    if (events and OsConstants.POLLIN == 0) continue
                    val count = try {
                        Os.read(fds[i].fd, input, 0, input.size)
                    } catch (e: ErrnoException) {
                        if (e.errno == OsConstants.EAGAIN || e.errno == OsConstants.EINTR) continue
                        throw e
                    }
                    if (count <= 0) throw java.io.IOException("Packet relay closed")
                    if (i == 1) {
                        write(tun.fileDescriptor, input, count)
                    } else {
                        val dns = UdpDnsPacket.parse(input, count, handlers.keys)
                        if (dns == null) write(peer, input, count) else submit(dns)
                    }
                }
            }
        } catch (_: Exception) {
            if (!closed) {
                failed = true
                TunnelLog.add("Экспериментальный DNS-мост остановился", TunnelLog.Level.ERROR)
            }
        } finally {
            workers.shutdownNow()
        }
    }

    private fun submit(packet: UdpDnsPacket) {
        try {
            workers.execute {
                val query = DnsWire.query(packet.payload) ?: return@execute
                val response = try {
                    checkNotNull(handlers[packet.resolver]).handle(packet.payload)
                } catch (_: Exception) {
                    DnsWire.failure(packet.payload, query)
                }
                val reply = packet.reply(response, mtu)
                    ?: packet.reply(DnsWire.truncated(packet.payload, query), mtu)
                if (reply != null && !closed) replies.offer(reply)
            }
        } catch (_: RejectedExecutionException) {
            // Bounded queue: the client resolver may retry. Never bypass via a direct socket.
        }
    }

    private fun write(fd: FileDescriptor, packet: ByteArray, size: Int) {
        try {
            if (Os.write(fd, packet, 0, size) != size) throw java.io.IOException("Partial packet write")
        } catch (e: ErrnoException) {
            if (e.errno != OsConstants.EAGAIN && e.errno != OsConstants.EINTR) throw e
            // Match normal packet loss semantics under congestion; do not block the relay.
        }
    }

    override fun close() {
        closed = true
        workers.shutdownNow()
        thread.join(1000)
        check(!thread.isAlive) { "DNS packet relay did not stop" }
        replies.clear()
        try { bridge.close() } finally {
            try { Os.close(peer) } finally { tun.close() }
        }
    }

    companion object {
        fun create(descriptor: ParcelFileDescriptor, mtu: Int,
                   handlers: Map<InetAddress, DnsHandler>): DnsPacketRelay {
            val peer = FileDescriptor()
            val native = FileDescriptor()
            var tun: ParcelFileDescriptor? = null
            var bridge: ParcelFileDescriptor? = null
            try {
                Os.socketpair(OsConstants.AF_UNIX, OsConstants.SOCK_DGRAM, 0, peer, native)
                Os.fcntlInt(peer, OsConstants.F_SETFL, OsConstants.O_NONBLOCK)
                tun = ParcelFileDescriptor.dup(descriptor.fileDescriptor)
                bridge = ParcelFileDescriptor.dup(native)
                return DnsPacketRelay(tun, peer, bridge, mtu, handlers)
            } catch (e: Exception) {
                runCatching { tun?.close() }
                runCatching { bridge?.close() }
                runCatching { Os.close(peer) }
                throw e
            } finally {
                runCatching { Os.close(native) }
            }
        }
    }
}
