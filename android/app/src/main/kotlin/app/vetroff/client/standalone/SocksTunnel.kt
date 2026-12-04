package app.vetroff.client.standalone

import android.content.Context
import app.vetroff.client.core.Profile
import app.vetroff.client.core.Protocol
import app.vetroff.client.core.ProxyConfig.HOST
import app.vetroff.client.core.ProxyConfig.USER
import hev.htproxy.TProxyService
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

internal class SocksTunnel private constructor(private val directory: Path) : AutoCloseable {
    private var core: SocksProcess? = null
    private var bridge: TProxyService? = null

    private fun startCore(context: Context, profile: Profile, fd: Int, mtu: Int, cancelled: () -> Boolean) {
        val proxy = SocksProcess.start(context, profile, cancelled)
        core = proxy
        val port = proxy.port
        val password = proxy.password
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

    fun trafficCounters(): LongArray? = bridge?.TProxyGetStats()

    fun running(): Boolean = core?.isAlive == true && bridge?.TProxyIsRunning() == true

    override fun close() {
        try {
            bridge?.TProxyStopService()
        } finally {
            core?.close()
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
