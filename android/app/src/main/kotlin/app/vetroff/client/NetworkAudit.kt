package app.vetroff.client

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.SystemClock
import app.vetroff.client.core.AccessPolicy
import app.vetroff.client.core.AccessState
import app.vetroff.client.core.AuditOptions
import app.vetroff.client.core.AuditSite
import app.vetroff.client.core.AuditSites
import app.vetroff.client.core.LeakCheck
import app.vetroff.client.core.LeakResult
import app.vetroff.client.core.ServiceMeasurement
import app.vetroff.client.core.SiteReply
import java.net.Proxy
import java.net.URL
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal data class AccessReport(
    val state: AccessState = AccessState.IDLE,
    val sites: Map<String, SiteReply> = emptyMap(),
    val timestamp: Long = 0L,
    val network: Long = 0L,
) {
    val busy get() = state == AccessState.RUNNING || state == AccessState.CONFIRMING

    fun bundle() = Bundle().apply {
        putString("state", state.name)
        putLong("time", timestamp)
        putLong("network", network)
        sites.forEach { (host, value) -> putLongArray(host, longArrayOf(value.code.toLong(), value.millis)) }
    }

    companion object {
        fun read(data: Bundle?): AccessReport {
            data ?: return AccessReport()
            val state = AccessState.entries.firstOrNull { it.name == data.getString("state") } ?: return AccessReport()
            val sites = buildMap {
                for (host in data.keySet()) if (host in AuditSites.hosts) {
                    val pair = data.getLongArray(host) ?: continue
                    if (pair.size == 2) put(host, SiteReply(pair[0].toInt(), pair[1]))
                }
            }
            return AccessReport(state, sites, data.getLong("time"), data.getLong("network"))
        }
    }
}

internal fun Context.directNetwork(): Network? {
    val manager = getSystemService(ConnectivityManager::class.java)
    // The VPN owner is excluded from TUN. Never pick an arbitrary secondary SIM or another VPN.
    return manager.activeNetwork?.takeIf {
        val caps = manager.getNetworkCapabilities(it) ?: return@takeIf false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }
}

private fun Context.portal(network: Network): Boolean =
    getSystemService(ConnectivityManager::class.java).getNetworkCapabilities(network)
        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) == true

internal object AuditRequests {
    private val slots = Semaphore(4)
    private val dnsLabel = Regex("dns:[a-f0-9]{40}-[1-3]")

    fun permitted(key: String) = key == "leak4" || key == "leak6" || dnsLabel.matches(key) ||
        (key.startsWith("site:") && key.substring(5) in AuditSites.hosts)

    // Explicitly bind the direct baseline, including DNS, to one Android network.
    private fun direct(network: Network, key: String): String? {
        val url = when {
            key == "leak4" -> "https://ipv4.ipleak.net/json/"
            key == "leak6" -> "https://ipv6.ipleak.net/json/"
            dnsLabel.matches(key) -> "https://${key.substring(4)}.ipleak.net/dnsdetection/"
            key.startsWith("site:") && permitted(key) -> "https://${key.substring(5)}/"
            else -> return null
        }
        val http = network.openConnection(URL(url), Proxy.NO_PROXY) as HttpsURLConnection
        try {
            http.connectTimeout = 4000
            http.readTimeout = 4000
            http.useCaches = false
            http.instanceFollowRedirects = false
            http.setRequestProperty("Accept-Encoding", "identity")
            http.setRequestProperty("User-Agent", "VetrOFF/1.0 (Android; network diagnostics)")
            http.setRequestProperty("Cache-Control", "no-store")
            if (key.startsWith("site:")) {
                // Open a fresh HTTPS connection on the selected network before starting the timer.
                http.setRequestProperty("Connection", "close")
                http.connect()
                val start = SystemClock.elapsedRealtimeNanos()
                val code = http.responseCode
                val elapsed = SystemClock.elapsedRealtimeNanos() - start
                return "$code,${(elapsed / 1_000_000L).coerceAtLeast(1)}"
            }
            val code = http.responseCode
            if (code != 200) return null
            return http.inputStream.use { input ->
                val bytes = ByteArray(16385)
                var n = 0
                while (n < bytes.size) {
                    val count = input.read(bytes, n, bytes.size - n)
                    if (count < 0) break
                    n += count
                }
                if (n >= bytes.size) null else String(bytes, 0, n, Charsets.UTF_8)
            }
        } finally {
            http.disconnect()
        }
    }

    private suspend fun request(context: Context, key: String, network: Network?, session: TunnelClient.Session?): String? =
        slots.withPermit {
            try {
                runInterruptible(Dispatchers.IO) {
                    when {
                        session != null -> TunnelClient.audit(context, session, key)
                        network != null && network == context.directNetwork() -> direct(network, key)
                        else -> null
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }

    suspend fun sites(
        context: Context, targets: List<AuditSite>, network: Network? = null, session: TunnelClient.Session? = null,
        progress: (Map<String, SiteReply>) -> Unit,
    ): Map<String, SiteReply> = coroutineScope {
        require((session == null) != (network == null))
        val results = linkedMapOf<String, SiteReply>()
        targets.map { site ->
            async {
                val reply = SiteReply.decode(request(context, "site:${site.host}", network, session))
                ensureActive()
                results[site.host] = reply
                progress(results.toMap())
            }
        }.awaitAll()
        results.toMap()
    }

    // Only the manual service table takes multiple samples. Background allowlist checks stay cheap.
    suspend fun services(
        context: Context, targets: List<AuditSite>, network: Network? = null, session: TunnelClient.Session? = null,
        progress: (String, ServiceMeasurement) -> Unit,
    ) = coroutineScope {
        require((session == null) != (network == null))
        // Keep room for IP/DNS or allowlist requests during a long scan.
        val routeSlots = Semaphore(2)
        targets.map { site ->
            async {
                val samples = mutableListOf<SiteReply>()
                for (i in 1..ServiceMeasurement.COUNT) {
                    ensureActive()
                    val reply = routeSlots.withPermit {
                        SiteReply.decode(request(context, "site:${site.host}", network, session))
                    }
                    ensureActive()
                    samples.add(reply)
                    // Don't retry a refusal or a timeout three times.
                    if (!reply.available) break
                }
                progress(site.host, ServiceMeasurement(samples))
            }
        }.awaitAll()
        Unit
    }

    suspend fun leak(context: Context, kind: LeakCheck, network: Network?, session: TunnelClient.Session): LeakResult = coroutineScope {
        suspend fun addresses(viaTunnel: Boolean): Set<String> = coroutineScope {
            if (!viaTunnel && network == null) return@coroutineScope emptySet()
            // Independent random sessions prevent mixing direct and tunnel DNS answers.
            val keys = when (kind) {
                LeakCheck.IPV4 -> listOf("leak4")
                LeakCheck.IPV6 -> listOf("leak6")
                LeakCheck.DNS -> {
                    val id = (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", "").take(40)
                    (1..3).map { "dns:$id-$it" }
                }
            }
            keys.map { key -> async {
                val raw = if (viaTunnel) request(context, key, null, session) else request(context, key, network, null)
                LeakResult.addresses(kind, raw)
            } }.awaitAll().flatten().toSet()
        }
        val direct = async { addresses(false) }
        val vpn = async { addresses(true) }
        LeakResult(direct.await(), vpn.await())
    }
}

/** Main-thread owner. An automatic check lives only as long as its connected VPN session. */
internal class AccessMonitor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val publish: (AccessReport) -> Unit,
) {
    private var job: Job? = null
    private var observed: Network? = null
    private var report = AccessReport()
    private var options = AuditOptions()
    private var restricted = false
    val alert get() = options.enabled && options.notify && restricted && observed != null && observed == context.directNetwork()

    fun configure(next: AuditOptions, force: Boolean = false) {
        if (!force && next == options) return
        val reset = next.direct != options.direct || !next.canCheck || options.automatic && !next.automatic
        val restart = reset || options.automatic != next.automatic || options.minutes != next.minutes
        options = next
        if (force || restart) {
            clear()
            if (next.canCheck && next.automatic) start(initialDelay = 1500)
        } else publish(report)
    }

    fun networkChanged() {
        if ((observed != null || options.automatic && options.canCheck) && observed != context.directNetwork()) {
            clear()
            if (options.canCheck && options.automatic) start(initialDelay = 2500)
        }
    }

    fun cancelCheck() {
        clear()
        if (options.automatic && options.canCheck) start(initialDelay = options.minutes * 60_000L)
    }

    fun clear() {
        job?.cancel()
        job = null
        observed = null
        emit(AccessReport())
    }

    private fun emit(next: AccessReport) {
        report = next
        if (!next.busy) restricted = next.state == AccessState.RESTRICTED
        publish(next)
    }

    fun start(initialDelay: Long = 0) {
        if (!options.canCheck) return
        job?.cancel()
        observed = context.directNetwork()
        job = scope.launch {
            if (initialDelay > 0) delay(initialDelay)
            do {
                val network = context.directNetwork()
                if (observed != network) restricted = false
                observed = network
                val id = network?.networkHandle ?: 0L
                val targets = options.domestic + options.foreign
                var replies = emptyMap<String, SiteReply>()
                var outcome = when {
                    network == null -> AccessState.NO_NETWORK
                    context.portal(network) -> AccessState.PORTAL
                    else -> AccessState.RUNNING
                }
                if (network != null && outcome == AccessState.RUNNING) {
                    emit(AccessReport(AccessState.RUNNING, network = id))
                    replies = AuditRequests.sites(context, targets, network) {
                        emit(AccessReport(AccessState.RUNNING, it, network = id))
                    }
                    outcome = AccessPolicy.evaluate(options, replies)
                    if (outcome == AccessState.CONFIRMING && network == context.directNetwork()) {
                        emit(AccessReport(AccessState.CONFIRMING, replies, network = id))
                        delay(2000)
                        val first = replies
                        replies = AuditRequests.sites(context, targets, network) {}
                        outcome = AccessPolicy.evaluate(options, replies, first)
                    }
                    if (context.portal(network)) outcome = AccessState.PORTAL
                }
                ensureActive()
                if (network != context.directNetwork()) emit(AccessReport())
                else emit(AccessReport(outcome, replies, System.currentTimeMillis(), id))
                if (!options.automatic) break
                delay(options.minutes * 60_000L)
            } while (true)
        }
    }
}
