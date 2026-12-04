package app.vetroff.client.standalone

import android.content.Context
import app.vetroff.client.core.Profile
import app.vetroff.client.core.Protocol
import app.vetroff.client.core.ProxyConfig
import app.vetroff.client.core.ProxyConfig.HOST
import app.vetroff.client.core.ProxyConfig.USER
import hev.htproxy.TProxyService
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.TimeUnit

internal class SocksTunnel private constructor(private val directory: Path) : AutoCloseable {
    private var core: Process? = null
    private var bridge: TProxyService? = null

    private fun startCore(context: Context, profile: Profile, fd: Int, mtu: Int, cancelled: () -> Boolean) {
        val port = ServerSocket(0, 1, InetAddress.getByName(HOST)).use { it.localPort }
        val password = UUID.randomUUID().toString()
        val configPath = directory.resolve("client.json")
        val binary = when (profile.protocol) {
            Protocol.NAIVE -> "libnaive.so"
            Protocol.HYSTERIA -> "libhysteria.so"
            Protocol.SUDOKU -> "libvetroff_sudoku_adapter.so"
            Protocol.MIERU -> "libmieru.so"
            Protocol.VETROFF -> error("VetroffProxy uses the Android TUN library")
        }
        val args = when (profile.protocol) {
            Protocol.HYSTERIA -> listOf("client", "--config", configPath.toString())
            Protocol.MIERU -> listOf("run")
            else -> listOf(configPath.toString())
        }

        Files.write(configPath, ProxyConfig.create(profile, port, password).toByteArray())
        val executable = File(context.applicationInfo.nativeLibraryDir, binary).absolutePath
        val process = ProcessBuilder(listOf(executable) + args).directory(directory.toFile())
            .redirectOutput(File("/dev/null")).redirectErrorStream(true)
        process.environment().apply {
            put("HOME", directory.toString())
            put("TMPDIR", directory.toString())
            put("HYSTERIA_DISABLE_UPDATE_CHECK", "1")
            if (profile.protocol == Protocol.SUDOKU) {
                put("VETROFF_SOCKS_PASSWORD", password)
                put("SUDOKU_LOG_LEVEL", "error")
            }
            if (profile.protocol == Protocol.MIERU) put("MIERU_CONFIG_JSON_FILE", configPath.toString())
        }
        val child = process.start()
        core = child
        child.outputStream.close()
        waitForListener(child, port, password, cancelled)

        var bridgeConfig = """
            tunnel:
              name: vetroff
              mtu: $mtu
              ipv4: 198.18.0.1
              ipv6: 'fd00:1822::1'
            socks5:
              address: $HOST
              port: $port
              udp: 'udp'
              username: '$USER'
              password: '$password'
            misc:
              log-level: error
        """.trimIndent() + "\n"
        if (profile.protocol == Protocol.NAIVE) bridgeConfig += """
            mapdns:
              address: $NAIVE_DNS
              port: 53
              network: 198.19.0.0
              netmask: 255.255.0.0
              cache-size: 4096
        """.trimIndent() + "\n"

        val bridgePath = directory.resolve("bridge.yml")
        Files.write(bridgePath, bridgeConfig.toByteArray())
        val tunnel = TProxyService()
        bridge = tunnel
        if (!tunnel.TProxyStartService(bridgePath.toString(), fd)) throw IOException("Unable to start TUN bridge")
    }

    private fun waitForListener(child: Process, port: Int, password: String, cancelled: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12)
        val userBytes = USER.toByteArray(Charsets.US_ASCII)
        val secret = password.toByteArray(Charsets.US_ASCII)
        while (child.isAlive && !cancelled() && System.nanoTime() < deadline) {
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(HOST, port), 250)
                    socket.soTimeout = 350
                    val input = socket.getInputStream()
                    val output = socket.getOutputStream()
                    output.write(byteArrayOf(5, 1, 2))
                    if (input.read() != 5 || input.read() != 2) throw IOException("SOCKS auth unavailable")
                    output.write(byteArrayOf(1, userBytes.size.toByte()))
                    output.write(userBytes)
                    output.write(secret.size)
                    output.write(secret)
                    if (input.read() == 1 && input.read() == 0) return
                }
            } catch (_: IOException) {
                // Wait for the process to publish its authenticated listener.
            }
            Thread.sleep(100)
        }
        throw IOException("Protocol client did not open its local listener")
    }

    fun trafficCounters(): LongArray? = bridge?.TProxyGetStats()

    fun running(): Boolean = core?.isAlive == true && bridge?.TProxyIsRunning() == true

    override fun close() {
        try {
            bridge?.TProxyStopService()
        } finally {
            core?.let {
                it.destroy()
                try {
                    if (!it.waitFor(1, TimeUnit.SECONDS)) it.destroyForcibly()
                } catch (_: InterruptedException) {
                    it.destroyForcibly()
                    Thread.currentThread().interrupt()
                }
            }
            directory.toFile().deleteRecursively()
        }
    }

    companion object {
        const val NAIVE_DNS = "198.18.0.2"

        fun start(context: Context, profile: Profile, fd: Int, mtu: Int, cancelled: () -> Boolean): SocksTunnel {
            val tunnel = SocksTunnel(Files.createTempDirectory(context.cacheDir.toPath(), "tunnel-"))
            try {
                tunnel.startCore(context, profile, fd, mtu, cancelled)
                return tunnel
            } catch (failure: Exception) {
                runCatching { tunnel.close() }.exceptionOrNull()?.let(failure::addSuppressed)
                throw failure
            } catch (failure: LinkageError) {
                runCatching { tunnel.close() }.exceptionOrNull()?.let(failure::addSuppressed)
                throw failure
            }
        }
    }
}
