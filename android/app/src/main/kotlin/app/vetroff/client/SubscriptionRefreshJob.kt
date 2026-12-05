package app.vetroff.client

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import app.vetroff.client.core.SubscriptionImport
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

object SubscriptionUpdates {
    const val PROFILES_CHANGED = "app.vetroff.client.SUBSCRIPTIONS_REFRESHED"
    private const val JOB_ID = 18071
    private const val PREFERENCES = "subscription_updates"
    private const val ENABLED = "enabled"
    private val CHECK_INTERVAL = TimeUnit.HOURS.toMillis(1)

    fun enabled(context: Context): Boolean =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean): Boolean {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(ENABLED, enabled).apply()
        return reconcile(context)
    }

    fun reconcile(context: Context): Boolean = try {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        when {
            !enabled(context) || ProfileStore(context).read().subscriptions.none { it.autoRefresh } -> {
                scheduler.cancel(JOB_ID)
                true
            }
            scheduler.getPendingJob(JOB_ID)?.intervalMillis == CHECK_INTERVAL -> true
            else -> {
                val job = JobInfo.Builder(JOB_ID, ComponentName(context, SubscriptionRefreshJob::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(CHECK_INTERVAL)
                    .setPersisted(true)
                    .build()
                scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS
            }
        }
    } catch (failure: RuntimeException) {
        android.util.Log.w("VetrOFF", "Subscription scheduling is unavailable", failure)
        false
    }
}

class SubscriptionRefreshJob : JobService() {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var running: JobParameters? = null
    private var work: Future<*>? = null

    override fun onStartJob(params: JobParameters): Boolean {
        if (!SubscriptionUpdates.enabled(this)) return false
        val network = params.network ?: return false
        val store = ProfileStore(this)
        val now = System.currentTimeMillis()
        val subscriptions = store.read().subscriptions.filter { it.shouldAutoRefresh(now) }
        if (subscriptions.isEmpty()) return false

        running = params
        work = worker.submit {
            for (source in subscriptions) {
                if (Thread.currentThread().isInterrupted) return@submit
                val result = runCatching {
                    SubscriptionImport.fetch(source.url) { network.openConnection(it) as HttpsURLConnection }
                }.getOrNull()
                if (Thread.currentThread().isInterrupted) return@submit
                val time = System.currentTimeMillis()
                main.post {
                    if (running !== params || !SubscriptionUpdates.enabled(this)) return@post
                    runCatching {
                        TunnelClient.refresh(this)
                        store.update {
                            val current = if (TunnelClient.activeProfileId == null) it.pruneRemovedProfiles() else it
                            current.refreshSubscription(source, result?.profiles, time, TunnelClient.activeProfileId,
                                usage = result?.usage)
                        }
                    }.onSuccess { changed ->
                        if (changed) sendBroadcast(Intent(SubscriptionUpdates.PROFILES_CHANGED).setPackage(packageName))
                    }.onFailure { TunnelLog.add("Не удалось сохранить обновление подписки", TunnelLog.Level.ERROR) }
                }
            }
            main.post {
                if (running === params) {
                    running = null
                    work = null
                    jobFinished(params, false)
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running = null
        work?.cancel(true)
        work = null
        return SubscriptionUpdates.enabled(this)
    }

    override fun onDestroy() {
        running = null
        worker.shutdownNow()
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
