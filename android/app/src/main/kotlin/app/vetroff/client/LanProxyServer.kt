package app.vetroff.client

import app.vetroff.client.core.LanProxyConfig
import app.vetroff.client.core.ProxyConfig
import app.vetroff.client.core.ServerLatency
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean

internal object LanNetworkInfo {
    /** Detects a reachable non-loopback private IPv4 address (preferring Wi-Fi / hotspot interfaces). */
    fun detectHostIp(): String? = runCatching {
        val candidates = mutableListOf<Pair<Int, String>>()
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
        while (interfaces.hasMoreElements()) {
            val iface = interfaces.nextElement()
            if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
            val name = iface.name.orEmpty().lowercase()
            if (name.startsWith("tun") || name.startsWith("ppp") || name.startsWith("rmnet") || name.startsWith("ccmni")) continue
            val priority = when {
                name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("softap") -> 0
                name.startsWith("wlan") -> 1
                name.startsWith("eth") || name.startsWith("rndis") || name.startsWith("usb") -> 2
                else -> 3
            }
            val addrs = iface.inetAddresses
            while (addrs.hasMoreElements()) {
                val addr = addrs.nextElement()
                if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                    val host = addr.hostAddress ?: continue
                    if (LanProxyConfig.isPrivateIpv4(host)) candidates.add(priority to host)
                }
            }
        }
        candidates.minByOrNull { it.first }?.second
    }.getOrNull()
}

/**
 * Bounded mixed SOCKS5 + HTTP/HTTPS CONNECT proxy server on 0.0.0.0:[config.port] for local Wi-Fi/LAN sharing.
 * Every accepted connection is forwarded through the active session's authenticated local SOCKS5 listener.
 */
internal class LanProxyServer(
    private val config: LanProxyConfig,
    private val upstreamPort: Int,
    private val upstreamPassword: String,
) : AutoCloseable {
    private val closed = AtomicBoolean(false)
    private val server = ServerSocket().apply {
        reuseAddress = true
        bind(InetSocketAddress(InetAddress.getByName("0.0.0.0"), config.port), 32)
    }
    private val slots = Semaphore(MAX_CONNECTIONS)
    private val activeSockets = CopyOnWriteArraySet<Socket>()
    private val workers = Executors.newCachedThreadPool { r ->
        Thread(r, "vetroff-lan-worker").apply { isDaemon = true }
    }
    private val acceptThread = Thread(::acceptLoop, "vetroff-lan-accept").apply { isDaemon = true }

    val running: Boolean get() = !closed.get() && !server.isClosed

    fun start() {
        acceptThread.start()
        TunnelLog.add("Локальный прокси LAN запущен на порту ${config.port}", TunnelLog.Level.INFO, TunnelLog.Source.LAN)
    }

    private fun acceptLoop() {
        while (!closed.get() && !server.isClosed) {
            val client = try {
                server.accept()
            } catch (_: IOException) {
                break
            }
            if (!slots.tryAcquire()) {
                runCatching { client.close() }
                continue
            }
            activeSockets.add(client)
            workers.execute {
                try {
                    handleClient(client)
                } catch (_: Exception) {
                    // Normal client disconnect or malformed handshake.
                } finally {
                    activeSockets.remove(client)
                    runCatching { client.close() }
                    slots.release()
                }
            }
        }
    }

    private fun handleClient(client: Socket) {
        client.soTimeout = HANDSHAKE_TIMEOUT_MS
        client.tcpNoDelay = true
        val input = BufferedInputStream(client.getInputStream(), 4096)
        val output = client.getOutputStream()
        input.mark(1)
        val first = input.read()
        if (first < 0) return
        input.reset()
        if (first == 0x05) handleSocks5(client, input, output)
        else handleHttp(client, input, output)
    }

    private fun handleSocks5(client: Socket, input: InputStream, output: OutputStream) {
        val ver = input.read()
        val nMethods = input.read()
        if (ver != 0x05 || nMethods <= 0 || nMethods > 255) return
        val methods = readExact(input, nMethods)
        val requireAuth = config.password.isNotEmpty()
        if (requireAuth) {
            if (!methods.contains(0x02.toByte())) {
                output.write(byteArrayOf(0x05, 0xFF.toByte()))
                output.flush()
                return
            }
            output.write(byteArrayOf(0x05, 0x02))
            output.flush()
            val authVer = input.read()
            val uLen = input.read()
            if (authVer != 0x01 || uLen !in 0..255) return
            val user = String(readExact(input, uLen), StandardCharsets.UTF_8)
            val pLen = input.read()
            if (pLen !in 0..255) return
            val pass = String(readExact(input, pLen), StandardCharsets.UTF_8)
            if (!credentialsMatch(user, pass)) {
                output.write(byteArrayOf(0x01, 0x01))
                output.flush()
                return
            }
            output.write(byteArrayOf(0x01, 0x00))
            output.flush()
        } else {
            if (!methods.contains(0x00.toByte())) {
                output.write(byteArrayOf(0x05, 0xFF.toByte()))
                output.flush()
                return
            }
            output.write(byteArrayOf(0x05, 0x00))
            output.flush()
        }

        val header = readExact(input, 4)
        if (header[0].toInt() != 0x05 || header[1].toInt() != 0x01) {
            output.write(byteArrayOf(0x05, 0x07, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
            output.flush()
            return
        }
        val (host, port) = when (header[3].toInt() and 0xFF) {
            0x01 -> {
                val addr = InetAddress.getByAddress(readExact(input, 4)).hostAddress!!
                addr to readPort(input)
            }
            0x03 -> {
                val len = input.read()
                if (len !in 1..255) return
                String(readExact(input, len), StandardCharsets.UTF_8) to readPort(input)
            }
            0x04 -> {
                val addr = InetAddress.getByAddress(readExact(input, 16)).hostAddress!!
                addr to readPort(input)
            }
            else -> {
                output.write(byteArrayOf(0x05, 0x08, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                output.flush()
                return
            }
        }
        val upstream = dialUpstreamSocks(host, port)
        if (upstream == null) {
            output.write(byteArrayOf(0x05, 0x05, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
            output.flush()
            return
        }
        activeSockets.add(upstream)
        try {
            output.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
            output.flush()
            client.soTimeout = IDLE_TIMEOUT_MS
            upstream.soTimeout = IDLE_TIMEOUT_MS
            pipeBidirectional(input, output, upstream)
        } finally {
            activeSockets.remove(upstream)
            runCatching { upstream.close() }
        }
    }

    private fun handleHttp(client: Socket, input: BufferedInputStream, output: OutputStream) {
        val requestLine = readLine(input) ?: return
        val parts = requestLine.split(' ')
        if (parts.size < 3) return
        val method = parts[0]
        val target = parts[1]
        val httpVersion = parts[2]
        val headers = mutableListOf<Pair<String, String>>()
        var proxyAuth: String? = null
        while (true) {
            val line = readLine(input) ?: return
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0) {
                val key = line.substring(0, colon).trim()
                val value = line.substring(colon + 1).trim()
                if (key.equals("Proxy-Authorization", ignoreCase = true)) proxyAuth = value
                else if (!key.equals("Proxy-Connection", ignoreCase = true)) headers.add(key to value)
            }
            if (headers.size > 64) return
        }
        if (config.password.isNotEmpty() && !verifyBasicAuth(proxyAuth)) {
            output.write(
                ("HTTP/1.1 407 Proxy Authentication Required\r\n" +
                    "Proxy-Authenticate: Basic realm=\"VetrOFF\"\r\n" +
                    "Content-Length: 0\r\nConnection: close\r\n\r\n").toByteArray(StandardCharsets.US_ASCII)
            )
            output.flush()
            return
        }
        if (method.equals("CONNECT", ignoreCase = true)) {
            val (host, port) = parseHostPort(target, 443) ?: return
            val upstream = dialUpstreamSocks(host, port)
            if (upstream == null) {
                output.write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                output.flush()
                return
            }
            activeSockets.add(upstream)
            try {
                output.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(StandardCharsets.US_ASCII))
                output.flush()
                client.soTimeout = IDLE_TIMEOUT_MS
                upstream.soTimeout = IDLE_TIMEOUT_MS
                pipeBidirectional(input, output, upstream)
            } finally {
                activeSockets.remove(upstream)
                runCatching { upstream.close() }
            }
        } else {
            val uri = runCatching { URI.create(target) }.getOrNull() ?: return
            val host = uri.host ?: return
            val port = if (uri.port > 0) uri.port else 80
            val path = buildString {
                append(uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/")
                uri.rawQuery?.let { append('?').append(it) }
            }
            val upstream = dialUpstreamSocks(host, port)
            if (upstream == null) {
                output.write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                output.flush()
                return
            }
            activeSockets.add(upstream)
            try {
                val rebuilt = buildString {
                    append("$method $path $httpVersion\r\n")
                    if (headers.none { it.first.equals("Host", ignoreCase = true) }) {
                        append("Host: ").append(if (port == 80) host else "$host:$port").append("\r\n")
                    }
                    for ((k, v) in headers) append("$k: $v\r\n")
                    append("Connection: close\r\n\r\n")
                }
                val upOut = upstream.getOutputStream()
                upOut.write(rebuilt.toByteArray(StandardCharsets.ISO_8859_1))
                upOut.flush()
                client.soTimeout = IDLE_TIMEOUT_MS
                upstream.soTimeout = IDLE_TIMEOUT_MS
                pipeBidirectional(input, output, upstream)
            } finally {
                activeSockets.remove(upstream)
                runCatching { upstream.close() }
            }
        }
    }

    private fun verifyBasicAuth(header: String?): Boolean {
        if (header == null || !header.startsWith("Basic ", ignoreCase = true)) return false
        val decoded = runCatching {
            String(Base64.getDecoder().decode(header.substring(6).trim()), StandardCharsets.UTF_8)
        }.getOrNull() ?: return false
        val colon = decoded.indexOf(':')
        if (colon < 0) return false
        return credentialsMatch(decoded.substring(0, colon), decoded.substring(colon + 1))
    }

    private fun credentialsMatch(user: String, pass: String): Boolean =
        MessageDigest.isEqual(user.toByteArray(StandardCharsets.UTF_8), config.username.toByteArray(StandardCharsets.UTF_8)) &&
            MessageDigest.isEqual(pass.toByteArray(StandardCharsets.UTF_8), config.password.toByteArray(StandardCharsets.UTF_8))

    private fun dialUpstreamSocks(host: String, port: Int): Socket? = runCatching {
        val socket = Socket()
        socket.tcpNoDelay = true
        socket.connect(InetSocketAddress(ProxyConfig.HOST, upstreamPort), HANDSHAKE_TIMEOUT_MS)
        socket.soTimeout = HANDSHAKE_TIMEOUT_MS
        ServerLatency.authenticate(socket, ProxyConfig.USER, upstreamPassword)
        val out = socket.getOutputStream()
        val hostBytes = host.toByteArray(StandardCharsets.UTF_8)
        if (hostBytes.size > 255) throw IOException("Host too long")
        val req = ByteArray(7 + hostBytes.size)
        req[0] = 0x05; req[1] = 0x01; req[2] = 0x00; req[3] = 0x03
        req[4] = hostBytes.size.toByte()
        System.arraycopy(hostBytes, 0, req, 5, hostBytes.size)
        req[5 + hostBytes.size] = ((port ushr 8) and 0xFF).toByte()
        req[6 + hostBytes.size] = (port and 0xFF).toByte()
        out.write(req)
        out.flush()
        val inp = socket.getInputStream()
        val reply = readExact(inp, 4)
        if (reply[0].toInt() != 0x05 || reply[1].toInt() != 0x00) throw IOException("SOCKS connect failed")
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
        socket
    }.getOrNull()

    private fun pipeBidirectional(clientIn: InputStream, clientOut: OutputStream, upstream: Socket) {
        val upIn = upstream.getInputStream()
        val upOut = upstream.getOutputStream()
        val reverse = workers.submit {
            runCatching {
                copy(upIn, clientOut)
                runCatching { clientOut.flush() }
            }
        }
        try {
            copy(clientIn, upOut)
            runCatching { upstream.shutdownOutput() }
        } catch (_: IOException) {
            // Stream closed.
        } finally {
            runCatching { reverse.get() }
        }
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

    private fun readExact(input: InputStream, length: Int): ByteArray {
        val buf = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val n = input.read(buf, offset, length - offset)
            if (n < 0) throw IOException("Unexpected EOF")
            offset += n
        }
        return buf
    }

    private fun readPort(input: InputStream): Int {
        val bytes = readExact(input, 2)
        return ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
    }

    private fun readLine(input: InputStream): String? {
        val out = ByteArrayOutputStream(128)
        while (out.size() < MAX_LINE_BYTES) {
            val b = input.read()
            if (b < 0) return if (out.size() == 0) null else out.toString(StandardCharsets.ISO_8859_1.name())
            if (b == '\n'.code) break
            if (b != '\r'.code) out.write(b)
        }
        return out.toString(StandardCharsets.ISO_8859_1.name())
    }

    private fun parseHostPort(authority: String, defaultPort: Int): Pair<String, Int>? {
        val trimmed = authority.trim()
        if (trimmed.isEmpty()) return null
        return if (trimmed.startsWith("[")) {
            val close = trimmed.indexOf(']')
            if (close < 0) return null
            val host = trimmed.substring(1, close)
            val port = if (close + 1 < trimmed.length && trimmed[close + 1] == ':') {
                trimmed.substring(close + 2).toIntOrNull() ?: return null
            } else defaultPort
            if (port in 1..65535) host to port else null
        } else {
            val colon = trimmed.lastIndexOf(':')
            if (colon > 0) {
                val host = trimmed.substring(0, colon)
                val port = trimmed.substring(colon + 1).toIntOrNull() ?: return null
                if (host.isNotEmpty() && port in 1..65535) host to port else null
            } else trimmed to defaultPort
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { server.close() }
        activeSockets.forEach { runCatching { it.close() } }
        activeSockets.clear()
        workers.shutdownNow()
        TunnelLog.add("Локальный прокси LAN остановлен", TunnelLog.Level.INFO, TunnelLog.Source.LAN)
    }

    companion object {
        private const val MAX_CONNECTIONS = 64
        private const val HANDSHAKE_TIMEOUT_MS = 10_000
        private const val IDLE_TIMEOUT_MS = 120_000
        private const val MAX_LINE_BYTES = 8192
    }
}
