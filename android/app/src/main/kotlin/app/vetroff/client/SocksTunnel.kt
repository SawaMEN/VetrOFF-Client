package app.vetroff.client

import android.content.Context
import app.vetroff.client.core.ChainConfig
import app.vetroff.client.core.LanProxyConfig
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
    private var entryCore: SocksProcess? = null
    private var chainRelay: ChainTcpRelay? = null
    private var core: SocksProcess? = null
    private var bridge: TProxyService? = null
    private var relay: DnsPacketRelay? = null
    private var lanServer: LanProxyServer? = null

    val lanActive: Boolean get() = lanServer?.running == true

    fun attach(
        protocol: Protocol,
        descriptor: android.os.ParcelFileDescriptor,
        mtu: Int,
        ipv6: Boolean,
        dnsFilterRules: String,
        dns: List<String>,
        lanConfig: LanProxyConfig?,
    ) {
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
                    app.vetroff.client.core.SocksDnsExchange(port, USER, password, resolver), policy, cache
                )
            }
            relay = DnsPacketRelay.create(descriptor, mtu, handlers)
            checkNotNull(relay).start()
            TunnelLog.add("Фильтр UDP DNS активен (${dnsFilterRules.lines().size} правил)", TunnelLog.Level.INFO, TunnelLog.Source.DNS)
        }
        val fd = relay?.bridgeFd ?: descriptor.fd
        if (!tunnel.TProxyStartService(bridgePath.toString(), fd)) throw IOException("Unable to start TUN bridge")
        if (lanConfig != null && lanConfig.enabled) {
            runCatching {
                val server = LanProxyServer(lanConfig, port, password)
                server.start()
                lanServer = server
            }.onFailure {
                TunnelLog.add("Не удалось запустить LAN-прокси на порту ${lanConfig.port}: ${it.message}",
                    TunnelLog.Level.WARN, TunnelLog.Source.LAN)
            }
        }
    }

    fun trafficCounters(): LongArray? = bridge?.TProxyGetStats()

    fun running(): Boolean =
        (entryCore?.isAlive != false) &&
            (chainRelay?.running != false) &&
            core?.isAlive == true &&
            bridge?.TProxyIsRunning() == true &&
            relay?.running != false

    fun inspect(kind: String): String {
        val proxy = checkNotNull(core)
        return com.vetroff.androidsdk.Androidsdk.inspectSocks(proxy.port.toLong(), USER, proxy.password, kind)
    }

    fun measureInternet(): Long {
        val proxy = checkNotNull(core)
        return ServerLatency.measure(proxy.port, USER, proxy.password)
    }

    override fun close() {
        var failure: Throwable? = null
        fun step(block: () -> Unit) {
            try {
                block()
            } catch (t: Throwable) {
                if (failure == null) failure = t else failure!!.addSuppressed(t)
            }
        }
        // Reverse teardown order: LAN -> TUN bridge -> DNS relay -> Exit core -> Chain relay -> Entry core.
        step { lanServer?.close(); lanServer = null }
        step { check(bridge?.TProxyStopService() != false); bridge = null }
        step { relay?.close(); relay = null }
        step { core?.close(); core = null }
        step { chainRelay?.close(); chainRelay = null }
        step { entryCore?.close(); entryCore = null }
        step { directory.toFile().deleteRecursively() }
        failure?.let { throw it }
    }

    companion object {
        const val NAIVE_DNS = app.vetroff.client.core.TunnelRoutePlan.NAIVE_DNS

        fun prepare(
            context: Context,
            profile: Profile,
            chainExit: Profile?,
            onStarted: (Process) -> Unit,
            captureLogs: Boolean = true,
            cancelled: () -> Boolean,
        ): SocksTunnel {
            val tunnel = SocksTunnel(Files.createTempDirectory(context.cacheDir.toPath(), "tunnel-"))
            try {
                if (chainExit != null && ChainConfig.canChain(profile, chainExit)) {
                    val target = checkNotNull(ChainConfig.extractExitTarget(chainExit))
                    if (captureLogs) TunnelLog.add("Запуск цепочки: ${profile.protocol.label} → ${chainExit.protocol.label}",
                        TunnelLog.Level.INFO, TunnelLog.Source.VPN)
                    val entry = SocksProcess.start(context, profile, onStarted, captureLogs = captureLogs, cancelled = cancelled)
                    tunnel.entryCore = entry
                    val tcpRelay = ChainTcpRelay(entry.port, entry.password, target)
                    tcpRelay.start()
                    tunnel.chainRelay = tcpRelay
                    tunnel.core = SocksProcess.start(
                        context = context,
                        profile = chainExit,
                        onStarted = onStarted,
                        captureLogs = captureLogs,
                        configBuilder = { port, pass ->
                            ChainConfig.createExitProxyConfig(chainExit, port, pass, tcpRelay.localPort)
                        },
                        cancelled = cancelled,
                    )
                } else {
                    tunnel.core = SocksProcess.start(context, profile, onStarted, captureLogs = captureLogs, cancelled = cancelled)
                }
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
