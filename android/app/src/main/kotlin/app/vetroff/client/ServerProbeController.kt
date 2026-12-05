package app.vetroff.client

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.vetroff.client.core.Profile
import app.vetroff.client.core.Protocol
import app.vetroff.client.core.ProxyConfig
import app.vetroff.client.core.ServerLatency
import app.vetroff.client.core.ServerProbeResult
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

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

    fun retainProfiles(profiles: List<Profile>) {
        val retained = profiles.toHashSet()
        retainedProfiles = retained
        values.keys.retainAll(retained)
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
        if (isTesting || servers.isEmpty()) return
        val current = ++generation
        val measured = mutableMapOf<Profile, ServerProbeResult>()
        completed = 0
        total = servers.size
        job = executor.submit {
            for (profile in servers) {
                if (Thread.currentThread().isInterrupted) return@submit
                post(current) { store(profile, ServerProbeResult.Running) }
                val result = try {
                    ServerProbeResult.Success(measure(profile))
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

    private fun measure(profile: Profile): Long =
        if (profile.protocol == Protocol.VETROFF) measureVetroff(profile)
        else SocksProcess.start(context, profile) { Thread.currentThread().isInterrupted }.use {
            ServerLatency.measure(it.port, ProxyConfig.USER, it.password)
        }

    private fun measureVetroff(profile: Profile): Long {
        val binary = File(context.applicationInfo.nativeLibraryDir, "libvetroff_probe.so")
        val child = ProcessBuilder(listOf(binary.absolutePath) + ServerLatency.probeUrls)
            .redirectError(File("/dev/null")).start()
        try {
            child.outputStream.use { it.write(profile.link.toByteArray(Charsets.UTF_8)) }
            if (!child.waitFor(16, TimeUnit.SECONDS) || child.exitValue() != 0) throw IOException("Probe failed")
            return child.inputStream.bufferedReader().use { it.readLine()?.toLongOrNull() }
                ?.takeIf { it in 1..9000 } ?: throw IOException("Probe returned an invalid duration")
        } finally {
            if (child.isAlive) child.destroyForcibly()
            child.inputStream.close()
        }
    }
}
