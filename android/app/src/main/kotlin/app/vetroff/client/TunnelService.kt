package app.vetroff.client

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import app.vetroff.client.core.ConnectionStatus
import app.vetroff.client.core.Profile
import app.vetroff.client.core.Protocol
import app.vetroff.client.core.TrafficCounters
import app.vetroff.client.core.TrafficSample
import com.vetroff.androidtun.Androidtun
import com.vetroff.androidtun.Session
import java.util.concurrent.Future
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

class TunnelService : VpnService() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = ScheduledThreadPoolExecutor(1).apply {
        setExecuteExistingDelayedTasksAfterShutdownPolicy(false)
        setContinueExistingPeriodicTasksAfterShutdownPolicy(false)
        removeOnCancelPolicy = true
    }
    private var tun: ParcelFileDescriptor? = null
    private var session: Session? = null
    private var socks: SocksTunnel? = null
    private var previousTraffic: TrafficCounters? = null
    @Volatile private var closing = false
    private lateinit var connectivity: ConnectivityManager
    private var observingNetworks = false
    private var pendingNetworkUpdate: Future<*>? = null
    private var startup: Future<*>? = null
    private var monitor: Future<*>? = null
    private var ownsTunnel = false
    private var destroyed = false
    private var stoppedStatus: ConnectionStatus? = null

    private val networkUpdate = Runnable {
        try {
            session?.takeIf { !closing && it.running() }?.notifyNetworkChange()
        } catch (_: Exception) {
            failTunnel("Ядро не смогло обработать смену сети")
        } catch (_: LinkageError) {
            failTunnel("Ядро недоступно при смене сети")
        }
    }

    private val networks = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = networkChanged()
        override fun onLost(network: Network) = networkChanged()
    }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "VPN", NotificationManager.IMPORTANCE_LOW),
        )
        connectivity = getSystemService(ConnectivityManager::class.java)
        try {
            connectivity.registerNetworkCallback(
                NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(),
                networks,
                main,
            )
            observingNetworks = true
        } catch (_: RuntimeException) {
            TunnelLog.add("Android не разрешил отслеживать смену сети", TunnelLog.Level.ERROR)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (closing) return START_NOT_STICKY
        if (intent == null || intent.action == STOP) {
            stopTunnel(ConnectionStatus.IDLE)
            return START_NOT_STICKY
        }
        if (status.isActive) {
            if (!ownsTunnel) stopSelf(startId)
            return START_NOT_STICKY
        }
        ownsTunnel = true
        val id = intent.getStringExtra(PROFILE)
        val profile = ProfileStore(this).read().entries.firstOrNull { it.id == id }
        activeProfileId = profile?.id
        publish(ConnectionStatus.STARTING)
        try {
            startForeground(NOTIFICATION_ID, notification("Запуск туннеля…"))
        } catch (_: RuntimeException) {
            TunnelLog.add("Android не разрешил запустить службу VPN", TunnelLog.Level.ERROR)
            stopTunnel(ConnectionStatus.FAILED)
            return START_NOT_STICKY
        }
        startup = worker.submit { startTunnel(profile) }
        return START_NOT_STICKY
    }

    private fun startTunnel(profile: Profile?) {
        if (profile == null) {
            failTunnel("Профиль VPN не найден")
            return
        }
        try {
            if (closing) return
            if (!profile.protocol.accepts(profile.link)) {
                failTunnel("Профиль содержит неподдерживаемую конфигурацию")
                return
            }
            if (prepare(this) != null) {
                failTunnel("Нет разрешения Android на запуск VPN")
                return
            }
            val settings = TunnelSettingsStore(this).read()
            val builder = Builder().setSession("VetrOFF").setMtu(settings.mtu).setBlocking(false)
                .addAddress("198.18.0.1", 30).addAddress("fd00:1822::1", 64)
                .addRoute("0.0.0.0", 0).addRoute("::", 0)
            if (!configureAppRouting(builder)) {
                failTunnel("Для режима «Только выбранные через VPN» нет установленных приложений")
                return
            }
            if (profile.protocol != Protocol.VETROFF) {
                socks = SocksTunnel.prepare(this, profile) { closing }
            }
            if (closing) return
            if (profile.protocol == Protocol.NAIVE) builder.addDnsServer(SocksTunnel.NAIVE_DNS)
            else builder.addDnsServer(settings.dns4).addDnsServer(settings.dns6)
            val descriptor = builder.establish()
            if (descriptor == null) {
                failTunnel("Android не создал VPN-интерфейс")
                return
            }
            tun = descriptor
            if (closing) return
            if (profile.protocol == Protocol.VETROFF) {
                session = Androidtun.start(profile.link, descriptor.fd, settings.mtu, settings.dns4, settings.dns6, false)
            } else {
                checkNotNull(socks).attach(profile.protocol, descriptor.fd, settings.mtu)
            }
            main.post {
                if (!closing) {
                    monitor = worker.scheduleWithFixedDelay(::checkSession, 1, 1, TimeUnit.SECONDS)
                    publish(ConnectionStatus.READY)
                    getSystemService(NotificationManager::class.java)
                        .notify(NOTIFICATION_ID, notification("VPN-интерфейс запущен"))
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            failTunnel("Запуск VPN прерван")
        } catch (_: Exception) {
            failTunnel("Не удалось запустить VPN-интерфейс или ядро ${profile.protocol.label}")
        } catch (_: LinkageError) {
            failTunnel("Не удалось загрузить ядро ${profile.protocol.label}")
        }
    }

    private fun configureAppRouting(builder: Builder): Boolean {
        val routing = ProfileStore(this).appRouting()
        val include = routing.mode == AppRoutingMode.INCLUDE
        if (!include) builder.addDisallowedApplication(packageName)
        var added = false
        for (app in routing.selection - packageName) {
            try {
                if (include) builder.addAllowedApplication(app) else builder.addDisallowedApplication(app)
                added = true
            } catch (_: PackageManager.NameNotFoundException) {
                // Apps can be removed between saving the list and starting the VPN.
            }
        }
        // Android treats an empty allowlist as an unrestricted VPN.
        return !include || added
    }

    private fun checkSession() {
        if (closing) return
        val running = try {
            session?.running() ?: socks?.running() ?: false
        } catch (_: Exception) {
            failTunnel("Не удалось проверить состояние ядра")
            return
        } catch (_: LinkageError) {
            failTunnel("Ядро недоступно при проверке состояния")
            return
        }
        if (!running) {
            failTunnel("Ядро завершило работу")
            return
        }
        val stats = runCatching { socks?.trafficCounters() }.getOrNull()
        if (stats != null && stats.size >= 4) {
            val current = TrafficCounters(stats[3], stats[1], SystemClock.elapsedRealtime())
            traffic = current.sample(previousTraffic)
            previousTraffic = current
        }
    }

    private fun networkChanged() {
        if (closing) return
        pendingNetworkUpdate?.cancel(false)
        pendingNetworkUpdate = worker.submit(networkUpdate)
    }

    private fun failTunnel(reason: String) {
        main.post {
            if (!closing) {
                TunnelLog.add(reason, TunnelLog.Level.ERROR)
                stopTunnel(ConnectionStatus.FAILED)
            }
        }
    }

    private fun stopTunnel(finalStatus: ConnectionStatus) {
        if (closing) return
        closing = true
        startup?.cancel(true)
        monitor?.cancel(false)
        pendingNetworkUpdate?.cancel(false)
        if (ownsTunnel) publish(ConnectionStatus.STOPPING)
        worker.execute {
            val cleaned = closeTunnel()
            main.post {
                stoppedStatus = if (cleaned) finalStatus else ConnectionStatus.FAILED
                if (destroyed) {
                    if (ownsTunnel) publish(checkNotNull(stoppedStatus))
                } else {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        worker.shutdown()
    }

    private fun closeTunnel(): Boolean {
        // The Go session owns a duplicate. The SOCKS bridge borrows the original fd.
        val socksClosed = runCatching { socks?.close() }.isSuccess
        val deviceClosed = runCatching { tun?.close() }.isSuccess
        val sessionClosed = runCatching { session?.stop() }.isSuccess
        session = null
        socks = null
        tun = null
        if (!socksClosed || !deviceClosed || !sessionClosed) {
            TunnelLog.add("Ядро или интерфейс VPN не подтвердили остановку", TunnelLog.Level.ERROR)
            return false
        }
        return true
    }

    override fun onRevoke() {
        main.post { stopTunnel(ConnectionStatus.IDLE) }
    }

    override fun onDestroy() {
        destroyed = true
        if (observingNetworks) runCatching { connectivity.unregisterNetworkCallback(networks) }
        val stopped = stoppedStatus
        if (stopped != null && ownsTunnel) publish(stopped)
        else stopTunnel(ConnectionStatus.IDLE)
        super.onDestroy()
    }

    private fun publish(value: ConnectionStatus) {
        if (value != ConnectionStatus.READY) traffic = null
        status = value
        if (!value.isActive) {
            activeProfileId = null
            runCatching { ProfileStore(this).update { it.pruneRemovedProfiles() } }
        }
        val event = when (value) {
            ConnectionStatus.IDLE -> "Туннель закрыт"
            ConnectionStatus.STARTING -> "Запуск VPN"
            ConnectionStatus.READY -> "Локальный TUN запущен"
            ConnectionStatus.STOPPING -> "Закрытие VPN"
            ConnectionStatus.FAILED -> "VPN отключён из-за ошибки"
        }
        TunnelLog.add(event, if (value == ConnectionStatus.FAILED) TunnelLog.Level.ERROR else TunnelLog.Level.INFO)
        sendBroadcast(Intent(STATE_CHANGED).setPackage(packageName))
    }

    private fun notification(message: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, TunnelService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL).setContentTitle("VetrOFF").setContentText(message)
            .setSmallIcon(R.drawable.vetroff_notification).setOngoing(true).setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Отключить", stop).build()).build()
    }

    companion object {
        const val STATE_CHANGED = "app.vetroff.client.STATE_CHANGED"
        const val STOP = "app.vetroff.client.STOP"
        const val PROFILE = "profile"
        @Volatile var traffic: TrafficSample? = null
            private set
        @Volatile var activeProfileId: String? = null
            private set
        @Volatile var status = ConnectionStatus.IDLE
            private set

        private const val CHANNEL = "tunnel"
        private const val NOTIFICATION_ID = 1
    }
}
