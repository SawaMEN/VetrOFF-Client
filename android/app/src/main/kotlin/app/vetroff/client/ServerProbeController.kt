package app.vetroff.client

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.vetroff.client.core.Profile
import app.vetroff.client.core.ServerProbeResult
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** Results and lifecycle methods are confined to the Android UI thread. */
internal class ServerProbeController(
    context: Context,
    private val onChange: () -> Unit,
) : AutoCloseable {
    private val context = context.applicationContext
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var generation = 0
    private var job: Future<*>? = null
    private val values = mutableMapOf<Profile, ServerProbeResult>()
    private var retainedProfiles: Set<Profile>? = null

    private var session: TunnelClient.Session? = null
    private var activeId: String? = null
    private var exit: Profile? = null
    private var chainEnabled = false
    private var appliedAutoSample = 0L
    private var network: android.net.Network? = null

    fun sync(profiles: List<Profile>, chain: ChainSelection, currentNetwork: android.net.Network?) {
        val current = TunnelClient.readySession
        val nextExit = profiles.firstOrNull { chain.enabled && it.id == chain.exitProfileId }
        if (session != current || exit != nextExit || chainEnabled != chain.enabled || network != currentNetwork) {
            if (isTesting) cancel()
            values.clear()
            appliedAutoSample = if (session == current) TunnelClient.autoSampleAt else 0L
            session = current
            activeId = TunnelClient.activeProfileId.takeIf { current != null }
            exit = nextExit
            chainEnabled = chain.enabled
            network = currentNetwork
        }
        val retained = profiles.toHashSet()
        retainedProfiles = retained
        values.keys.retainAll(retained)
        val timestamp = TunnelClient.autoSampleAt
        if (timestamp > appliedAutoSample) {
            appliedAutoSample = timestamp
            val active = profiles.firstOrNull { it.id == activeId } ?: return
            if (values[active] != ServerProbeResult.Running) {
                val millis = TunnelClient.autoLatency
                values[active] = if (millis > 0) ServerProbeResult.Success(millis) else ServerProbeResult.Failed
            }
        }
    }

    private fun store(profile: Profile, result: ServerProbeResult) {
        if (retainedProfiles?.contains(profile) != false) values[profile] = result
    }

    val results: Map<Profile, ServerProbeResult> get() = values
    val isTesting: Boolean get() = job != null
    var completed = 0
        private set
    var total = 0
        private set

    fun start(servers: List<Profile>, onResult: ((ServerProbeResult) -> Unit)? = null) =
        runBatch(servers, onResult, null)

    fun chooseFastest(servers: List<Profile>, onComplete: (Profile?) -> Unit) =
        runBatch(servers.filterNot { it.removedFromSubscription }, null, onComplete)

    private fun runBatch(servers: List<Profile>, onResult: ((ServerProbeResult) -> Unit)?,
                         onComplete: ((Profile?) -> Unit)?) {
        if (isTesting) return
        if (servers.isEmpty()) {
            onComplete?.invoke(null)
            return
        }
        val token = session
        val active = activeId
        val requiredExit = exit
        val chained = chainEnabled
        val current = ++generation
        val measured = mutableMapOf<Profile, ServerProbeResult>()
        completed = 0
        total = servers.size
        job = executor.submit {
            for (profile in servers) {
                if (Thread.currentThread().isInterrupted) return@submit
                post(current) { store(profile, ServerProbeResult.Running) }
                val result = try {
                    if (token != null && profile.id == active) {
                        when (val live = TunnelClient.checkInternet(context, token)) {
                            is ActiveInternetResult.Success -> ServerProbeResult.Success(live.millis)
                            else -> ServerProbeResult.Failed
                        }
                    } else if (chained && requiredExit == null) {
                        ServerProbeResult.Failed
                    } else {
                        ServerProbeResult.Success(ProfileProbe.measure(context, profile, requiredExit))
                    }
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return@submit
                } catch (_: Exception) {
                    ServerProbeResult.Failed
                } catch (_: LinkageError) {
                    ServerProbeResult.Failed
                }
                post(current) {
                    store(profile, result)
                    measured[profile] = result
                    completed++
                    onResult?.invoke(result)
                }
            }
            post(current) {
                job = null
                val available = servers.filter { retainedProfiles?.contains(it) != false }
                onComplete?.invoke(app.vetroff.client.core.fastestServer(available, measured))
            }
        }
        onChange()
    }

    fun cancel() {
        generation++
        job?.cancel(true)
        job = null
        values.entries.removeAll { it.value == ServerProbeResult.Running }
        onChange()
    }

    override fun close() {
        generation++
        job?.cancel(true)
        job = null
        executor.shutdownNow()
        main.removeCallbacksAndMessages(null)
    }

    private fun post(current: Int, update: () -> Unit) {
        main.post {
            if (generation == current) {
                update()
                onChange()
            }
        }
    }
}
