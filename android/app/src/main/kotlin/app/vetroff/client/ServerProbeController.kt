package app.vetroff.client

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.vetroff.client.core.ForegroundPing
import app.vetroff.client.core.Profile
import app.vetroff.client.core.ProbeQueue
import app.vetroff.client.core.ServerProbeResult
import java.util.concurrent.Executors

/** Results and lifecycle methods are confined to the Android UI thread. */
internal class ServerProbeController(
    context: Context,
    private val onChange: () -> Unit,
) : AutoCloseable {
    private val context = context.applicationContext
    private val executor = Executors.newFixedThreadPool(ProbeQueue.LIMIT)
    private val main = Handler(Looper.getMainLooper())
    private var retainedProfiles = emptySet<Profile>()
    private var session: TunnelClient.Session? = null
    private var activeId: String? = null
    private var exit: Profile? = null
    private var chainEnabled = false
    private var appliedAutoSample = 0L
    private var network: android.net.Network? = null
    private val schedule = ForegroundPing()
    var visibleServers: List<Profile> = emptyList()
    val queue = ProbeQueue(::launch, onChange)

    fun sync(profiles: List<Profile>, chain: ChainSelection, currentNetwork: android.net.Network?) {
        val current = TunnelClient.readySession
        val nextExit = profiles.firstOrNull { chain.enabled && it.id == chain.exitProfileId }
        if (session != current || exit != nextExit || chainEnabled != chain.enabled || network != currentNetwork) {
            queue.reset()
            schedule.reset()
            appliedAutoSample = if (session == current) SystemClock.elapsedRealtimeNanos() else 0L
            session = current
            activeId = TunnelClient.activeProfileId.takeIf { current != null }
            exit = nextExit
            chainEnabled = chain.enabled
            network = currentNetwork
        }
        retainedProfiles = profiles.toHashSet()
        schedule.retain(retainedProfiles)
        queue.retain(retainedProfiles)
        val samples = TunnelClient.routeLatencies
        for ((id, sample) in samples) {
            if (sample.sampledAt <= appliedAutoSample) continue
            val profile = profiles.firstOrNull { it.id == id } ?: continue
            queue.sample(profile, if (sample.millis > 0) ServerProbeResult.Success(sample.millis) else ServerProbeResult.Failed)
        }
        appliedAutoSample = maxOf(appliedAutoSample, samples.values.maxOfOrNull { it.sampledAt } ?: 0L)
    }

    fun refreshIfDue() {
        if (session == null || network == null) return
        val active = retainedProfiles.firstOrNull { it.id == activeId } ?: return
        val next = schedule.next(active, visibleServers, SystemClock.elapsedRealtime(), TunnelClient.route?.auto == true) ?: return
        if (next in retainedProfiles) queue.refresh(next)
    }

    fun pause() {
        queue.pauseRefresh()
        schedule.reset()
    }

    private fun launch(profile: Profile, done: (ServerProbeResult) -> Unit): () -> Unit {
        val token = session
        val active = activeId
        val requiredExit = exit
        val chained = chainEnabled
        schedule.started(profile, SystemClock.elapsedRealtime())
        val task = executor.submit {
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
                ServerProbeResult.Failed
            } catch (_: Exception) {
                ServerProbeResult.Failed
            } catch (_: LinkageError) {
                ServerProbeResult.Failed
            }
            main.post { done(result) }
        }
        return { task.cancel(true) }
    }

    override fun close() {
        queue.reset()
        executor.shutdownNow()
        main.removeCallbacksAndMessages(null)
    }
}
