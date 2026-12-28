package app.vetroff.client.core

import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** Loopback only. The test keystore is ephemeral and scoped to the regression JVM. */
fun latencyRegression() {
    val endpoint = URI.create("https://probe.test/generate_204")
    fun test(status: String): Result<Long> {
        val listener = ServerSocket(0, 1, InetAddress.getByName(ProxyConfig.HOST))
        listener.soTimeout = 5000
        val proxy = FutureTask {
            listener.use { server ->
                server.accept().use { socket ->
                    socket.soTimeout = 5000
                    val input = DataInputStream(socket.getInputStream())
                    val output = socket.getOutputStream()
                    fun expect(vararg bytes: Int) = bytes.forEach { check(input.readUnsignedByte() == it) }
                    fun field() = ByteArray(input.readUnsignedByte()).also(input::readFully).decodeToString()
                    expect(5, 1, 2)
                    output.write(byteArrayOf(5, 2))
                    expect(1)
                    check(field() == "test" && field() == "secret")
                    output.write(byteArrayOf(1, 0))
                    expect(5, 1, 0, 3)
                    check(field() == endpoint.host && input.readUnsignedShort() == 443)
                    Thread.sleep(400) // Slow CONNECT must not inflate the result.
                    output.write(byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, 0, 0))
                    val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                    (factory.createSocket(socket, "localhost", socket.port, true) as SSLSocket).use { tls ->
                        tls.useClientMode = false
                        tls.startHandshake()
                        val reader = tls.inputStream.bufferedReader(Charsets.US_ASCII)
                        repeat(if (status == "204") 3 else 1) { index ->
                            check(reader.readLine() == "GET /generate_204 HTTP/1.1")
                            check(reader.readLine() == "Host: probe.test")
                            while (checkNotNull(reader.readLine()).isNotEmpty()) Unit
                            if (index == 1) Thread.sleep(400) // A single outlier must not dominate.
                            tls.outputStream.write("HTTP/1.1 $status Test\r\nX-Test: ok\r\n\r\n".toByteArray())
                            tls.outputStream.flush()
                        }
                    }
                }
            }
        }
        Thread(proxy, "probe-fixture").apply { isDaemon = true }.start()
        val result = runCatching { ServerLatency.measureEndpoint(listener.localPort, "test", "secret", endpoint) }
        proxy.get(10, TimeUnit.SECONDS)
        return result
    }
    check(test("204").getOrThrow() in 1..350)
    check(test("302").exceptionOrNull() is IOException)
    var calls = 0
    check(ServerLatency.firstAvailable { if (++calls == 1) throw IOException() else 42L } == 42L)
    check(calls == 2)
    Thread.currentThread().interrupt()
    try {
        check(runCatching { ServerLatency.firstAvailable { 1L } }.exceptionOrNull() is InterruptedException)
    } finally {
        Thread.interrupted()
    }
    println("Authenticated SOCKS and HTTPS latency checks passed")
}
