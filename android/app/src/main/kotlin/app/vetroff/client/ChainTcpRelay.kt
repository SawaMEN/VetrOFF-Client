package app.vetroff.client

import app.vetroff.client.core.ChainConfig
import app.vetroff.client.core.ProxyConfig
import app.vetroff.client.core.ServerLatency
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Loopback TCP-to-SOCKS5 relay used for 2-hop proxy chains.
 * Listens on 127.0.0.1:[localPort] and tunnels every TCP connection through the Entry hop's
 * authenticated local SOCKS5 listener (`127.0.0.1:[entryPort]`) to the Exit hop's [target].
 */
internal class ChainTcpRelay(
    private val entryPort: Int,
    private val entryPassword: String,
    private val target: ChainConfig.ExitTarget,
) : AutoCloseable {
    private val closed = AtomicBoolean(false)
    private val server = ServerSocket(0, 32, InetAddress.getByName(ProxyConfig.HOST))
    private val slots = Semaphore(MAX_CONCURRENT)
    private val activeSockets = CopyOnWriteArraySet<Socket>()
    private val workers = Executors.newCachedThreadPool { r ->
        Thread(r, "vetroff-chain-relay").apply { isDaemon = true }
    }
    private val acceptThread = Thread(::acceptLoop, "vetroff-chain-accept").apply { isDaemon = true }

    val localPort: Int get() = server.localPort
    val running: Boolean get() = !closed.get() && !server.isClosed

    fun start() {
        acceptThread.start()
    }

    private fun acceptLoop() {
        while (!closed.get() && !server.isClosed) {
            val downstream = try {
                server.accept()
            } catch (_: IOException) {
                break
            }
            if (!slots.tryAcquire()) {
                runCatching { downstream.close() }
                continue
            }
            activeSockets.add(downstream)
            workers.execute {
                try {
                    relayConnection(downstream)
                } catch (_: Exception) {
                    // Closed or reset.
                } finally {
                    activeSockets.remove(downstream)
                    runCatching { downstream.close() }
                    slots.release()
                }
            }
        }
    }

    private fun relayConnection(downstream: Socket) {
        downstream.tcpNoDelay = true
        val upstream = dialEntrySocks() ?: return
        activeSockets.add(upstream)
        try {
            val downIn = downstream.getInputStream()
            val downOut = downstream.getOutputStream()
            val upIn = upstream.getInputStream()
            val upOut = upstream.getOutputStream()
            val reverse = workers.submit {
                runCatching {
                    copy(upIn, downOut)
                    runCatching { downstream.shutdownOutput() }
                }
            }
            try {
                copy(downIn, upOut)
                runCatching { upstream.shutdownOutput() }
            } finally {
                runCatching { reverse.get() }
            }
        } finally {
            activeSockets.remove(upstream)
            runCatching { upstream.close() }
        }
    }

    private fun dialEntrySocks(): Socket? = runCatching {
        val socket = Socket()
        socket.tcpNoDelay = true
        socket.connect(InetSocketAddress(ProxyConfig.HOST, entryPort), CONNECT_TIMEOUT_MS)
        socket.soTimeout = CONNECT_TIMEOUT_MS
        ServerLatency.authenticate(socket, ProxyConfig.USER, entryPassword)
        val out = socket.getOutputStream()
        val hostBytes = target.host.toByteArray(StandardCharsets.UTF_8)
        if (hostBytes.size > 255) throw IOException("Exit host too long")
        val req = ByteArray(7 + hostBytes.size)
        req[0] = 0x05; req[1] = 0x01; req[2] = 0x00; req[3] = 0x03
        req[4] = hostBytes.size.toByte()
        System.arraycopy(hostBytes, 0, req, 5, hostBytes.size)
        req[5 + hostBytes.size] = ((target.port ushr 8) and 0xFF).toByte()
        req[6 + hostBytes.size] = (target.port and 0xFF).toByte()
        out.write(req)
        out.flush()
        val inp = socket.getInputStream()
        val reply = readExact(inp, 4)
        if (reply[0].toInt() != 0x05 || reply[1].toInt() != 0x00) throw IOException("Entry SOCKS connect failed")
        when (reply[3].toInt() and 0xFF) {
            0x01 -> readExact(inp, 6)
            0x03 -> {
                val len = inp.read()
                if (len < 0) throw IOException("EOF")
                readExact(inp, len + 2)
            }
            0x04 -> readExact(inp, 18)
            else -> throw IOException("Unknown ATYP")
        }
        socket.soTimeout = 0
        socket
    }.getOrNull()

    private fun readExact(inp: InputStream, n: Int): ByteArray {
        val buf = ByteArray(n)
        var off = 0
        while (off < n) {
            val r = inp.read(buf, off, n - off)
            if (r < 0) throw IOException("EOF")
            off += r
        }
        return buf
    }

    private fun copy(src: InputStream, dst: OutputStream) {
        val buf = ByteArray(16 * 1024)
        while (!closed.get()) {
            val n = src.read(buf)
            if (n < 0) break
            dst.write(buf, 0, n)
            dst.flush()
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { server.close() }
        activeSockets.forEach { runCatching { it.close() } }
        activeSockets.clear()
        workers.shutdownNow()
    }

    companion object {
        private const val MAX_CONCURRENT = 64
        private const val CONNECT_TIMEOUT_MS = 10_000
    }
}
