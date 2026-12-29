package app.vetroff.client

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.provider.Settings
import android.text.format.DateFormat
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import app.vetroff.client.core.AppSettingsSnapshot
import app.vetroff.client.core.ConnectionCheckHistory
import app.vetroff.client.core.ConnectionCheckHistory.Outcome
import app.vetroff.client.core.ConnectionCheckHistory.Scope
import app.vetroff.client.core.ConnectionStatus
import app.vetroff.client.core.IpRange
import app.vetroff.client.core.LanProxyConfig
import app.vetroff.client.core.Profile
import app.vetroff.client.core.ProfileBackup
import app.vetroff.client.core.ProfileTransfer
import app.vetroff.client.core.Profiles
import app.vetroff.client.core.Protocol
import app.vetroff.client.core.ProxyConfig
import app.vetroff.client.core.ReleaseChannel
import app.vetroff.client.core.RouteExclusions
import app.vetroff.client.core.ServerLatency
import app.vetroff.client.core.ServerOrder
import app.vetroff.client.core.ServerProbeResult
import app.vetroff.client.core.SettingsTransfer
import app.vetroff.client.core.Subscription
import app.vetroff.client.core.SubscriptionImport
import app.vetroff.client.core.SubscriptionInterval
import app.vetroff.client.core.TrafficFilterState
import app.vetroff.client.core.fastestServer
import app.vetroff.client.ui.AccentChoice
import app.vetroff.client.ui.DiagnosticCheckItem
import app.vetroff.client.ui.DiagnosticOutcome
import app.vetroff.client.ui.ImportPreviewState
import app.vetroff.client.ui.NativeBackground
import app.vetroff.client.ui.PAGE_DIAGNOSTICS
import app.vetroff.client.ui.PAGE_HOME
import app.vetroff.client.ui.RefreshPhase
import app.vetroff.client.ui.RegionalCatalogueLoader
import app.vetroff.client.ui.ShareTarget
import app.vetroff.client.ui.ThemeMode
import app.vetroff.client.ui.VetroffActions
import app.vetroff.client.ui.VetroffApp
import app.vetroff.client.ui.VetroffTheme
import app.vetroff.client.ui.VetroffUiState
import com.vetroff.androidsdk.Androidsdk
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.Future

class MainActivity : ComponentActivity() {
    private lateinit var profiles: ProfileStore
    private lateinit var tunnelStore: TunnelSettingsStore
    private val display by lazy { getSharedPreferences("display", MODE_PRIVATE) }
    private val diagnosticHistory by lazy { getSharedPreferences("diagnostic-history", MODE_PRIVATE) }
    private val worker = Executors.newSingleThreadExecutor()
    private val internetWorker = Executors.newSingleThreadExecutor()
    private val speedWorker = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())

    private var startupSplash: StartupSplash? = null
    private var uiState by mutableStateOf(VetroffUiState())
    private var screenStarted = false
    private var pendingProfileId: String? = null
    private var pendingConfigTarget: ShareTarget? = null
    private var pendingLogExport: String? = null
    private var pendingSettingsSecrets = false
    private var internetSession: TunnelClient.Session? = null
    private var speedJob: Future<*>? = null
    private var diagJob: Future<*>? = null
    private var frozenLog: List<TunnelLog.Entry>? = null
    private val clearRefreshPhase = Runnable {
        uiState = uiState.copy(refreshTargetId = null, refreshPhase = null)
    }

    private val probeDelegate = lazy {
        ServerProbeController(this) { publishProbeState() }
    }
    private val serverProbes by probeDelegate

    private val ticker = object : Runnable {
        override fun run() {
            if (!screenStarted) return
            syncState()
            handler.postDelayed(this, if (uiState.status.isActive || uiState.launching || uiState.pendingServerSwitch != null) 1000L else 2500L)
        }
    }

    private val events = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == SubscriptionUpdates.PROFILES_CHANGED) {
                val latest = profiles.read()
                if (probeDelegate.isInitialized()) serverProbes.retainProfiles(latest.entries)
                syncState()
                return
            }
            syncTunnel()
        }
    }

    // Activity Result launchers
    private val vpnPermissionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) startTunnel() else pendingProfileId = null
    }
    private val qrScannerLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) res.data?.getStringExtra(QrScannerActivity.RESULT_QR)?.let(::importRawText)
    }
    private val openProfileDocLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { runDoc({ ProfileDocument.read(contentResolver, it) }) { r ->
            val v = r.getOrNull()
            if (v.isNullOrBlank()) toast(tr("Не удалось прочитать профиль или QR-код.", "Could not read profile or QR."))
            else importRawText(v)
        } }
    }
    private val exportBackupLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let {
            val snap = profiles.read()
            runDoc({ contentResolver.openOutputStream(it)?.use { o -> o.write(ProfileBackup.encode(snap)) } ?: throw IOException() }) { r ->
                toast(if (r.isSuccess) tr("Копия сохранена.", "Backup saved.") else tr("Ошибка сохранения.", "Save failed."))
            }
        }
    }
    private val restoreBackupLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            runDoc({ ProfileBackup.decode(ProfileDocument.readText(contentResolver, it, ProfileBackup.MAX_BYTES)) }) { r ->
                val restored = r.getOrNull()
                if (restored == null) toast(tr("Некорректный файл копии.", "Invalid backup file."))
                else if (uiState.editable) updateProfiles { restored }
            }
        }
    }
    private val exportConfigLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val target = pendingConfigTarget
        pendingConfigTarget = null
        if (uri == null || target == null) return@registerForActivityResult
        runDoc({ contentResolver.openOutputStream(uri)?.use { it.write(target.data.toByteArray(Charsets.UTF_8)) } ?: throw IOException() }) { r ->
            toast(if (r.isSuccess) tr("Конфигурация сохранена.", "Configuration saved.") else tr("Не удалось сохранить.", "Save failed."))
        }
    }
    private val exportRoutingLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let {
            val routing = profiles.appRouting()
            runDoc({ contentResolver.openOutputStream(it)?.use { o -> o.write(AppRoutingBackup.encode(routing)) } ?: throw IOException() }) { r ->
                toast(if (r.isSuccess) tr("Правила приложений сохранены.", "App routing exported.") else tr("Ошибка сохранения.", "Export failed."))
            }
        }
    }
    private val restoreRoutingLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            runDoc({ AppRoutingBackup.decode(ProfileDocument.readText(contentResolver, it, AppRoutingBackup.MAX_BYTES)) }) { r ->
                val routing = r.getOrNull()
                if (routing == null) toast(tr("Некорректный файл правил.", "Invalid routing file."))
                else if (uiState.editable) saveAppRouting(routing, tr("Правила приложений восстановлены.", "App routing restored."))
            }
        }
    }
    private val exportSettingsLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let {
            val snap = currentSettingsSnapshot()
            val withSecrets = pendingSettingsSecrets
            runDoc({ contentResolver.openOutputStream(it)?.use { o -> o.write(SettingsTransfer.encode(snap, withSecrets)) } ?: throw IOException() }) { r ->
                toast(if (r.isSuccess) tr("Настройки сохранены.", "Settings exported.") else tr("Ошибка сохранения.", "Export failed."))
            }
        }
    }
    private val importSettingsLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            runDoc({ SettingsTransfer.decode(ProfileDocument.readText(contentResolver, it, SettingsTransfer.MAX_BYTES)) }) { r ->
                val decoded = r.getOrNull()
                if (decoded == null) toast(tr("Некорректный файл настроек.", "Invalid settings file."))
                else if (uiState.editable) applyImportedSettings(decoded)
            }
        }
    }
    private val exportLogLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val txt = pendingLogExport
        pendingLogExport = null
        if (uri == null || txt == null) return@registerForActivityResult
        runDoc({ contentResolver.openOutputStream(uri)?.use { it.write(txt.toByteArray(Charsets.UTF_8)) } ?: throw IOException() }) { r ->
            toast(if (r.isSuccess) tr("Журнал сохранён.", "Log exported.") else tr("Ошибка сохранения.", "Export failed."))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        profiles = ProfileStore(this)
        tunnelStore = TunnelSettingsStore(this)
        syncState()

        val initialPage = when (intent?.action) {
            "app.vetroff.client.SHOW_DIAGNOSTICS" -> PAGE_DIAGNOSTICS
            else -> PAGE_HOME
        }
        val openServers = intent?.action == "app.vetroff.client.SHOW_SERVERS"

        val composeView = ComposeView(this).apply {
            setContent {
                val systemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
                val darkBars = uiState.themeMode.isDark(systemDark)
                LaunchedEffect(darkBars) {
                    val style = if (darkBars) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                }
                VetroffTheme(
                    mode = uiState.themeMode,
                    accent = uiState.accent,
                    reduceMotion = uiState.reduceMotion,
                ) {
                    NativeBackground {
                        VetroffApp(
                            state = uiState,
                            actions = actionsImpl,
                            initialPage = initialPage,
                            openServersInitially = openServers,
                        )
                    }
                }
            }
        }

        val frame = FrameLayout(this).apply {
            addView(composeView, FrameLayout.LayoutParams(-1, -1))
        }
        setContentView(frame)

        if (savedInstanceState == null && intent.action == Intent.ACTION_MAIN) {
            startupSplash = StartupSplash(this, frame, display.getBoolean("reduceMotion", false)).also { it.show() }
        }
        if (savedInstanceState == null) {
            importShared(intent)
        }
    }

    override fun onStart() {
        super.onStart()
        screenStarted = true
        uiState = uiState.copy(launching = false)
        val filter = IntentFilter(TunnelService.STATE_CHANGED).apply { addAction(SubscriptionUpdates.PROFILES_CHANGED) }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(events, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(events, filter)
        TunnelClient.refresh(this)
        if (!TunnelClient.status.isActive) runCatching { profiles.update { it.pruneRemovedProfiles() } }
        completeServerSwitch()
        syncState()
        handler.post { SubscriptionUpdates.reconcile(this) }
        handler.removeCallbacks(ticker)
        handler.postDelayed(ticker, 1000L)
    }

    override fun onStop() {
        screenStarted = false
        handler.removeCallbacks(ticker)
        unregisterReceiver(events)
        super.onStop()
    }

    override fun onDestroy() {
        startupSplash?.remove()
        handler.removeCallbacks(clearRefreshPhase)
        speedJob?.cancel(true)
        diagJob?.cancel(true)
        if (probeDelegate.isInitialized()) serverProbes.close()
        speedWorker.shutdownNow()
        internetWorker.shutdownNow()
        worker.shutdownNow()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        importShared(intent)
    }

    private fun syncTunnel() {
        TunnelClient.refresh(this)
        uiState = uiState.copy(launching = false)
        if (!TunnelClient.status.isActive) runCatching { profiles.update { it.pruneRemovedProfiles() } }
        completeServerSwitch()
        syncState()
    }

    private fun syncState() {
        val info = runCatching { packageManager.getPackageInfo(packageName, 0) }.getOrNull()
        val pState = profiles.read()
        if (probeDelegate.isInitialized()) serverProbes.retainProfiles(pState.entries)
        val logs = frozenLog ?: TunnelClient.logs(this)
        uiState = uiState.copy(
            versionName = info?.versionName ?: "1.1.0",
            versionCode = info?.longVersionCode ?: 42L,
            profiles = pState,
            status = TunnelClient.status,
            activeProfileId = TunnelClient.activeProfileId,
            traffic = TunnelClient.traffic,
            connectedSinceElapsed = TunnelClient.connectedSinceElapsed,
            alwaysOn = TunnelClient.alwaysOn,
            lockdown = TunnelClient.lockdown,
            appliedParameters = TunnelClient.appliedParameters,
            vetroffStatusJson = TunnelClient.vetroffStatusJson,
            lanActive = TunnelClient.lanActive,
            chainSummary = TunnelClient.chainSummary,
            themeMode = ThemeMode.fromIndex(display.getInt("theme", 0)),
            accent = AccentChoice.fromStored(display.getString("accent", null)),
            language = AppLocale.current(this),
            reduceMotion = display.getBoolean("reduceMotion", false),
            haptics = display.getBoolean("haptics", true),
            smartSelection = display.getBoolean("smartSelection", false),
            signalStyle = display.getBoolean("signalStyle", false),
            dynamicNotification = display.getBoolean("dynamicNotification", true),
            subscriptionsAutoUpdate = SubscriptionUpdates.enabled(this),
            releaseChannel = ReleaseChannel.entries.firstOrNull { it.name == display.getString("releaseChannel", null) } ?: ReleaseChannel.STABLE,
            privacyConfigured = display.getBoolean("privacyConfigured", false),
            privacyCanRestore = display.contains("privacyBackupJson"),
            tunnelSettings = tunnelStore.read(),
            appRouting = profiles.appRouting(),
            excludedRoutes = tunnelStore.excludedRoutes(),
            trafficFilters = tunnelStore.trafficFilters(),
            lanConfig = tunnelStore.lanProxy(),
            detectedLanIp = uiState.detectedLanIp ?: LanNetworkInfo.detectHostIp(),
            chain = tunnelStore.chain(),
            serverOrder = ServerOrder.entries.firstOrNull { it.name == display.getString("serverOrder", null) } ?: ServerOrder.DEFAULT,
            networkStatusText = ConnectionDiagnostics.network(this),
            checkHistory = ConnectionCheckHistory.decode(diagnosticHistory.getString("entries", "[]").orEmpty()),
            logs = logs,
            logsPaused = frozenLog != null,
            bundledCores = uiState.bundledCores.ifEmpty { AppUpdates.bundledCores(this) },
            licenses = uiState.licenses.ifEmpty { AppUpdates.licenses(this) },
        )
    }

    private fun publishProbeState() {
        if (!probeDelegate.isInitialized()) return
        uiState = uiState.copy(
            probeResults = serverProbes.results.toMap(),
            probing = serverProbes.isTesting,
            probeCompleted = serverProbes.completed,
            probeTotal = serverProbes.total,
        )
    }

    private val actionsImpl = object : VetroffActions {
        override fun toggleConnection() = this@MainActivity.toggleConnection()
        override fun reconnectActive() = this@MainActivity.reconnectActive()
        override fun selectProfile(profile: Profile) = this@MainActivity.selectProfile(profile)
        override fun confirmReconnectSwitch(profile: Profile) = this@MainActivity.confirmReconnectSwitch(profile)
        override fun dismissReconnectSwitch() = this@MainActivity.dismissReconnectSwitch()
        override fun saveManualProfile(existing: Profile?, name: String, protocol: Protocol, link: String) = this@MainActivity.saveManualProfile(existing, name, protocol, link)
        override fun deleteProfile(profile: Profile) = this@MainActivity.deleteProfile(profile)
        override fun updateProfileMtu(profile: Profile, mtu: Int?) = this@MainActivity.updateProfileMtu(profile, mtu)
        override fun updateProfileDns(profile: Profile, dns4: String?, dns6: String?) = this@MainActivity.updateProfileDns(profile, dns4, dns6)
        override fun updateProfileTls(profile: Profile, sni: String?, pin: String?) = this@MainActivity.updateProfileTls(profile, sni, pin)
        override fun updateProfileBandwidth(profile: Profile, upMbps: Int?, downMbps: Int?) = this@MainActivity.updateProfileBandwidth(profile, upMbps, downMbps)
        override fun updateProfileHysteriaOptions(
            profile: Profile, fastOpen: Boolean, lazy: Boolean, hopIntervalSec: Int?, disablePmtud: Boolean,
            congestion: String?, bbrProfile: String?, disableChromeParrot: Boolean, disableLossComp: Boolean,
        ) = this@MainActivity.updateProfileHysteriaOptions(
            profile, fastOpen, lazy, hopIntervalSec, disablePmtud, congestion, bbrProfile, disableChromeParrot, disableLossComp,
        )
        override fun updateProfileNaiveOptions(
            profile: Profile, concurrency: Int?, noPostQuantum: Boolean, extraHeaders: String?,
            hostResolverRules: String?, tunnelTimeoutSec: Int?, idleTimeoutSec: Int?,
        ) = this@MainActivity.updateProfileNaiveOptions(
            profile, concurrency, noPostQuantum, extraHeaders, hostResolverRules, tunnelTimeoutSec, idleTimeoutSec,
        )
        override fun updateProfileMieruOptions(
            profile: Profile, multiplexing: String?, handshakeMode: String?, tcpFragment: Boolean?,
            tcpFragmentTarget: String?, lowEntropyMode: String?, nonceType: String?,
        ) = this@MainActivity.updateProfileMieruOptions(
            profile, multiplexing, handshakeMode, tcpFragment, tcpFragmentTarget, lowEntropyMode, nonceType,
        )
        override fun importFromClipboard() = this@MainActivity.importFromClipboard()
        override fun importFromFile() = this@MainActivity.importFromFile()
        override fun launchQrScanner() = this@MainActivity.launchQrScanner()
        override fun importRawText(raw: String) = this@MainActivity.importRawText(raw)
        override fun confirmImportPreview() = this@MainActivity.confirmImportPreview()
        override fun dismissImportPreview() = this@MainActivity.dismissImportPreview()
        override fun addSubscription(name: String, url: String, autoRefresh: Boolean, interval: SubscriptionInterval) =
            this@MainActivity.addSubscription(name, url, autoRefresh, interval)
        override fun refreshSubscription(subscription: Subscription) = this@MainActivity.refreshSubscription(subscription)
        override fun refreshAllSubscriptions() = this@MainActivity.refreshAllSubscriptions()
        override fun toggleSubscriptionAutoRefresh(subscription: Subscription) = this@MainActivity.toggleSubscriptionAutoRefresh(subscription)
        override fun setSubscriptionInterval(subscription: Subscription, interval: SubscriptionInterval) = this@MainActivity.setSubscriptionInterval(subscription, interval)
        override fun deleteSubscription(subscription: Subscription) = this@MainActivity.deleteSubscription(subscription)
        override fun openShare(target: ShareTarget) = this@MainActivity.openShare(target)
        override fun dismissShare() = this@MainActivity.dismissShare()
        override fun copySensitive(label: String, text: String) = this@MainActivity.copySensitive(label, text)
        override fun shareText(title: String, text: String) = this@MainActivity.shareText(title, text)
        override fun exportConfigurationToFile(target: ShareTarget) = this@MainActivity.exportConfigurationToFile(target)
        override fun testServer(profile: Profile) = this@MainActivity.testServer(profile)
        override fun testServers(profiles: List<Profile>) = this@MainActivity.testServers(profiles)
        override fun cancelProbes() = this@MainActivity.cancelProbes()
        override fun chooseFastestServer(candidates: List<Profile>) = this@MainActivity.chooseFastestServer(candidates)
        override fun setServerOrder(order: ServerOrder) = this@MainActivity.setServerOrder(order)
        override fun setSignalStyle(enabled: Boolean) = this@MainActivity.setSignalStyle(enabled)
        override fun setSmartSelection(enabled: Boolean) = this@MainActivity.setSmartSelection(enabled)
        override fun setThemeMode(mode: ThemeMode) = this@MainActivity.setThemeMode(mode)
        override fun setAccent(accent: AccentChoice) = this@MainActivity.setAccent(accent)
        override fun setLanguage(language: AppLanguage) = this@MainActivity.setLanguage(language)
        override fun setReduceMotion(enabled: Boolean) = this@MainActivity.setReduceMotion(enabled)
        override fun setHaptics(enabled: Boolean) = this@MainActivity.setHaptics(enabled)
        override fun setDynamicNotification(enabled: Boolean) = this@MainActivity.setDynamicNotification(enabled)
        override fun setSubscriptionsAutoUpdate(enabled: Boolean) = this@MainActivity.setSubscriptionsAutoUpdate(enabled)
        override fun setReleaseChannel(channel: ReleaseChannel) = this@MainActivity.setReleaseChannel(channel)
        override fun configurePrivacyPreset() = this@MainActivity.configurePrivacyPreset()
        override fun restorePrivacyPreset() = this@MainActivity.restorePrivacyPreset()
        override fun saveTunnelSettings(settings: TunnelSettings) = this@MainActivity.saveTunnelSettings(settings)
        override fun saveAppRouting(routing: AppRouting, toastMessage: String?) = this@MainActivity.saveAppRouting(routing, toastMessage)
        override fun saveExcludedRoutes(ranges: List<IpRange>) = this@MainActivity.saveExcludedRoutes(ranges)
        override fun saveTrafficFilters(filters: TrafficFilterState) = this@MainActivity.saveTrafficFilters(filters)
        override fun saveLanConfig(config: LanProxyConfig) = this@MainActivity.saveLanConfig(config)
        override fun refreshLanIp() = this@MainActivity.refreshLanIp()
        override fun saveChain(selection: ChainSelection) = this@MainActivity.saveChain(selection)
        override fun openAndroidVpnSettings() = this@MainActivity.openAndroidVpnSettings()
        override fun openNotificationSettings() = this@MainActivity.openNotificationSettings()
        override fun openBatterySettings() = this@MainActivity.openBatterySettings()
        override fun exportProfilesBackup() = this@MainActivity.exportProfilesBackup()
        override fun restoreProfilesBackup() = this@MainActivity.restoreProfilesBackup()
        override fun exportAppRoutingBackup() = this@MainActivity.exportAppRoutingBackup()
        override fun restoreAppRoutingBackup() = this@MainActivity.restoreAppRoutingBackup()
        override fun exportSettingsBackup(includeSecrets: Boolean) = this@MainActivity.exportSettingsBackup(includeSecrets)
        override fun exportSettingsToClipboard(includeSecrets: Boolean) = this@MainActivity.exportSettingsToClipboard(includeSecrets)
        override fun importSettingsBackup() = this@MainActivity.importSettingsBackup()
        override fun importSettingsFromClipboard() = this@MainActivity.importSettingsFromClipboard()
        override fun resetAllSettings() = this@MainActivity.resetAllSettings()
        override fun checkActiveInternet() = this@MainActivity.checkActiveInternet()
        override fun runFullDiagnostics() = this@MainActivity.runFullDiagnostics()
        override fun runSpeedTest() = this@MainActivity.runSpeedTest()
        override fun cancelSpeedTest() = this@MainActivity.cancelSpeedTest()
        override fun clearCheckHistory() = this@MainActivity.clearCheckHistory()
        override fun shareDiagnosticReport(customReport: String?) = this@MainActivity.shareDiagnosticReport(customReport)
        override fun toggleLogsPaused() = this@MainActivity.toggleLogsPaused()
        override fun clearLogs() = this@MainActivity.clearLogs()
        override fun shareLogs(text: String) = this@MainActivity.shareLogs(text)
        override fun exportLogs(text: String) = this@MainActivity.exportLogs(text)
        override fun checkForUpdates() = this@MainActivity.checkForUpdates()
        override fun copyAppInfo() = this@MainActivity.copyAppInfo()
        override fun openUrl(url: String) = this@MainActivity.openUrl(url)
        override fun readLicense(name: String): String? = this@MainActivity.readLicense(name)
        override fun toast(message: String) = this@MainActivity.toast(message)
    }

    // VetroffActions handlers
    private fun toggleConnection() {
        val status = TunnelClient.status
        val canStop = uiState.pendingServerSwitch == null && (status == ConnectionStatus.READY || status == ConnectionStatus.STARTING || uiState.launching)
        if (canStop) {
            requestStop()
        } else {
            val state = profiles.read()
            var target = state.selected ?: return
            if (uiState.smartSelection && state.entries.size > 1) {
                val best = fastestServer(state.entries, uiState.probeResults)
                val currentProbe = uiState.probeResults[target]
                val bestProbe = best?.let { uiState.probeResults[it] } as? ServerProbeResult.Success
                val shouldSwitch = best != null && best.id != target.id && bestProbe != null && (
                    currentProbe !is ServerProbeResult.Success || bestProbe.millis + 40 < currentProbe.millis
                )
                if (shouldSwitch && best != null) {
                    updateProfiles { it.copy(selectedId = best.id) }
                    target = best
                }
            }
            requestVpn(target.id)
        }
    }

    private fun reconnectActive() {
        val active = uiState.activeOrSelectedProfile ?: return
        if (TunnelClient.status != ConnectionStatus.READY || uiState.alwaysOn) return
        uiState = uiState.copy(pendingServerSwitch = active.id)
        if (!requestStop()) uiState = uiState.copy(pendingServerSwitch = null)
    }

    private fun selectProfile(profile: Profile) {
        val state = profiles.read()
        if (state.selectedId == profile.id || state.entries.none { it.id == profile.id && !it.removedFromSubscription }) return
        TunnelClient.refresh(this)
        if (TunnelClient.alwaysOn && TunnelClient.status.isActive) {
            toast(tr("Сначала отключите постоянный VPN в настройках Android.", "Disable Always-on VPN in Android settings first."))
            return
        }
        when (TunnelClient.status) {
            ConnectionStatus.IDLE, ConnectionStatus.FAILED -> updateProfiles { it.copy(selectedId = profile.id) }
            ConnectionStatus.READY -> uiState = uiState.copy(pendingReconnectProfile = profile)
            else -> Unit
        }
    }

    private fun confirmReconnectSwitch(profile: Profile) {
        uiState = uiState.copy(pendingReconnectProfile = null)
        if (TunnelClient.status != ConnectionStatus.READY || uiState.pendingServerSwitch != null) return
        uiState = uiState.copy(pendingServerSwitch = profile.id)
        if (!requestStop()) uiState = uiState.copy(pendingServerSwitch = null)
    }

    private fun dismissReconnectSwitch() {
        uiState = uiState.copy(pendingReconnectProfile = null)
    }

    private fun completeServerSwitch(): Boolean {
        val next = uiState.pendingServerSwitch ?: return false
        if (TunnelClient.status.isActive) return false
        uiState = uiState.copy(pendingServerSwitch = null)
        if (TunnelClient.status != ConnectionStatus.IDLE) return false
        if (profiles.read().entries.none { it.id == next && !it.removedFromSubscription }) return false
        updateProfiles { it.copy(selectedId = next) }
        requestVpn(next)
        return true
    }

    private fun requestVpn(id: String) {
        pendingProfileId = id
        val permission = VpnService.prepare(this)
        if (permission == null) startTunnel() else vpnPermissionLauncher.launch(permission)
    }

    private fun startTunnel() {
        val id = pendingProfileId ?: return
        pendingProfileId = null
        val profile = profiles.read().entries.firstOrNull { it.id == id } ?: return
        try {
            startForegroundService(TunnelClient.startIntent(this, profile))
            uiState = uiState.copy(launching = true)
        } catch (_: RuntimeException) {
            toast(tr("Android не разрешил запуск VPN.", "Android denied VPN start."))
        }
        syncState()
    }

    private fun requestStop(): Boolean {
        TunnelClient.refresh(this)
        if (TunnelClient.alwaysOn) {
            openAndroidVpnSettings()
            return false
        }
        return try {
            startService(Intent(this, TunnelService::class.java).setAction(TunnelService.STOP))
            true
        } catch (_: RuntimeException) {
            toast(tr("Не удалось остановить VPN.", "Failed to stop VPN."))
            false
        }
    }

    private fun saveManualProfile(existing: Profile?, name: String, protocol: Protocol, link: String) {
        if (!uiState.editable) return
        updateProfiles {
            if (existing == null) it.save(null, name, protocol, link)
            else it.editManualProfile(existing, name, protocol, link)
        }
    }

    private fun deleteProfile(profile: Profile) {
        if (!uiState.editable) return
        updateProfiles { it.delete(profile.id) }
    }

    private fun updateProfileMtu(profile: Profile, mtu: Int?) {
        if (!uiState.editable) return
        updateProfiles { s -> s.copy(entries = s.entries.map { if (it.id == profile.id && !it.removedFromSubscription) it.copy(mtuOverride = mtu) else it }) }
    }

    private fun updateProfileDns(profile: Profile, dns4: String?, dns6: String?) {
        if (!uiState.editable || profile.protocol == Protocol.NAIVE) return
        updateProfiles { s -> s.copy(entries = s.entries.map { if (it.id == profile.id && !it.removedFromSubscription) it.copy(dns4Override = dns4, dns6Override = dns6) else it }) }
    }

    private fun updateProfileTls(profile: Profile, sni: String?, pin: String?) {
        if (!uiState.editable || profile.protocol != Protocol.HYSTERIA) return
        updateProfiles { s -> s.copy(entries = s.entries.map { if (it.id == profile.id && !it.removedFromSubscription) it.copy(tlsSni = sni, tlsPin = pin) else it }) }
    }

    private fun updateProfileBandwidth(profile: Profile, upMbps: Int?, downMbps: Int?) {
        if (!uiState.editable || profile.protocol != Protocol.HYSTERIA) return
        updateProfiles { s -> s.copy(entries = s.entries.map { if (it.id == profile.id && !it.removedFromSubscription) it.copy(hysteriaUpMbps = upMbps, hysteriaDownMbps = downMbps) else it }) }
    }

    private fun updateProfileHysteriaOptions(
        profile: Profile,
        fastOpen: Boolean,
        lazy: Boolean,
        hopIntervalSec: Int?,
        disablePmtud: Boolean,
        congestion: String?,
        bbrProfile: String?,
        disableChromeParrot: Boolean,
        disableLossComp: Boolean,
    ) {
        if (!uiState.editable || profile.protocol != Protocol.HYSTERIA) return
        updateProfiles { s ->
            s.copy(entries = s.entries.map {
                if (it.id == profile.id && !it.removedFromSubscription) {
                    it.copy(
                        hysteriaFastOpen = fastOpen,
                        hysteriaLazy = lazy,
                        hysteriaHopIntervalSec = hopIntervalSec,
                        hysteriaDisablePmtud = disablePmtud,
                        hysteriaCongestion = congestion,
                        hysteriaBbrProfile = bbrProfile,
                        hysteriaDisableChromeParrot = disableChromeParrot,
                        hysteriaDisableLossComp = disableLossComp,
                    )
                } else it
            })
        }
    }

    private fun updateProfileNaiveOptions(
        profile: Profile,
        concurrency: Int?,
        noPostQuantum: Boolean,
        extraHeaders: String?,
        hostResolverRules: String?,
        tunnelTimeoutSec: Int?,
        idleTimeoutSec: Int?,
    ) {
        if (!uiState.editable || profile.protocol != Protocol.NAIVE) return
        val normalized = app.vetroff.client.core.ProtocolOptions.normalizeNaiveHeaders(extraHeaders)
        val cleanedRules = hostResolverRules?.trim()?.takeIf { it.isNotEmpty() }
        updateProfiles { s ->
            s.copy(entries = s.entries.map {
                if (it.id == profile.id && !it.removedFromSubscription) {
                    it.copy(
                        naiveConcurrency = concurrency,
                        naiveNoPostQuantum = noPostQuantum,
                        naiveExtraHeaders = normalized,
                        naiveHostResolverRules = cleanedRules,
                        naiveTunnelTimeoutSec = tunnelTimeoutSec,
                        naiveIdleTimeoutSec = idleTimeoutSec,
                    )
                } else it
            })
        }
    }

    private fun updateProfileMieruOptions(
        profile: Profile,
        multiplexing: String?,
        handshakeMode: String?,
        tcpFragment: Boolean?,
        tcpFragmentTarget: String?,
        lowEntropyMode: String?,
        nonceType: String?,
    ) {
        if (!uiState.editable || profile.protocol != Protocol.MIERU) return
        updateProfiles { s ->
            s.copy(entries = s.entries.map {
                if (it.id == profile.id && !it.removedFromSubscription) {
                    it.copy(
                        mieruMultiplexing = multiplexing,
                        mieruHandshakeMode = handshakeMode,
                        mieruTcpFragment = tcpFragment,
                        mieruTcpFragmentTarget = tcpFragmentTarget,
                        mieruLowEntropyMode = lowEntropyMode,
                        mieruNonceType = nonceType,
                    )
                } else it
            })
        }
    }

    private fun readClipboardText(): String? {
        val manager = getSystemService(ClipboardManager::class.java)
        val clip = manager?.primaryClip
        return if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(this)?.toString() else null
    }

    private fun importFromClipboard() {
        importRawText(readClipboardText().orEmpty())
    }

    private fun importFromFile() {
        openProfileDocLauncher.launch(arrayOf("text/*", "application/json", "image/*", "application/octet-stream"))
    }

    private fun launchQrScanner() {
        qrScannerLauncher.launch(Intent(this, QrScannerActivity::class.java))
    }

    private fun importShared(intent: Intent?) {
        if (intent == null || TunnelClient.status.isActive) return
        val content = when (intent.action) {
            Intent.ACTION_SEND -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        }
        content?.let(::importRawText)
    }

    private fun importRawText(raw: String) {
        val value = raw.trim().removePrefix("\uFEFF").trimStart()
        if (value.isBlank()) {
            toast(tr("Нет данных для импорта.", "Nothing to import."))
            return
        }
        if (value.length <= 65536 && SubscriptionImport.acceptsUrl(value)) {
            val existing = profiles.read().subscriptions.firstOrNull { it.url == value }
            if (existing != null) {
                toast(tr("Подписка уже добавлена, обновляю…", "Subscription exists, refreshing…"))
                refreshSubscription(existing)
            } else {
                addSubscription(tr("Подписка", "Subscription"), value)
            }
            return
        }
        val batch = SubscriptionImport.parseBatch(value)
        if (batch.entries.isEmpty()) {
            toast(tr("Поддерживаемые профили не найдены.", "No supported profiles found."))
            return
        }
        val additions = profiles.read().newImportEntries(batch.entries)
        val duplicates = batch.repeated + batch.entries.size - additions.size
        uiState = uiState.copy(importPreview = ImportPreviewState(additions, duplicates, batch.unrecognized, batch.limited))
    }

    private fun confirmImportPreview() {
        val preview = uiState.importPreview ?: return
        uiState = uiState.copy(importPreview = null)
        if (preview.additions.isNotEmpty()) updateProfiles { it.importEntries(preview.additions) }
    }

    private fun dismissImportPreview() {
        uiState = uiState.copy(importPreview = null)
    }

    private fun addSubscription(
        name: String,
        url: String,
        autoRefresh: Boolean = true,
        interval: SubscriptionInterval = SubscriptionInterval.SIX_HOURS,
    ) {
        if (profiles.read().subscriptions.any { it.url == url }) {
            toast(tr("Эта подписка уже добавлена.", "Subscription already exists."))
            return
        }
        refreshInternal(
            Subscription(UUID.randomUUID().toString(), name, url, autoRefresh = autoRefresh, interval = interval),
            allowNew = true,
        )
    }

    private fun refreshSubscription(subscription: Subscription) = refreshInternal(subscription, allowNew = false)

    private fun finishRefreshPhase(targetId: String, ok: Boolean) {
        handler.removeCallbacks(clearRefreshPhase)
        uiState = uiState.copy(
            loadingSubscription = false,
            refreshTargetId = targetId,
            refreshPhase = if (ok) RefreshPhase.SUCCESS else RefreshPhase.FAILURE,
        )
        handler.postDelayed(clearRefreshPhase, 1800L)
    }

    private fun refreshAllSubscriptions() {
        val subs = profiles.read().subscriptions
        if (subs.isEmpty() || uiState.loadingSubscription) return
        handler.removeCallbacks(clearRefreshPhase)
        uiState = uiState.copy(loadingSubscription = true, refreshTargetId = "__all__", refreshPhase = RefreshPhase.UPDATING)
        worker.execute {
            var count = 0
            for (sub in subs) {
                val res = runCatching { SubscriptionImport.fetch(sub.url) }.getOrNull()
                val time = System.currentTimeMillis()
                runCatching {
                    profiles.update { it.refreshSubscription(sub, res?.profiles, time, TunnelClient.activeProfileId, usage = res?.usage) }
                }
                if (res != null) count++
            }
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                finishRefreshPhase("__all__", count > 0)
                SubscriptionUpdates.reconcile(this)
                toast(tr("Обновлено подписок: $count из ${subs.size}", "Updated $count of ${subs.size} subscriptions"))
                syncState()
            }
        }
    }

    private fun refreshInternal(subscription: Subscription, allowNew: Boolean) {
        if (uiState.loadingSubscription) return
        val current = profiles.read().subscriptions.firstOrNull { it.id == subscription.id }
        if (current == null && !allowNew) return
        val requested = current ?: subscription
        handler.removeCallbacks(clearRefreshPhase)
        uiState = uiState.copy(loadingSubscription = true, refreshTargetId = requested.id, refreshPhase = RefreshPhase.UPDATING)
        worker.execute {
            val result = runCatching { SubscriptionImport.fetch(requested.url) }.getOrNull()
            val time = System.currentTimeMillis()
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                finishRefreshPhase(requested.id, result != null)
                val changed = runCatching {
                    profiles.update {
                        it.refreshSubscription(requested, result?.profiles, time, TunnelClient.activeProfileId,
                            allowNew = allowNew && current == null, usage = result?.usage)
                    }
                }.getOrDefault(false)
                SubscriptionUpdates.reconcile(this)
                toast(when {
                    result == null -> tr("Не удалось загрузить подписку.", "Failed to refresh subscription.")
                    changed -> tr("Загружено профилей: ${result.profiles.size}", "Loaded profiles: ${result.profiles.size}")
                    else -> tr("Обновлено.", "Updated.")
                })
                syncState()
            }
        }
    }

    private fun toggleSubscriptionAutoRefresh(subscription: Subscription) {
        updateProfiles { s -> s.copy(subscriptions = s.subscriptions.map { if (it.id == subscription.id) it.copy(autoRefresh = !it.autoRefresh) else it }) }
    }

    private fun setSubscriptionInterval(subscription: Subscription, interval: SubscriptionInterval) {
        updateProfiles { s -> s.copy(subscriptions = s.subscriptions.map { if (it.id == subscription.id) it.copy(interval = interval) else it }) }
    }

    private fun deleteSubscription(subscription: Subscription) {
        if (!uiState.editable) return
        updateProfiles { it.deleteSubscription(subscription.id) }
    }

    private fun openShare(target: ShareTarget) { uiState = uiState.copy(shareTarget = target) }
    private fun dismissShare() { uiState = uiState.copy(shareTarget = null) }

    private fun copySensitive(label: String, text: String) {
        runCatching {
            val clip = ClipData.newPlainText(label, text)
            clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
            getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        }.onSuccess { toast(tr("Скопировано.", "Copied.")) }
    }

    private fun shareText(title: String, text: String) {
        runCatching {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), title))
        }
    }

    private fun exportConfigurationToFile(target: ShareTarget) {
        pendingConfigTarget = target
        val ext = if (target.data.trimStart().startsWith("{")) "json" else "txt"
        val base = if (target.isSubscription) "VetrOFF-subscription" else "VetrOFF-profile"
        exportConfigLauncher.launch("$base.$ext")
    }

    private fun testServer(profile: Profile) {
        serverProbes.start(listOf(profile)) { result ->
            when (result) {
                is ServerProbeResult.Success -> recordCheck(profile.protocol, Scope.PROFILE, Outcome.SUCCESS, result.millis)
                ServerProbeResult.Failed -> recordCheck(profile.protocol, Scope.PROFILE, Outcome.FAILED)
                ServerProbeResult.Running -> Unit
            }
        }
        publishProbeState()
    }

    private fun testServers(profiles: List<Profile>) {
        serverProbes.start(profiles)
        publishProbeState()
    }

    private fun cancelProbes() {
        serverProbes.cancel()
        publishProbeState()
    }

    private fun chooseFastestServer(candidates: List<Profile>) {
        serverProbes.chooseFastest(candidates) { best ->
            publishProbeState()
            if (best == null) toast(tr("Нет серверов с успешным тестом.", "No servers passed the probe."))
            else selectProfile(best)
        }
        publishProbeState()
    }

    private fun setServerOrder(order: ServerOrder) {
        display.edit().putString("serverOrder", order.name).apply()
        syncState()
    }

    private fun setSignalStyle(enabled: Boolean) {
        display.edit().putBoolean("signalStyle", enabled).apply()
        syncState()
    }

    private fun setSmartSelection(enabled: Boolean) {
        display.edit().putBoolean("smartSelection", enabled).apply()
        syncState()
    }

    private fun configurePrivacyPreset() {
        if (!uiState.editable) {
            toast(tr("Остановите VPN перед изменением настроек защиты.", "Disconnect VPN before changing privacy settings."))
            return
        }
        val currentRouting = profiles.appRouting()
        val currentFilters = tunnelStore.trafficFilters()
        val currentTunnel = tunnelStore.read()
        if (!display.contains("privacyBackupJson")) {
            val backup = JSONObject()
                .put("routing", String(AppRoutingBackup.encode(currentRouting), Charsets.UTF_8))
                .put("blockAds", currentFilters.blockAds)
                .put("blockTelemetry", currentFilters.blockTelemetry)
                .put("blockMalware", currentFilters.blockMalware)
                .put("autoRecover", currentTunnel.autoRecover)
                .toString()
            display.edit().putString("privacyBackupJson", backup).apply()
        }
        val catalogue = RegionalCatalogueLoader.load(this)
        val installed = runCatching { packageManager.getInstalledApplications(0).mapTo(mutableSetOf()) { it.packageName } }
            .getOrDefault(emptySet())
        val detectedRu = catalogue.ruBypassPackages.filter { it in installed }
        if (detectedRu.isNotEmpty()) {
            profiles.setAppRouting(
                currentRouting.copy(
                    mode = AppRoutingMode.EXCLUDE,
                    excluded = currentRouting.excluded + detectedRu,
                ),
            )
        }
        tunnelStore.saveTrafficFilters(
            currentFilters.copy(blockAds = true, blockTelemetry = true, blockMalware = true),
        )
        tunnelStore.save(currentTunnel.copy(autoRecover = true))
        display.edit().putBoolean("privacyConfigured", true).apply()
        toast(tr("Защита настроена.", "Privacy preset applied."))
        syncState()
    }

    private fun restorePrivacyPreset() {
        if (!uiState.editable) {
            toast(tr("Остановите VPN перед восстановлением.", "Disconnect VPN before restoring."))
            return
        }
        val raw = display.getString("privacyBackupJson", null) ?: return
        runCatching {
            val backup = JSONObject(raw)
            val routing = AppRoutingBackup.decode(backup.getString("routing"))
            profiles.setAppRouting(routing)
            val filters = tunnelStore.trafficFilters()
            tunnelStore.saveTrafficFilters(
                filters.copy(
                    blockAds = backup.optBoolean("blockAds", false),
                    blockTelemetry = backup.optBoolean("blockTelemetry", false),
                    blockMalware = backup.optBoolean("blockMalware", false),
                ),
            )
            val tunnel = tunnelStore.read()
            tunnelStore.save(tunnel.copy(autoRecover = backup.optBoolean("autoRecover", false)))
        }
        display.edit().remove("privacyBackupJson").putBoolean("privacyConfigured", false).apply()
        toast(tr("Предыдущие настройки восстановлены.", "Previous settings restored."))
        syncState()
    }

    private fun setThemeMode(mode: ThemeMode) {
        display.edit().putInt("theme", mode.ordinal).apply()
        syncState()
    }

    private fun setAccent(accent: AccentChoice) {
        display.edit().putString("accent", accent.name).apply()
        syncState()
    }

    private fun setLanguage(language: AppLanguage) {
        AppLocale.save(this, language)
        syncState()
    }

    private fun setReduceMotion(enabled: Boolean) {
        display.edit().putBoolean("reduceMotion", enabled).apply()
        syncState()
    }

    private fun setHaptics(enabled: Boolean) {
        display.edit().putBoolean("haptics", enabled).apply()
        syncState()
    }

    private fun setDynamicNotification(enabled: Boolean) {
        display.edit().putBoolean("dynamicNotification", enabled).apply()
        syncState()
    }

    private fun setSubscriptionsAutoUpdate(enabled: Boolean) {
        SubscriptionUpdates.setEnabled(this, enabled)
        syncState()
    }

    private fun setReleaseChannel(channel: ReleaseChannel) {
        display.edit().putString("releaseChannel", channel.name).apply()
        uiState = uiState.copy(updateResult = null)
        syncState()
    }

    private fun saveTunnelSettings(settings: TunnelSettings) {
        tunnelStore.save(settings)
        syncState()
    }

    private fun saveAppRouting(routing: AppRouting, toastMessage: String?) {
        profiles.setAppRouting(routing)
        toastMessage?.let(::toast)
        syncState()
    }

    private fun saveExcludedRoutes(ranges: List<IpRange>) {
        tunnelStore.saveExcludedRoutes(ranges)
        syncState()
    }

    private fun saveTrafficFilters(filters: TrafficFilterState) {
        tunnelStore.saveTrafficFilters(filters)
        syncState()
    }

    private fun saveLanConfig(config: LanProxyConfig) {
        tunnelStore.saveLanProxy(config)
        syncState()
    }

    private fun refreshLanIp() {
        uiState = uiState.copy(detectedLanIp = LanNetworkInfo.detectHostIp())
    }

    private fun saveChain(selection: ChainSelection) {
        tunnelStore.saveChain(selection)
        syncState()
    }

    private fun openAndroidVpnSettings() {
        try {
            startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            toast(tr("Настройки VPN недоступны.", "VPN settings unavailable."))
        }
    }

    private fun openNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        runCatching { startActivity(intent) }.onFailure {
            runCatching {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
        }
    }

    private fun openBatterySettings() {
        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        runCatching { startActivity(intent) }.onFailure {
            runCatching {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
        }
    }

    private fun exportProfilesBackup() { exportBackupLauncher.launch("VetrOFF-profiles.json") }
    private fun restoreProfilesBackup() { restoreBackupLauncher.launch(arrayOf("*/*")) }
    private fun exportAppRoutingBackup() { exportRoutingLauncher.launch("VetrOFF-app-routing.json") }
    private fun restoreAppRoutingBackup() { restoreRoutingLauncher.launch(arrayOf("*/*")) }

    private fun exportSettingsBackup(includeSecrets: Boolean) {
        pendingSettingsSecrets = includeSecrets
        exportSettingsLauncher.launch(if (includeSecrets) "VetrOFF-settings-full.json" else "VetrOFF-settings.json")
    }

    private fun exportSettingsToClipboard(includeSecrets: Boolean) {
        val encoded = runCatching {
            String(SettingsTransfer.encode(currentSettingsSnapshot(), includeSecrets), Charsets.UTF_8)
        }.getOrNull()
        if (encoded == null) toast(tr("Не удалось экспортировать настройки.", "Failed to export settings."))
        else copySensitive("VetrOFF Settings", encoded)
    }

    private fun importSettingsBackup() { importSettingsLauncher.launch(arrayOf("*/*")) }

    private fun importSettingsFromClipboard() {
        if (!uiState.editable) {
            toast(tr("Остановите VPN перед импортом настроек.", "Disconnect VPN before importing settings."))
            return
        }
        val raw = readClipboardText().orEmpty().trim()
        if (raw.isEmpty()) {
            toast(tr("Буфер обмена пуст.", "Clipboard is empty."))
            return
        }
        val decoded = runCatching { SettingsTransfer.decode(raw) }.getOrNull()
        if (decoded == null) toast(tr("В буфере нет корректных настроек VetrOFF.", "Clipboard does not contain valid VetrOFF settings."))
        else applyImportedSettings(decoded)
    }

    private fun resetAllSettings() {
        if (!uiState.editable) return
        tunnelStore.reset()
        display.edit().clear().apply()
        toast(tr("Настройки сброшены.", "Settings reset."))
        syncState()
    }

    private fun checkActiveInternet() {
        val session = TunnelClient.readySession ?: return
        val proto = uiState.activeOrSelectedProfile?.protocol ?: return
        if (uiState.checkingInternet) return
        internetSession = session
        uiState = uiState.copy(checkingInternet = true, internetResult = ActiveInternetResult.Running)
        internetWorker.execute {
            val result = TunnelClient.checkInternet(applicationContext, session)
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                val valid = result.takeIf { TunnelClient.readySession == session }
                uiState = uiState.copy(checkingInternet = false, internetResult = valid)
                when (valid) {
                    is ActiveInternetResult.Success -> recordCheck(proto, Scope.ACTIVE, Outcome.SUCCESS, valid.millis)
                    ActiveInternetResult.Failed -> recordCheck(proto, Scope.ACTIVE, Outcome.FAILED)
                    ActiveInternetResult.Unavailable -> recordCheck(proto, Scope.ACTIVE, Outcome.UNAVAILABLE)
                    else -> Unit
                }
                syncState()
            }
        }
    }

    private fun clearCheckHistory() {
        diagnosticHistory.edit().remove("entries").apply()
        syncState()
    }

    private fun runFullDiagnostics() {
        if (uiState.diagnosticBusy) return
        diagJob?.cancel(true)
        val profile = uiState.activeOrSelectedProfile
        val status = TunnelClient.status
        val session = TunnelClient.readySession
        val applied = TunnelClient.appliedParameters
        val versionName = uiState.versionName
        val versionCode = uiState.versionCode
        uiState = uiState.copy(diagnosticBusy = true, diagnosticChecks = emptyList(), diagnosticReport = "")

        val collected = mutableListOf<DiagnosticCheckItem>()
        fun push(item: DiagnosticCheckItem) {
            collected.add(item)
            val snapshot = collected.toList()
            runOnUiThread {
                if (!isDestroyed && !isFinishing) {
                    uiState = uiState.copy(diagnosticChecks = snapshot)
                }
            }
        }

        diagJob = internetWorker.submit {
            // 1. Android Network
            val cm = getSystemService(ConnectivityManager::class.java)
            val activeCaps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
            val hasNet = activeCaps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            val netLabel = ConnectionDiagnostics.network(this)
            push(
                DiagnosticCheckItem(
                    id = "network",
                    titleRu = "Сеть Android",
                    titleEn = "Android network",
                    detailRu = netLabel,
                    detailEn = netLabel,
                    outcome = if (hasNet) DiagnosticOutcome.PASSED else DiagnosticOutcome.FAILED,
                ),
            )

            // 2. System DNS
            val dnsStart = System.nanoTime()
            val dnsRes = runCatching { InetAddress.getByName("cloudflare.com").hostAddress }
            val dnsMs = maxOf(1L, (System.nanoTime() - dnsStart) / 1_000_000L)
            push(
                DiagnosticCheckItem(
                    id = "dns",
                    titleRu = "Системный DNS",
                    titleEn = "System DNS lookup",
                    detailRu = dnsRes.getOrNull()?.let { "$it · $dnsMs мс" } ?: "Не удалось разрешить домен",
                    detailEn = dnsRes.getOrNull()?.let { "$it · $dnsMs ms" } ?: "DNS resolution failed",
                    outcome = if (dnsRes.isSuccess) DiagnosticOutcome.PASSED else DiagnosticOutcome.FAILED,
                ),
            )

            // 3. Active Profile Config
            val profileOk = profile != null && profile.protocol.accepts(profile.link) && (
                profile.protocol != Protocol.VETROFF || runCatching { Androidsdk.validateLink(profile.link) }.isSuccess
            )
            push(
                DiagnosticCheckItem(
                    id = "profile",
                    titleRu = "Конфигурация профиля",
                    titleEn = "Profile configuration",
                    detailRu = when {
                        profile == null -> "Профиль не выбран"
                        profileOk -> "${profile.name} · ${profile.protocol.label}"
                        else -> "${profile.name}: ошибка формата ${profile.protocol.label}"
                    },
                    detailEn = when {
                        profile == null -> "No profile selected"
                        profileOk -> "${profile.name} · ${profile.protocol.label}"
                        else -> "${profile.name}: invalid ${profile.protocol.label} config"
                    },
                    outcome = when {
                        profile == null -> DiagnosticOutcome.SKIPPED
                        profileOk -> DiagnosticOutcome.PASSED
                        else -> DiagnosticOutcome.FAILED
                    },
                ),
            )

            // 4. Selected Server Latency Probe
            if (profile != null && profileOk) {
                val probeMs: Long? = runCatching<Long> {
                    if (profile.protocol == Protocol.VETROFF) {
                        Androidsdk.probeLatency(profile.link).takeIf { it in 1..9000 } ?: error("invalid")
                    } else {
                        SocksProcess.start(applicationContext, profile) { Thread.currentThread().isInterrupted }.use {
                            ServerLatency.measure(it.port, ProxyConfig.USER, it.password)
                        }
                    }
                }.getOrNull()
                if (probeMs != null) {
                    recordCheck(profile.protocol, Scope.PROFILE, Outcome.SUCCESS, probeMs)
                } else {
                    recordCheck(profile.protocol, Scope.PROFILE, Outcome.FAILED)
                }
                push(
                    DiagnosticCheckItem(
                        id = "server",
                        titleRu = "Доступность сервера",
                        titleEn = "Server reachability",
                        detailRu = if (probeMs != null) "HTTPS 204 через ${profile.protocol.label}: $probeMs мс" else "Сервер не ответил",
                        detailEn = if (probeMs != null) "HTTPS 204 via ${profile.protocol.label}: $probeMs ms" else "Server did not respond",
                        outcome = if (probeMs != null) DiagnosticOutcome.PASSED else DiagnosticOutcome.FAILED,
                    ),
                )
            } else {
                push(
                    DiagnosticCheckItem(
                        id = "server",
                        titleRu = "Доступность сервера",
                        titleEn = "Server reachability",
                        detailRu = "Пропущено (нет корректного профиля)",
                        detailEn = "Skipped (no valid profile)",
                        outcome = DiagnosticOutcome.SKIPPED,
                    ),
                )
            }

            // 5. VPN Tunnel & Core
            push(
                DiagnosticCheckItem(
                    id = "vpn",
                    titleRu = "Туннель VPN и ядро",
                    titleEn = "VPN tunnel & core",
                    detailRu = when (status) {
                        ConnectionStatus.READY -> applied?.lines()?.firstOrNull() ?: "Локальный TUN активен"
                        ConnectionStatus.FAILED -> "Туннель остановлен с ошибкой"
                        else -> "VPN отключён"
                    },
                    detailEn = when (status) {
                        ConnectionStatus.READY -> applied?.lines()?.firstOrNull() ?: "Local TUN active"
                        ConnectionStatus.FAILED -> "Tunnel stopped with error"
                        else -> "VPN disconnected"
                    },
                    outcome = when (status) {
                        ConnectionStatus.READY -> DiagnosticOutcome.PASSED
                        ConnectionStatus.FAILED -> DiagnosticOutcome.FAILED
                        else -> DiagnosticOutcome.SKIPPED
                    },
                ),
            )

            // 6. Active Tunnel Internet (HTTPS 204)
            if (session != null && profile != null) {
                val activeRes = TunnelClient.checkInternet(applicationContext, session)
                when (activeRes) {
                    is ActiveInternetResult.Success -> recordCheck(profile.protocol, Scope.ACTIVE, Outcome.SUCCESS, activeRes.millis)
                    ActiveInternetResult.Failed -> recordCheck(profile.protocol, Scope.ACTIVE, Outcome.FAILED)
                    ActiveInternetResult.Unavailable -> recordCheck(profile.protocol, Scope.ACTIVE, Outcome.UNAVAILABLE)
                    else -> Unit
                }
                push(
                    DiagnosticCheckItem(
                        id = "tunnel_net",
                        titleRu = "Интернет через туннель",
                        titleEn = "Internet via tunnel",
                        detailRu = when (activeRes) {
                            is ActiveInternetResult.Success -> "HTTPS 204 · ${activeRes.millis} мс"
                            ActiveInternetResult.Unavailable -> "Прямой TUN AAR (используйте тест сервера)"
                            else -> "Нет ответа через активный туннель"
                        },
                        detailEn = when (activeRes) {
                            is ActiveInternetResult.Success -> "HTTPS 204 · ${activeRes.millis} ms"
                            ActiveInternetResult.Unavailable -> "Direct TUN AAR (use server probe)"
                            else -> "No response via active tunnel"
                        },
                        outcome = when (activeRes) {
                            is ActiveInternetResult.Success -> DiagnosticOutcome.PASSED
                            ActiveInternetResult.Unavailable -> DiagnosticOutcome.SKIPPED
                            else -> DiagnosticOutcome.FAILED
                        },
                    ),
                )
            } else {
                push(
                    DiagnosticCheckItem(
                        id = "tunnel_net",
                        titleRu = "Интернет через туннель",
                        titleEn = "Internet via tunnel",
                        detailRu = "Подключите VPN для сквозной проверки",
                        detailEn = "Connect VPN for end-to-end check",
                        outcome = DiagnosticOutcome.SKIPPED,
                    ),
                )
            }

            val recentLogs = TunnelClient.logs(applicationContext).takeLast(12).joinToString("\n") { it.text() }
            val report = buildString {
                appendLine("VetrOFF Client $versionName ($versionCode)")
                appendLine("Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) · ${Build.SUPPORTED_ABIS.firstOrNull().orEmpty()}")
                appendLine("VPN: ${status.name} · Protocol: ${profile?.protocol?.label ?: "—"}")
                appendLine("Network: $netLabel")
                if (!applied.isNullOrBlank()) appendLine("TUN: ${applied.replace('\n', ' ')}")
                appendLine()
                appendLine("--- Checks ---")
                for (c in collected) {
                    appendLine("[${c.outcome.name}] ${c.titleEn}: ${c.detailEn}")
                }
                if (recentLogs.isNotBlank()) {
                    appendLine()
                    appendLine("--- Recent Logs ---")
                    appendLine(recentLogs)
                }
            }.trim()

            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                uiState = uiState.copy(diagnosticBusy = false, diagnosticReport = report)
                syncState()
            }
        }
    }

    private fun runSpeedTest() {
        val session = TunnelClient.readySession
        if (session == null) {
            toast(tr("Подключите VPN для теста скорости.", "Connect VPN to run speed test."))
            return
        }
        if (uiState.speedTestBusy) return
        speedJob?.cancel(true)
        uiState = uiState.copy(speedTestBusy = true, speedTestMbps = null, speedTestFailed = false)
        speedJob = speedWorker.submit {
            val result = TunnelClient.measureDownloadSpeed(applicationContext, session)
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                when (result) {
                    is TunnelClient.SpeedTestResult.Success -> {
                        uiState = uiState.copy(
                            speedTestBusy = false,
                            speedTestMbps = String.format(Locale.US, "%.1f", result.mbps),
                            speedTestFailed = false,
                        )
                    }
                    TunnelClient.SpeedTestResult.Unavailable -> {
                        uiState = uiState.copy(speedTestBusy = false, speedTestMbps = null, speedTestFailed = false)
                        toast(tr("Тест скорости через SOCKS недоступен для VetroffProxy (прямой TUN AAR).", "In-app SOCKS speed test is unavailable for VetroffProxy (direct TUN AAR)."))
                    }
                    TunnelClient.SpeedTestResult.Failed -> {
                        uiState = uiState.copy(speedTestBusy = false, speedTestMbps = null, speedTestFailed = true)
                    }
                }
            }
        }
    }

    private fun cancelSpeedTest() {
        speedJob?.cancel(true)
        speedJob = null
        uiState = uiState.copy(speedTestBusy = false)
    }

    private fun shareDiagnosticReport(customReport: String? = null) {
        val report = customReport?.takeIf { it.isNotBlank() } ?: uiState.diagnosticReport.takeIf { it.isNotBlank() } ?: run {
            val profile = uiState.activeOrSelectedProfile
            listOf(
                "VetrOFF Client ${uiState.versionName} (${uiState.versionCode}) · Android ${Build.VERSION.RELEASE}",
                "VPN · ${uiState.status.name}",
                "Network · ${uiState.networkStatusText}",
                "Protocol · ${profile?.protocol?.label ?: "—"}",
                "TUN · ${uiState.appliedParameters ?: "—"}",
            ).joinToString("\n")
        }
        shareText("VetrOFF Diagnostics", report)
    }

    private fun copyAppInfo() {
        val cores = uiState.bundledCores.joinToString(", ") { "${it.first} ${it.second}" }
        val info = buildString {
            appendLine("VetrOFF Client ${uiState.versionName} (${uiState.versionCode})")
            appendLine("Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("ABI: ${Build.SUPPORTED_ABIS.joinToString()}")
            if (cores.isNotBlank()) append("Cores: $cores")
        }.trim()
        copySensitive("VetrOFF App Info", info)
    }

    private fun toggleLogsPaused() {
        frozenLog = if (frozenLog == null) TunnelClient.logs(this) else null
        syncState()
    }

    private fun clearLogs() {
        TunnelClient.clearLogs(this)
        if (frozenLog != null) frozenLog = emptyList()
        syncState()
    }

    private fun shareLogs(text: String) = shareText("VetrOFF Logs", text)

    private fun exportLogs(text: String) {
        val stamp = DateFormat.format("yyyyMMdd-HHmmss", System.currentTimeMillis())
        pendingLogExport = "VetrOFF Client ${uiState.versionName} (${uiState.versionCode})\nAndroid ${Build.VERSION.RELEASE}\n---\n$text\n"
        exportLogLauncher.launch("VetrOFF-log-$stamp.txt")
    }

    private fun checkForUpdates() {
        if (uiState.checkingUpdate) return
        val installed = uiState.versionName
        val channel = uiState.releaseChannel
        uiState = uiState.copy(checkingUpdate = true, updateResult = null)
        internetWorker.execute {
            val result = AppUpdates.check(installed, channel)
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                uiState = uiState.copy(checkingUpdate = false, updateResult = result)
            }
        }
    }

    private fun openUrl(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    private fun readLicense(name: String): String? = AppUpdates.license(this, name)

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun updateProfiles(change: (Profiles) -> Profiles) {
        try {
            profiles.update(change)
            SubscriptionUpdates.reconcile(this)
            syncState()
        } catch (_: JSONException) {
            toast(tr("Не удалось сохранить профили.", "Failed to save profiles."))
        }
    }

    private fun recordCheck(protocol: Protocol, scope: Scope, outcome: Outcome, millis: Long? = null) {
        val current = ConnectionCheckHistory.decode(diagnosticHistory.getString("entries", "[]").orEmpty())
        val entry = ConnectionCheckHistory.Entry(System.currentTimeMillis(), protocol, scope, outcome, millis)
        diagnosticHistory.edit().putString("entries", ConnectionCheckHistory.encode(listOf(entry) + current)).apply()
    }

    private fun currentSettingsSnapshot(): AppSettingsSnapshot {
        val t = tunnelStore.read()
        val f = tunnelStore.trafficFilters()
        val l = tunnelStore.lanProxy()
        return AppSettingsSnapshot(
            theme = uiState.themeMode.ordinal,
            accent = uiState.accent.name,
            language = uiState.language.name,
            reduceMotion = uiState.reduceMotion,
            haptics = uiState.haptics,
            dynamicNotification = uiState.dynamicNotification,
            releaseChannel = uiState.releaseChannel,
            mtu = t.mtu,
            dns4 = t.dns4,
            dns6 = t.dns6,
            ipv6 = t.ipv6,
            autoRecover = t.autoRecover,
            vetroffTcpOnly = t.vetroffTcpOnly,
            excludedRoutes = tunnelStore.excludedRoutes().map { it.toString() },
            blockAds = f.blockAds,
            blockTelemetry = f.blockTelemetry,
            blockMalware = f.blockMalware,
            dnsCustomRules = f.customRules,
            lanEnabled = l.enabled,
            lanPort = l.port,
            lanUser = l.username,
            lanPassword = l.password,
        )
    }

    private fun applyImportedSettings(decoded: AppSettingsSnapshot) {
        tunnelStore.save(TunnelSettings(decoded.mtu, decoded.dns4, decoded.dns6, decoded.autoRecover, decoded.ipv6, decoded.vetroffTcpOnly))
        tunnelStore.saveExcludedRoutes(RouteExclusions.parse(decoded.excludedRoutes.joinToString("\n")))
        tunnelStore.saveTrafficFilters(TrafficFilterState(decoded.blockAds, decoded.blockTelemetry, decoded.blockMalware, decoded.dnsCustomRules))
        tunnelStore.saveLanProxy(LanProxyConfig(decoded.lanEnabled, decoded.lanPort, decoded.lanUser, decoded.lanPassword))
        display.edit()
            .putInt("theme", decoded.theme)
            .putString("accent", decoded.accent)
            .putString("language", decoded.language)
            .putBoolean("reduceMotion", decoded.reduceMotion)
            .putBoolean("haptics", decoded.haptics)
            .putBoolean("dynamicNotification", decoded.dynamicNotification)
            .putString("releaseChannel", decoded.releaseChannel.name)
            .apply()
        toast(tr("Настройки импортированы.", "Settings imported."))
        syncState()
    }

    private fun <T> runDoc(op: () -> T, done: (Result<T>) -> Unit) {
        if (uiState.readingDocument) return
        uiState = uiState.copy(readingDocument = true)
        worker.execute {
            val result = runCatching(op)
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                uiState = uiState.copy(readingDocument = false)
                done(result)
            }
        }
    }

    private fun tr(ru: String, en: String): String = AppLocale.tr(this, ru, en)
}
