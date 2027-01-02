package app.vetroff.client

import app.vetroff.client.core.VetroffCongestion
import app.vetroff.client.core.AuditOptions
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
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
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import app.vetroff.client.core.AutoBalance
import app.vetroff.client.core.ConnectionStatus
import app.vetroff.client.core.Inspection
import app.vetroff.client.core.RatePoint
import app.vetroff.client.core.appendSample
import app.vetroff.client.core.Protocol
import app.vetroff.client.core.RecoveryPolicy
import app.vetroff.client.core.TrafficCounters
import app.vetroff.client.core.TrafficSample
import app.vetroff.client.core.VetroffTraffic
import com.vetroff.androidsdk.Androidsdk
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
    private val balancer = RouteBalancer(this)
    private val auditScope = MainScope()
    private val accessMonitor = AccessMonitor(this, auditScope, ::accessChanged)
    private var showingRestriction = false

    private fun accessChanged(report: AccessReport) {
        accessReport = report
        if (status == ConnectionStatus.READY && !closing && showingRestriction != accessMonitor.alert) {
            showConnectedNotification()
        }
    }

    private var tun: ParcelFileDescriptor? = null
    private var session: Session? = null
    private var socks: SocksTunnel? = null
    private val statusRefresh = app.vetroff.client.core.StatusRefresh()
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
    private val childProcesses = java.util.concurrent.CopyOnWriteArrayList<Process>()
    private val stopDeadline = Runnable(::forceStop)
    private var recoveryEnabled = false
    private var lastPolicyCheck = 0L
    private var recoveryRequest: TunnelRequest? = null
    private var everReady = false
    private var readyAt = 0L
    private var lastSwitchAt: Long? = null
    private var attempts = 0
    private var cleaningForRecovery = false
    private var waitingForRecovery = false
    private val underlyingNetworks = mutableSetOf<Network>()
    private var lostAllNetworks = false
    private val retry = Runnable(::retryTunnel)
    private val networkSettled = Runnable {
        if (!closing && underlyingNetworks.isNotEmpty() && lostAllNetworks) {
            lostAllNetworks = false
            if (waitingForRecovery) scheduleRecovery()
            else if (recoveryEnabled && status == ConnectionStatus.READY &&
                recoveryRequest?.profile?.protocol != Protocol.VETROFF) {
                recover("Сеть восстановилась, перезапуск ядра")
            }
        }
    }

    private val networkUpdate = Runnable {
        try {
            statusRefresh.reset()
            session?.takeIf { !closing && it.running() }?.notifyNetworkChange()
        } catch (_: Exception) {
            failTunnel("Ядро не смогло обработать смену сети", true)
        } catch (_: LinkageError) {
            failTunnel("Ядро недоступно при смене сети")
        }
    }

    private val networks = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (underlyingNetworks.add(network)) networkChanged()
        }

        override fun onLost(network: Network) {
            if (!underlyingNetworks.remove(network)) return
            if (underlyingNetworks.isEmpty()) lostAllNetworks = true
            networkChanged()
        }
    }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(VpnNotifications.CHANNEL, "VPN", NotificationManager.IMPORTANCE_LOW),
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
            TunnelLog.add("Android не разрешил отслеживать смену сети", TunnelLog.Level.ERROR, TunnelLog.Source.VPN)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (closing) return START_NOT_STICKY
        refreshSystemPolicy()
        if (intent?.action == NETWORK_AUDIT) {
            if (!ownsTunnel) stopSelf(startId)
            else {
                val options = AuditOptions.decode(intent.getStringExtra(AuditOptions.KEY))
                recoveryRequest = recoveryRequest?.copy(audit = options)
                if (status == ConnectionStatus.READY) {
                    accessMonitor.configure(options)
                    if (intent.getBooleanExtra("run", false)) accessMonitor.start()
                    if (intent.getBooleanExtra("cancel", false)) accessMonitor.cancelCheck()
                }
            }
            return START_NOT_STICKY
        }
        if (intent?.action == REFRESH_NOTIFICATION) {
            if (!ownsTunnel) stopSelf(startId)
            else {
                recoveryRequest = recoveryRequest?.copy(dynamicNotification = intent.getBooleanExtra("dynamicNotification", true))
                if (status == ConnectionStatus.READY) showConnectedNotification()
            }
            return START_NOT_STICKY
        }
        if (intent?.action == STOP) {
            if (systemAlwaysOn) {
                TunnelLog.add("Отключение постоянного VPN выполняется в настройках Android", TunnelLog.Level.WARN, TunnelLog.Source.VPN)
                return START_NOT_STICKY
            }
            stopTunnel(ConnectionStatus.IDLE)
            return START_NOT_STICKY
        }
        val systemStart = systemAlwaysOn && (intent == null || intent.action == SERVICE_INTERFACE)
        if (!systemStart && intent == null) {
            stopTunnel(ConnectionStatus.IDLE)
            return START_NOT_STICKY
        }
        if (status.isActive) {
            if (!ownsTunnel) stopSelf(startId)
            return START_NOT_STICKY
        }
        ownsTunnel = true
        VpnNotifications.clearAlert(this)
        val request = if (systemStart) null else intent?.let(TunnelRequest::parse)
        recoveryEnabled = request?.autoRecover == true
        recoveryRequest = request
        activeProfileId = request?.takeUnless { it.settings.autoBalance }?.profile?.id
        publish(ConnectionStatus.STARTING)
        try {
            startForeground(NOTIFICATION_ID, notification("Запуск туннеля…"))
        } catch (_: RuntimeException) {
            TunnelLog.add("Android не разрешил запустить службу VPN", TunnelLog.Level.ERROR, TunnelLog.Source.VPN)
            stopTunnel(ConnectionStatus.FAILED)
            return START_NOT_STICKY
        }
        if (!systemStart) {
            startInitial(request)
        } else {
            startup = worker.submit {
                val selected = TunnelConfigProvider.selected(this)
                main.post {
                    if (closing) return@post
                    refreshSystemPolicy()
                    if (!systemAlwaysOn) {
                        stopTunnel(ConnectionStatus.IDLE)
                        return@post
                    }
                    if (selected == null) {
                        TunnelLog.add("Для постоянного VPN нет доступного профиля", TunnelLog.Level.ERROR, TunnelLog.Source.VPN)
                        stopTunnel(ConnectionStatus.FAILED)
                        return@post
                    }
                    recoveryEnabled = selected.autoRecover
                    recoveryRequest = selected
                    startInitial(selected)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startInitial(request: TunnelRequest?) {
        if (request == null || !request.settings.autoBalance) {
            activeProfileId = request?.profile?.id
            startup = worker.submit { startTunnel(request) }
            return
        }
        if (prepare(this) != null) {
            failTunnel("Нет разрешения Android на запуск VPN")
            return
        }
        updateNotification("Автовыбор сервера…")
        balancer.selectInitial(request) { selected, samples ->
            if (closing) return@selectInitial
            if (selected == null) {
                failTunnel("Список доступных серверов изменился. Повторите подключение.")
                return@selectInitial
            }
            activeProfileId = selected.profile.id
            recoveryRequest = selected
            recentLatencies = samples.filterKeys { it != selected.profile.id }
                .mapValues { longArrayOf(SystemClock.elapsedRealtimeNanos(), it.value) }
            startup = worker.submit { startTunnel(selected) }
        }
    }

    private fun startTunnel(request: TunnelRequest?) {
        if (request == null) {
            failTunnel("Некорректный профиль или параметры VPN")
            return
        }
        val profile = request.profile
        val effectiveProtocol = request.chainExit?.protocol ?: profile.protocol
        try {
            if (closing) return
            if (prepare(this) != null) {
                failTunnel("Нет разрешения Android на запуск VPN")
                return
            }
            if (profile.protocol == Protocol.VETROFF) {
                try {
                    Androidsdk.validateLink(profile.link)
                } catch (_: Exception) {
                    failTunnel("VetroffProxy не принял профиль. Проверьте ссылку и параметры TLS.", request.settings.autoBalance)
                    return
                }
            }
            val startedAt = SystemClock.elapsedRealtime()
            val settings = request.settings
            val congestion = if (profile.protocol == Protocol.VETROFF &&
                (settings.vetroffTcpCongestion != "auto" || settings.vetroffQuicCongestion != "auto")) {
                val fields = app.vetroff.client.core.ProfileForm.parseVetroff(profile.link)
                val choices = VetroffCongestion.choices(Androidsdk.congestionProfilesJSON("en"), fields?.tlsBackend == "go")
                VetroffCongestion.resolve(fields, settings.vetroffTcpCongestion, settings.vetroffQuicCongestion, choices)
            } else VetroffCongestion.Selection()
            if (congestion.unavailable) {
                TunnelLog.add("VetroffProxy · недоступный алгоритм заменён на «Авто» для этого подключения",
                    TunnelLog.Level.WARN, TunnelLog.Source.VPN)
            }
            val plan = app.vetroff.client.core.TunnelRoutePlan.create(
                effectiveProtocol, settings.ipv6,
                settings.dns4, settings.dns6, request.excludedRoutes,
                android.os.Build.VERSION.SDK_INT >= 33, isLockdownEnabled,
            )
            val ipv6 = plan.ipv6
            val builder = Builder().setSession("VetrOFF").setMtu(settings.mtu).setBlocking(false)
                .addAddress(app.vetroff.client.core.TunnelRoutePlan.TUN_IPV4, 30).addRoute("0.0.0.0", 0)
            if (ipv6) builder.addAddress(app.vetroff.client.core.TunnelRoutePlan.TUN_IPV6, 64).addRoute("::", 0)
            // Omitting every IPv6 address, route and DNS server blocks that family for VPN apps.
            val routedApps = configureAppRouting(builder, request.include, request.apps)
            if (request.include && routedApps == 0) {
                failTunnel("Для режима «Только выбранные через VPN» нет установленных приложений")
                return
            }
            val dns = plan.dns
            val dnsFilter = request.dnsFilterRules.isNotBlank() &&
                app.vetroff.client.core.DnsFilterPolicy.supported(effectiveProtocol)
            dns.forEach { builder.addDnsServer(it) }
            if (profile.protocol != Protocol.VETROFF) {
                socks = SocksTunnel.prepare(this, profile, request.chainExit, { childProcesses.add(it) }) { closing }
            }
            if (closing) return
            val routes = plan.exclusions
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                routes.accepted.forEach { builder.excludeRoute(android.net.IpPrefix(it.address, it.length)) }
            }
            val routeWarnings = routes.rejected.groupingBy { it.reason }.eachCount().entries.joinToString(", ") {
                val title = when (it.key) {
                    app.vetroff.client.core.RouteExclusions.Rejection.LOCKDOWN -> "системная блокировка"
                    app.vetroff.client.core.RouteExclusions.Rejection.UNSUPPORTED_ANDROID -> "версия Android"
                    app.vetroff.client.core.RouteExclusions.Rejection.IPV6_DISABLED -> "IPv6 отключён"
                    app.vetroff.client.core.RouteExclusions.Rejection.RESERVED_RANGE -> "служебная сеть"
                    app.vetroff.client.core.RouteExclusions.Rejection.DNS_CONFLICT -> "пересечение DNS"
                    app.vetroff.client.core.RouteExclusions.Rejection.REDUNDANT -> "покрыто другой подсетью"
                }
                "$title: ${it.value}"
            }
            if (routeWarnings.isNotEmpty()) TunnelLog.add("IP-исключения: $routeWarnings", TunnelLog.Level.WARN, TunnelLog.Source.VPN)
            val descriptor = builder.establish()
            if (descriptor == null) {
                failTunnel("Android не создал VPN-интерфейс")
                return
            }
            // During an automatic switch keep the old descriptor until Android replaces it.
            val old = tun
            tun = descriptor
            old?.close()
            if (closing) return
            if (profile.protocol == Protocol.VETROFF) {
                session = Androidtun.startProtectedWithCongestion(
                    profile.link,
                    descriptor.fd,
                    settings.mtu,
                    settings.dns4,
                    settings.dns6,
                    settings.vetroffTcpOnly,
                    congestion.tcp, congestion.quic,
                    com.vetroff.androidtun.SocketProtector { fd -> protect(fd) },
                )
                if (request.lanConfig.enabled) {
                    TunnelLog.add("Раздача по LAN недоступна для VetroffProxy (прямой TUN AAR)", TunnelLog.Level.WARN, TunnelLog.Source.LAN)
                }
            } else {
                checkNotNull(socks).attach(
                    effectiveProtocol, descriptor, settings.mtu, ipv6,
                    if (dnsFilter) request.dnsFilterRules else "", dns,
                    request.lanConfig.takeIf { it.enabled },
                )
            }
            main.post {
                if (!closing) {
                    everReady = true
                    readyAt = SystemClock.elapsedRealtime()
                    connectedSinceElapsed = readyAt
                    lanActive = socks?.lanActive == true
                    val chainText = request.chainExit?.let { exit ->
                        "${profile.name.ifBlank { profile.protocol.label }} → ${exit.name.ifBlank { exit.protocol.label }}"
                    }
                    chainSummary = chainText
                    appliedParameters = buildString {
                        append("MTU ${settings.mtu} · ")
                        append(if (ipv6) "IPv4/IPv6" else "IPv4")
                        if (congestion.tcp != "auto") append(" · TCP " + congestion.tcp)
                        if (congestion.quic != "auto") append(" · QUIC " + congestion.quic)
                        if (profile.protocol == Protocol.VETROFF && settings.vetroffTcpOnly) append(" · TCP-only")
                        append("\nDNS: ").append(dns.joinToString(", "))
                        append("\nDNS-фильтр: ").append(when {
                            dnsFilter -> "активен (${request.dnsFilterRules.lines().size} правил)"
                            request.dnsFilterRules.isNotBlank() -> "не поддерживается ядром"
                            else -> "выключен"
                        })
                        if (chainText != null) append("\nЦепочка: $chainText")
                        if (lanActive) append("\nLAN-прокси: порт ${request.lanConfig.port}")
                        append("\nIP-исключения: ${routes.accepted.size} из ${routes.requested}")
                        if (routeWarnings.isNotEmpty()) append("\nПропущено: $routeWarnings")
                        append("\nЗапуск: ${readyAt - startedAt} мс")
                    }
                    route = RouteSnapshot.capture(request, plan, dnsFilter, routedApps, readyAt - startedAt, lanActive)
                    rateHistory = emptyList()
                    activeSocks = socks
                    activeSession = session
                    monitor = worker.scheduleWithFixedDelay(::checkSession, 1, 1, TimeUnit.SECONDS)
                    publish(ConnectionStatus.READY)
                    accessMonitor.configure(recoveryRequest?.audit ?: request.audit, force = true)
                    scheduleBalance(0, recentLatencies.keys)
                    showConnectedNotification()
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            failTunnel("Запуск VPN прерван")
        } catch (_: Exception) {
            failTunnel("Не удалось запустить VPN-интерфейс или ядро ${profile.protocol.label}", true)
        } catch (_: LinkageError) {
            failTunnel("Не удалось загрузить ядро ${profile.protocol.label}")
        }
    }

    private fun configureAppRouting(builder: Builder, include: Boolean, apps: List<String>): Int {
        if (!include) builder.addDisallowedApplication(packageName)
        var added = 0
        for (app in apps - packageName) {
            try {
                if (include) builder.addAllowedApplication(app) else builder.addDisallowedApplication(app)
                added++
            } catch (_: PackageManager.NameNotFoundException) {
                // Apps can be removed between saving the list and starting the VPN.
            }
        }
        return added
    }

    private fun refreshSystemPolicy() {
        systemAlwaysOn = runCatching { isAlwaysOn }.getOrDefault(false)
        systemLockdown = runCatching { isLockdownEnabled }.getOrDefault(false)
    }

    private fun checkSession() {
        if (closing) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastPolicyCheck >= 5000L) {
            lastPolicyCheck = now
            main.post {
                if (!closing) {
                    refreshSystemPolicy()
                    if (status == ConnectionStatus.READY) accessMonitor.networkChanged()
                }
            }
        }
        val running = try {
            session?.running() ?: socks?.running() ?: false
        } catch (_: Exception) {
            failTunnel("Не удалось проверить состояние ядра", true)
            return
        } catch (_: LinkageError) {
            failTunnel("Ядро недоступно при проверке состояния")
            return
        }
        if (!running) {
            failTunnel("Ядро завершило работу", true)
            return
        }
        // hev-socks5-tunnel: [tx packets, tx bytes, rx packets, rx bytes]; VetroffProxy AAR: aggregate JSON.
        val snapshot = session?.let { runCatching { VetroffTraffic.snapshot(it.trafficJSON()) }.getOrNull() }
        udpOversize = snapshot?.oversize
        val totals = runCatching {
            socks?.trafficCounters()?.takeIf { it.size >= 4 }?.let { it[3] to it[1] }
        }.getOrNull() ?: snapshot?.totals
        session?.let { active ->
            val previous = previousTraffic
            val changed = totals == null || previous == null ||
                previous.receivedBytes != totals.first || previous.sentBytes != totals.second
            if (statusRefresh.due(now, changed)) {
                vetroffStatusJson = runCatching { active.statusJSON() }.getOrNull()
            }
        }
        if (totals != null) {
            val current = TrafficCounters(totals.first, totals.second, SystemClock.elapsedRealtime())
            val sample = current.sample(previousTraffic)
            traffic = sample
            rateHistory = rateHistory.appendSample(current.elapsedMillis, sample)
            previousTraffic = current
        }
    }

    private fun scheduleBalance(delay: Long, justTested: Set<String> = emptySet()) {
        val current = recoveryRequest ?: return
        if (!current.settings.autoBalance || closing || status != ConnectionStatus.READY) return
        if (observingNetworks && underlyingNetworks.isEmpty()) return
        val proxy = activeSocks
        val native = activeSession
        // Latency under a manual transfer is not representative. Discard the whole
        // comparison if a speed test overlaps any part of it.
        var transfer: Long? = null
        fun unaffected() = transfer == speedEpoch.get() && transfer?.rem(2L) == 0L
        balancer.schedule(current, delay, {
            if (transfer == null) transfer = speedEpoch.get()
            check(unaffected())
            proxy?.measureInternet() ?: checkNotNull(native).probeLatency()
        }, sample@{ id, millis ->
            if (!unaffected()) return@sample
            // Only keep the most recent batch. Do not send links or credentials over IPC.
            val samples = recentLatencies.toMutableMap()
            samples.remove(id)
            samples[id] = longArrayOf(SystemClock.elapsedRealtimeNanos(), millis ?: -1L)
            if (samples.size > AutoBalance.BATCH_SIZE + 1) samples.remove(samples.keys.first())
            recentLatencies = samples
        }, justTested) done@{ next, healthy ->
            if (!unaffected()) {
                scheduleBalance(AutoBalance.RETRY_DELAY_SECONDS)
                return@done
            }
            val now = SystemClock.elapsedRealtime()
            val coolingDown = lastSwitchAt?.let { now - it < 60_000L } == true
            if (next != null && (!healthy || !coolingDown)) {
                lastSwitchAt = now
                recover(if (healthy) "Автовыбор нашёл более быстрый сервер" else "Автовыбор нашёл доступный сервер", next)
            } else {
                val sampledAt = recentLatencies[current.profile.id]?.first()?.div(1_000_000L) ?: now
                val elapsed = (now - sampledAt).coerceAtLeast(0L) / 1000
                scheduleBalance(if (healthy) (AutoBalance.NORMAL_DELAY_SECONDS - elapsed).coerceAtLeast(1L)
                    else AutoBalance.RETRY_DELAY_SECONDS)
            }
        }
    }

    private fun networkChanged() {
        if (closing) return
        if (status == ConnectionStatus.READY) accessMonitor.networkChanged()
        // Invalidate pending diagnostics even if the same core survives the handover.
        if (status == ConnectionStatus.READY) revision++
        if (status == ConnectionStatus.READY && recoveryRequest?.settings?.autoBalance == true) {
            balancer.cancel()
            recentLatencies = emptyMap()
            scheduleBalance(3)
        }
        main.removeCallbacks(networkSettled)
        if (underlyingNetworks.isNotEmpty()) main.postDelayed(networkSettled, 1500L)
        if (waitingForRecovery) scheduleRecovery()
        if (cleaningForRecovery || waitingForRecovery) return
        pendingNetworkUpdate?.cancel(false)
        pendingNetworkUpdate = worker.submit(networkUpdate)
    }

    private fun failTunnel(reason: String, recoverable: Boolean = false) {
        main.post {
            if (!closing && !cleaningForRecovery && !waitingForRecovery) {
                if (recoverable && recoveryEnabled && (everReady || recoveryRequest?.settings?.autoBalance == true)) recover(reason)
                else {
                    TunnelLog.add(reason, TunnelLog.Level.ERROR, TunnelLog.Source.VPN)
                    stopTunnel(ConnectionStatus.FAILED)
                }
            }
        }
    }

    private fun recover(reason: String, replacement: TunnelRequest? = null) {
        if (closing || cleaningForRecovery || waitingForRecovery) return
        if (status == ConnectionStatus.READY && RecoveryPolicy.canReset(SystemClock.elapsedRealtime() - readyAt)) attempts = 0
        TunnelLog.add(reason, if (replacement != null) TunnelLog.Level.INFO else TunnelLog.Level.ERROR, TunnelLog.Source.VPN)
        if (replacement == null && (attempts >= RecoveryPolicy.MAX_RETRIES || recoveryRequest == null)) {
            TunnelLog.add("Лимит восстановления исчерпан", TunnelLog.Level.ERROR, TunnelLog.Source.VPN)
            stopTunnel(ConnectionStatus.FAILED)
            return
        }
        cleaningForRecovery = true
        balancer.cancel()
        val retainTun = recoveryRequest?.settings?.autoBalance == true
        monitor?.cancel(false)
        pendingNetworkUpdate?.cancel(false)
        main.removeCallbacks(retry)
        publish(ConnectionStatus.STARTING)
        updateNotification(if (replacement == null) "Восстановление VPN…" else "Смена сервера…")
        main.postDelayed(stopDeadline, STOP_TIMEOUT_MS)
        worker.execute {
            val cleaned = closeTunnel(keepInterface = retainTun)
            previousTraffic = null
            statusRefresh.reset()
            main.post {
                if (closing) return@post
                main.removeCallbacks(stopDeadline)
                cleaningForRecovery = false
                if (!cleaned) {
                    forceStop()
                    return@post
                }
                if (replacement != null) {
                    startReplacement(replacement)
                } else {
                    waitingForRecovery = true
                    scheduleRecovery()
                }
            }
        }
    }

    private fun scheduleRecovery() {
        main.removeCallbacks(retry)
        if (closing || !waitingForRecovery) return
        if (observingNetworks && underlyingNetworks.isEmpty()) {
            updateNotification("Ожидание сети…")
            return
        }
        val delay = RecoveryPolicy.delayMillis(attempts)
        main.postDelayed(retry, delay)
    }

    private fun retryTunnel() {
        if (closing || !waitingForRecovery) return
        if (observingNetworks && underlyingNetworks.isEmpty()) return
        if (prepare(this) != null) {
            stopTunnel(ConnectionStatus.IDLE)
            return
        }
        waitingForRecovery = false
        lostAllNetworks = false
        attempts++
        TunnelLog.add("Восстановление VPN: попытка $attempts из ${RecoveryPolicy.MAX_RETRIES}", TunnelLog.Level.INFO, TunnelLog.Source.VPN)
        val request = checkNotNull(recoveryRequest)
        if (request.settings.autoBalance) {
            balancer.schedule(request, 0, null, { _, _ -> }) { alternative, _ ->
                if (!closing) startReplacement(alternative ?: request)
            }
        } else {
            startup = worker.submit { startTunnel(request) }
        }
    }

    private fun startReplacement(request: TunnelRequest) {
        recoveryRequest = request
        activeProfileId = request.profile.id
        publish(ConnectionStatus.STARTING)
        startup = worker.submit { startTunnel(request) }
    }

    private fun stopTunnel(finalStatus: ConnectionStatus) {
        if (closing) return
        closing = true
        balancer.close()
        main.removeCallbacks(retry)
        main.removeCallbacks(networkSettled)
        waitingForRecovery = false
        startup?.cancel(true)
        monitor?.cancel(false)
        pendingNetworkUpdate?.cancel(false)
        if (ownsTunnel) publish(ConnectionStatus.STOPPING)
        main.postDelayed(stopDeadline, STOP_TIMEOUT_MS)
        worker.execute {
            val cleaned = try {
                closeTunnel()
            } finally {
                worker.shutdown()
            }
            main.post {
                main.removeCallbacks(stopDeadline)
                if (!cleaned) {
                    forceStop()
                    return@post
                }
                stoppedStatus = finalStatus
                if (destroyed) {
                    if (ownsTunnel) publish(checkNotNull(stoppedStatus))
                } else {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    private fun forceStop() {
        childProcesses.forEach { runCatching { it.destroyForcibly() } }
        childProcesses.clear()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    private fun closeTunnel(keepInterface: Boolean = false): Boolean {
        val socksClosed = runCatching { socks?.close() }.isSuccess
        val deviceClosed = keepInterface || runCatching { tun?.close() }.isSuccess
        val sessionClosed = runCatching { session?.stop() }.isSuccess
        session = null
        socks = null
        if (!keepInterface) tun = null
        if (socksClosed) childProcesses.clear()
        if (!socksClosed || !deviceClosed || !sessionClosed) {
            TunnelLog.add("Ядро или интерфейс VPN не подтвердили остановку", TunnelLog.Level.ERROR, TunnelLog.Source.VPN)
            return false
        }
        return true
    }

    override fun onRevoke() {
        main.post { stopTunnel(ConnectionStatus.IDLE) }
    }

    override fun onDestroy() {
        destroyed = true
        auditScope.cancel()
        if (observingNetworks) runCatching { connectivity.unregisterNetworkCallback(networks) }
        systemAlwaysOn = false
        systemLockdown = false
        val stopped = stoppedStatus
        if (stopped != null && ownsTunnel) publish(stopped)
        else stopTunnel(ConnectionStatus.IDLE)
        super.onDestroy()
    }

    private fun publish(value: ConnectionStatus) {
        if (value != ConnectionStatus.READY) {
            showingRestriction = false
            accessMonitor.clear()
            activeSocks = null
            activeSession = null
            recentLatencies = emptyMap()
            traffic = null
            route = null
            rateHistory = emptyList()
            appliedParameters = null
            connectedSinceElapsed = 0L
            vetroffStatusJson = null
            udpOversize = null
            lanActive = false
            chainSummary = null
        }
        status = value
        if (!value.isActive) activeProfileId = null
        handled = true
        revision++
        val event = when (value) {
            ConnectionStatus.IDLE -> "Туннель закрыт"
            ConnectionStatus.STARTING -> "Запуск VPN"
            ConnectionStatus.READY -> "Локальный TUN запущен"
            ConnectionStatus.STOPPING -> "Закрытие VPN"
            ConnectionStatus.FAILED -> "VPN отключён из-за ошибки"
        }
        TunnelLog.add(event, if (value == ConnectionStatus.FAILED) TunnelLog.Level.ERROR else TunnelLog.Level.INFO, TunnelLog.Source.VPN)
        sendBroadcast(Intent(STATE_CHANGED).setPackage(packageName))
    }

    private fun showConnectedNotification() {
        val request = recoveryRequest ?: return
        val profile = request.profile
        val title = chainSummary ?: listOf(profile.name, profile.protocol.label).filter(String::isNotBlank).distinct().joinToString(" · ")
        showingRestriction = accessMonitor.alert
        val prefix = if (showingRestriction) "Ограничения БС · " else ""
        updateNotification(prefix + when {
            !request.dynamicNotification -> "VPN подключён"
            request.settings.autoBalance -> "Авто · $title"
            else -> title
        })
    }

    private fun updateNotification(message: String) {
        try {
            if (VpnNotifications.enabled(this)) {
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(message))
            }
        } catch (_: SecurityException) {
            // Permission may be revoked between checking it and posting the update.
        }
    }

    private fun notification(message: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = if (systemAlwaysOn) {
            PendingIntent.getActivity(this, 2, Intent(android.provider.Settings.ACTION_VPN_SETTINGS), PendingIntent.FLAG_IMMUTABLE)
        } else PendingIntent.getService(this, 1, Intent(this, TunnelService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, VpnNotifications.CHANNEL).setContentTitle("VetrOFF").setContentText(message)
            .setCategory(Notification.CATEGORY_SERVICE).setOnlyAlertOnce(true).setShowWhen(false)
            .apply {
                if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            }
            .setSmallIcon(R.drawable.vetroff_notification).setOngoing(true).setContentIntent(open)
            .addAction(Notification.Action.Builder(null, if (systemAlwaysOn) "Настройки VPN" else "Отключить", stop).build()).build()
    }

    companion object {
        const val STATE_CHANGED = "app.vetroff.client.STATE_CHANGED"
        const val STOP = "app.vetroff.client.STOP"
        const val NETWORK_AUDIT = "app.vetroff.client.NETWORK_AUDIT"
        @Volatile private var accessReport = AccessReport()
        const val REFRESH_NOTIFICATION = "app.vetroff.client.REFRESH_NOTIFICATION"
        const val PROFILE = "profile"
        @Volatile var traffic: TrafficSample? = null
            private set
        @Volatile var activeProfileId: String? = null
            private set
        @Volatile var status = ConnectionStatus.IDLE
            private set
        @Volatile private var rateHistory = emptyList<RatePoint>()
        @Volatile private var route: Bundle? = null
        @Volatile private var appliedParameters: String? = null
        @Volatile private var connectedSinceElapsed = 0L
        @Volatile private var vetroffStatusJson: String? = null
        @Volatile private var udpOversize: Pair<Long, Long>? = null
        @Volatile private var lanActive = false
        @Volatile private var chainSummary: String? = null
        @Volatile private var systemAlwaysOn = false
        @Volatile private var systemLockdown = false
        @Volatile private var handled = false
        @Volatile private var revision = 0L
        @Volatile private var activeSocks: SocksTunnel? = null
        @Volatile private var activeSession: Session? = null
        @Volatile private var recentLatencies = emptyMap<String, LongArray>()
        private val speedEpoch = java.util.concurrent.atomic.AtomicLong()
        private val processStartedAt = SystemClock.elapsedRealtimeNanos()

        internal fun checkInternet(expected: Bundle, kind: Inspection? = null, auditKey: String? = null): Bundle? {
            val expectedRevision = expected.getLong("revision", -1)
            if (expected.getLong("process", -1) != processStartedAt) return null
            if (status != ConnectionStatus.READY || revision != expectedRevision) return null
            val proxy = activeSocks
            val native = activeSession
            if (proxy == null && native == null) return Bundle().apply { putBoolean("unavailable", true) }
            val result = Bundle()
            val speedTest = kind == Inspection.DOWNLOAD || kind == Inspection.UPLOAD
            val epoch = speedEpoch.get()
            if (speedTest && (epoch % 2L != 0L || !speedEpoch.compareAndSet(epoch, epoch + 1))) return null
            try {
                if (auditKey != null) {
                    if (!AuditRequests.permitted(auditKey)) return null
                    result.putString("result", proxy?.inspect(auditKey) ?: native?.inspect(auditKey))
                } else if (kind == null) {
                    (proxy?.measureInternet() ?: native?.probeLatency())?.takeIf { it in 1..7000 }
                        ?.let { result.putLong("millis", it) }
                } else {
                    val key = kind.name.lowercase()
                    result.putString("result", proxy?.inspect(key) ?: native?.inspect(key))
                }
            } catch (_: Exception) {
                result.clear()
            } catch (_: LinkageError) {
                result.clear()
            } finally {
                if (speedTest) speedEpoch.incrementAndGet()
            }
            if (status != ConnectionStatus.READY || revision != expectedRevision ||
                activeSocks !== proxy || activeSession !== native) return null
            return result
        }

        internal fun snapshot() = Bundle().apply {
            putString("status", status.name)
            putBundle("access", accessReport.bundle())
            putString("profile", activeProfileId)
            putBundle("route", route)
            val points = rateHistory
            if (points.isNotEmpty()) putLongArray("rates", LongArray(points.size * 3).also { out ->
                points.forEachIndexed { i, sample ->
                    out[3 * i] = sample.elapsed
                    out[3 * i + 1] = sample.down
                    out[3 * i + 2] = sample.up
                }
            })
            putBundle("latencies", Bundle().apply {
                recentLatencies.forEach { (id, sample) -> putLongArray(id, sample) }
            })
            putBoolean("handled", handled)
            putBoolean("alwaysOn", systemAlwaysOn)
            putBoolean("lockdown", systemLockdown)
            putString("appliedParameters", appliedParameters)
            putLong("connectedSince", connectedSinceElapsed)
            putString("vetroffStatus", vetroffStatusJson)
            udpOversize?.let { putLongArray("vetroffOversize", longArrayOf(it.first, it.second)) }
            putBoolean("lanActive", lanActive)
            putString("chainSummary", chainSummary)
            putLong("revision", revision)
            putLong("process", processStartedAt)
            traffic?.let {
                putLong("rx", it.receivedBytes)
                putLong("tx", it.sentBytes)
                putLong("rx_rate", it.receivedPerSecond ?: -1)
                putLong("tx_rate", it.sentPerSecond ?: -1)
            }
        }

        private const val NOTIFICATION_ID = 1
        private const val STOP_TIMEOUT_MS = 8000L
    }
}
