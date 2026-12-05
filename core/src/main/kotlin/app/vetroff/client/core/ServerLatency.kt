package app.vetroff.client.core

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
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

    /** Measures the first successful HTTPS status line via a temporary authenticated SOCKS listener. */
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

    private fun measureEndpoint(port: Int, username: String, password: String, endpoint: URI): Long {
        val host = endpoint.host
        val path = endpoint.rawPath
        val start = System.nanoTime()
        Socket().use { socket ->
            val timeout = deadlines.schedule({ runCatching { socket.close() }; Unit }, 7, TimeUnit.SECONDS)
            try {
                socket.soTimeout = 5000
                socket.connect(InetSocketAddress(ProxyConfig.HOST, port), 1000)
                authenticate(socket, username, password)
                connect(socket, host, 443)
                val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                (factory.createSocket(socket, host, 443, true) as SSLSocket).use { tls ->
                    tls.sslParameters = tls.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
                    tls.startHandshake()
                    tls.outputStream.write(
                        "GET $path HTTP/1.1\r\nHost: $host\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII),
                    )
                    val line = readStatusLine(tls.inputStream.buffered())
                    if (line.substringBefore(' ') != "HTTP/1.1" && line.substringBefore(' ') != "HTTP/1.0") {
                        throw IOException("Unexpected HTTP protocol")
                    }
                    if (line.substringAfter(' ').substringBefore(' ') != "204") throw IOException("Unexpected HTTP status")
                }
            } finally {
                timeout.cancel(false)
            }
        }
        return maxOf(1, (System.nanoTime() - start) / 1_000_000)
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

    private fun readStatusLine(input: InputStream): String {
        val line = StringBuilder()
        repeat(256) {
            val byte = input.readByte()
            if (byte == '\n'.code) return line.toString().trimEnd('\r')
            line.append(byte.toChar())
        }
        throw IOException("Invalid HTTP status line")
    }

    private fun InputStream.readByte(): Int = read().also { if (it < 0) throw EOFException() }
}
