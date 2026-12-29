package app.vetroff.client

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.vetroff.client.core.AutoBalance
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Future
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Owned by the VPN service. Network probes never block the service's TUN/stop worker. */
internal class RouteBalancer(private val context: Context) : AutoCloseable {
    private val main = Handler(Looper.getMainLooper())
    private val executor = ScheduledThreadPoolExecutor(1).apply { removeOnCancelPolicy = true }
    private val children = CopyOnWriteArrayList<Process>()
    private var task: Future<*>? = null
    @Volatile private var generation = 0
    private var cursor = 0 // probe worker only

    fun schedule(
        current: TunnelRequest,
        delaySeconds: Long,
        active: (() -> Long)?,
        onSample: (String, Long?) -> Unit,
        onDone: (TunnelRequest?, Boolean) -> Unit,
    ) {
        cancel()
        val token = generation
        fun checkCurrent() {
            if (generation != token || Thread.currentThread().isInterrupted) throw InterruptedException()
        }
        fun measure(block: () -> Long): Long? {
            checkCurrent()
            return try {
                block().takeIf { it in 1..7000 }
            } catch (e: InterruptedException) {
                throw e
            } catch (_: Exception) {
                null
            } catch (_: LinkageError) {
                null
            }
        }
        task = executor.schedule(probe@{
            var latency: Long? = null
            fun sample(): Long? {
                val value = active?.let(::measure)
                checkCurrent()
                latency = value
                main.post { if (generation == token) onSample(current.profile.id, value) }
                return value
            }
            val winner = try {
                val measured = sample()
                val pool = TunnelConfigProvider.pool(context, current.profile.id)
                val ids = AutoBalance.batch(pool, cursor)
                cursor = if (pool.isEmpty()) 0 else (cursor + ids.size) % pool.size
                val candidates = ids.mapNotNull {
                    checkCurrent()
                    TunnelConfigProvider.candidate(context, it, current)
                }
                val best = AutoBalance.choose(candidates, measured, { request ->
                    measure {
                        ProfileProbe.measure(context, request.profile, request.chainExit) {
                            children.add(it)
                            checkCurrent()
                        }
                    }.also { millis ->
                        children.removeIf { !it.isAlive }
                        main.post { if (generation == token) onSample(request.profile.id, millis) }
                    }
                }, ::sample)
                checkCurrent()
                // Invalidate a winner edited, removed or reassigned by a subscription refresh.
                best?.takeIf { TunnelConfigProvider.candidate(context, it.profile.id, current) == it }
            } catch (_: InterruptedException) {
                return@probe
            } catch (_: Exception) {
                null
            }
            main.post { if (generation == token) onDone(winner, latency != null) }
        }, delaySeconds, TimeUnit.SECONDS)
    }

    fun cancel() {
        generation++
        task?.cancel(true)
        task = null
        children.forEach { runCatching { it.destroyForcibly() } }
        children.clear()
    }

    override fun close() {
        cancel()
        executor.shutdownNow()
        main.removeCallbacksAndMessages(null)
    }
}
