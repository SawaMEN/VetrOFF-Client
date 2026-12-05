package app.vetroff.client

import android.content.Context
import app.vetroff.client.core.Profile
import app.vetroff.client.core.Protocol
import app.vetroff.client.core.ProxyConfig.HOST
import app.vetroff.client.core.ProxyConfig.USER
import app.vetroff.client.core.ServerLatency
import hev.htproxy.TProxyService
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

internal class SocksTunnel private constructor(private val directory: Path) : AutoCloseable {
    private var core: SocksProcess? = null
    private var bridge: TProxyService? = null
    private var relay: DnsPacketRelay? = null

    fun attach(protocol: Protocol, descriptor: android.os.ParcelFileDescriptor, mtu: Int, ipv6: Boolean,
               dnsFilterRules: String, dns: List<String>) {
        val proxy = checkNotNull(core)
        val port = proxy.port
        val password = proxy.password
        var bridgeConfig = """
            tunnel:
              name: vetroff
              mtu: $mtu
              ipv4: ${app.vetroff.client.core.TunnelRoutePlan.TUN_IPV4}
              ${if (ipv6) "ipv6: '${app.vetroff.client.core.TunnelRoutePlan.TUN_IPV6}'" else "# IPv6 disabled"}
            socks5:
              address: $HOST
              port: $port
              udp: 'udp'
              username: '$USER'
              password: '$password'
            misc:
              log-level: error
        """.trimIndent() + "\n"
        if (protocol == Protocol.NAIVE) bridgeConfig += """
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
        if (dnsFilterRules.isNotBlank()) {
            val policy = app.vetroff.client.core.DnsFilterPolicy.create(dnsFilterRules)
            val cache = app.vetroff.client.core.DnsObservationCache()
            val handlers = dns.associate { resolver ->
                java.net.InetAddress.getByName(resolver) to app.vetroff.client.core.DnsHandler(
                    app.vetroff.client.core.SocksDnsExchange(port, USER, password, resolver), policy, cache)
            }
            relay = DnsPacketRelay.create(descriptor, mtu, handlers)
            checkNotNull(relay).start()
        }
        val fd = relay?.bridgeFd ?: descriptor.fd
        if (!tunnel.TProxyStartService(bridgePath.toString(), fd)) throw IOException("Unable to start TUN bridge")
    }

    fun trafficCounters(): LongArray? = bridge?.TProxyGetStats()

    fun running(): Boolean = core?.isAlive == true && bridge?.TProxyIsRunning() == true &&
        relay?.running != false

    fun measureInternet(): Long {
        val proxy = checkNotNull(core)
        return ServerLatency.measure(proxy.port, USER, proxy.password)
    }

    override fun close() {
        try {
            core?.close()
            core = null
        } finally {
            try {
                check(bridge?.TProxyStopService() != false)
                bridge = null
            } finally {
                try {
                    relay?.close()
                    relay = null
                } finally {
                    directory.toFile().deleteRecursively()
                }
            }
        }
    }

    companion object {
        const val NAIVE_DNS = app.vetroff.client.core.TunnelRoutePlan.NAIVE_DNS

        fun prepare(context: Context, profile: Profile, onStarted: (Process) -> Unit, cancelled: () -> Boolean): SocksTunnel {
            val tunnel = SocksTunnel(Files.createTempDirectory(context.cacheDir.toPath(), "tunnel-"))
            try {
                tunnel.core = SocksProcess.start(context, profile, onStarted, cancelled)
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
