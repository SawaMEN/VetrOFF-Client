package app.vetroff.client.core

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

object ServerLatency {
    val probeUrls = listOf("https://www.gstatic.com/generate_204", "https://cp.cloudflare.com/generate_204")
    private val deadlines by lazy {
        ScheduledThreadPoolExecutor(1) { task ->
            Thread(task, "ServerLatencyDeadline").apply { isDaemon = true }
        }.apply { removeOnCancelPolicy = true }
    }

    fun authenticate(socket: Socket, username: String, password: String) {
        val user = username.toByteArray(Charsets.UTF_8)
        val secret = password.toByteArray(Charsets.UTF_8)
        require(user.size in 1..255 && secret.size in 1..255)
        val input = socket.getInputStream()
        val output = socket.getOutputStream()
        output.write(byteArrayOf(5, 1, 2))
        if (input.readByte() != 5 || input.readByte() != 2) throw IOException("SOCKS auth unavailable")
        output.write(byteArrayOf(1, user.size.toByte()))
        output.write(user)
        output.write(secret.size)
        output.write(secret)
        if (input.readByte() != 1 || input.readByte() != 0) throw IOException("SOCKS auth failed")
    }

    /** Median time to a verified 204 over TLS, excluding SOCKS setup, TLS handshakes and close. */
    fun measure(port: Int, username: String, password: String): Long =
        firstAvailable { measureEndpoint(port, username, password, it) }

    internal fun firstAvailable(attempt: (URI) -> Long): Long {
        var lastFailure: IOException? = null
        for (url in probeUrls) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            try {
                return attempt(URI.create(url))
            } catch (failure: IOException) {
                lastFailure = failure
            }
        }
        throw IOException("HTTPS probe did not receive an expected response", lastFailure)
    }

    internal fun measureEndpoint(port: Int, username: String, password: String, endpoint: URI): Long {
        require(endpoint.scheme == "https")
        val host = endpoint.host
        val targetPort = if (endpoint.port == -1) 443 else endpoint.port
        val request = ("GET ${endpoint.rawPath} HTTP/1.1\r\nHost: $host\r\n" +
            "Cache-Control: no-cache\r\nConnection: keep-alive\r\n\r\n").toByteArray(Charsets.US_ASCII)
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(7)
        val samples = LongArray(3)
        var count = 0
        while (count < samples.size) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0) throw SocketTimeoutException()
            Socket().use { socket ->
                val timeout = deadlines.schedule({ runCatching { socket.close() }; Unit }, remaining, TimeUnit.NANOSECONDS)
                try {
                    socket.tcpNoDelay = true
                    socket.soTimeout = 5000
                    socket.connect(InetSocketAddress(ProxyConfig.HOST, port), 1000)
                    authenticate(socket, username, password)
                    connect(socket, host, targetPort)
                    (factory.createSocket(socket, host, targetPort, true) as SSLSocket).use { tls ->
                        tls.sslParameters = tls.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
                        tls.startHandshake()
                        val input = tls.inputStream.buffered()
                        val output = tls.outputStream
                        do {
                            if (Thread.currentThread().isInterrupted) throw InterruptedException()
                            val start = System.nanoTime()
                            output.write(request)
                            output.flush()
                            val reusable = readNoContent(input)
                            samples[count++] = maxOf(1L, (System.nanoTime() - start) / 1_000_000L)
                        } while (reusable && count < samples.size)
                    }
                } finally {
                    timeout.cancel(false)
                }
            }
        }
        samples.sort()
        return samples[1]
    }

    /** Consume the complete response headers before reusing a bodyless HTTP/1.1 connection. */
    private fun readNoContent(input: InputStream): Boolean {
        val status = readLine(input)
        val protocol = status.substringBefore(' ')
        if ((protocol != "HTTP/1.1" && protocol != "HTTP/1.0") ||
            status.substringAfter(' ').substringBefore(' ') != "204") throw IOException("Expected HTTP 204")
        var reusable = protocol == "HTTP/1.1"
        var budget = 32 * 1024
        while (budget > 0) {
            val header = readLine(input)
            if (header.isEmpty()) return reusable
            budget -= header.length + 2
            if (header.substringBefore(':').equals("Connection", true) &&
                header.substringAfter(':').contains("close", true)) reusable = false
        }
        throw IOException("Oversized HTTP response")
    }

    private fun connect(socket: Socket, host: String, port: Int) {
        val name = host.toByteArray(Charsets.US_ASCII)
        val output = socket.getOutputStream()
        output.write(byteArrayOf(5, 1, 0, 3, name.size.toByte()))
        output.write(name)
        output.write(byteArrayOf((port shr 8).toByte(), port.toByte()))
        val input = socket.getInputStream()
        if (input.readByte() != 5 || input.readByte() != 0 || input.readByte() != 0) {
            throw IOException("SOCKS CONNECT failed")
        }
        val addressLength = when (input.readByte()) {
            1 -> 4
            3 -> input.readByte()
            4 -> 16
            else -> throw IOException("Invalid SOCKS address")
        }
        repeat(addressLength + 2) { input.readByte() }
    }

    private fun readLine(input: InputStream): String {
        val line = StringBuilder()
        repeat(8192) {
            val byte = input.readByte()
            if (byte == '\n'.code) return line.toString().trimEnd('\r')
            line.append(byte.toChar())
        }
        throw IOException("Invalid HTTP response line")
    }

    private fun InputStream.readByte(): Int = read().also { if (it < 0) throw EOFException() }
}
