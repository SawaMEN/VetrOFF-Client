package app.vetroff.client

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import android.text.format.DateFormat
import app.vetroff.client.core.AppSettingsSnapshot
import app.vetroff.client.core.ChainConfig
import app.vetroff.client.core.ConnectionCheckHistory
import app.vetroff.client.core.ConnectionCheckHistory.Outcome
import app.vetroff.client.core.ConnectionCheckHistory.Scope
import app.vetroff.client.core.ConnectionStatus
import app.vetroff.client.core.LanProxyConfig
import app.vetroff.client.core.Profile
import app.vetroff.client.core.ProfileBackup
import app.vetroff.client.core.ProfileForm
import app.vetroff.client.core.ProfileTransfer
import app.vetroff.client.core.Profiles
import app.vetroff.client.core.Protocol
import app.vetroff.client.core.ReleaseChannel
import app.vetroff.client.core.ServerOrder
import app.vetroff.client.core.ServerProbeResult
import app.vetroff.client.core.ServerRegionDetector
import app.vetroff.client.core.SettingsTransfer
import app.vetroff.client.core.Subscription
import app.vetroff.client.core.SubscriptionImport
import app.vetroff.client.core.SubscriptionInterval
import org.json.JSONException
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private enum class Page(val titleRu: String, val titleEn: String, val icon: Int) {
        HOME("Главная", "Home", R.drawable.native_power),
        PRIVACY("Приватность", "Privacy", R.drawable.native_shield),
        SETTINGS("Настройки", "Settings", R.drawable.native_settings),
        PROFILES("Профили", "Profiles", R.drawable.settings_view_list),
        PROFILE_DETAILS("Сведения о профиле", "Profile Details", R.drawable.native_info),
        SERVERS("Серверы", "Servers", R.drawable.native_flash),
        APPS("Приложения", "Apps", R.drawable.settings_layers),
        REGIONAL_APPS("Региональные приложения", "Regional Apps", R.drawable.privacy_apps),
        TRAFFIC_FILTERS("Фильтры трафика и DNS", "Traffic & DNS Filters", R.drawable.privacy_shield_filled),
        INBOUND("Входящие и раздача Wi-Fi", "Inbound & Wi-Fi Sharing", R.drawable.settings_input),
        WIFI_GUIDE("Подключение к Wi-Fi", "Wi-Fi Sharing Guide", R.drawable.native_wifi_signal),
        CHAIN("Цепочка прокси", "Proxy Chain", R.drawable.settings_webhook),
        LOGS("Журнал подключения", "Logs", R.drawable.settings_description),
        ABOUT("О приложении", "About", R.drawable.settings_info),
        DIAGNOSTICS("Диагностика", "Diagnostics", R.drawable.home_health),
        GENERAL("Общие настройки", "General Settings", R.drawable.native_settings),
        TUNNEL("Туннель", "Tunnel", R.drawable.settings_layers),
        DNS("DNS", "DNS", R.drawable.settings_dns);

        fun label(context: Context): String = AppLocale.tr(context, titleRu, titleEn)
    }

    private lateinit var profiles: ProfileStore
    private lateinit var root: LinearLayout
    private lateinit var palette: Palette
    private var startupSplash: StartupSplash? = null
    private var trafficPanel: TrafficPanel? = null
    private var serversContent: ServersContent? = null
    private var routingDraft: AppRouting? = null
    private var appSearch = ""
    private var hideSystemApps = false
    private var logSearch = ""
    private var logLevel: TunnelLog.Level? = null
    private var logSource: TunnelLog.Source? = null
    private var logParent = Page.HOME
    private var diagnosticsParent = Page.HOME
    private var profilesParent = Page.HOME
    private var profileSearch = ""
    private var quickSettingsDestination: Page? = null
    private var detailsProfileId: String? = null
    private var detailsParent = Page.PROFILES
    private var wifiGuidePlatform = 0
    private var detectedLanIp: String? = null
    private var pendingSettingsExportSecrets = false
    private var refreshProfileDetails: (() -> Unit)? = null
    private var refreshDiagnostics: (() -> Unit)? = null
    private val internetWorker = Executors.newSingleThreadExecutor()
    private var internetSession: TunnelClient.Session? = null
    private var internetResult: ActiveInternetResult? = null
    private var checkingInternet = false
    private var frozenLog: List<TunnelLog.Entry>? = null
    private var logRows: LinearLayout? = null
    private var renderedLog: List<TunnelLog.Entry>? = null
    private var serverSearch = ""
    private var updateResult: AppUpdates.Result? = null
    private var checkingUpdate = false
    private var pendingLogExport: String? = null
    private var pendingServerSwitch: String? = null
    private val probeDelegate = lazy {
        ServerProbeController(this) {
            serversContent?.refresh()
            refreshDiagnostics?.invoke()
            refreshProfileDetails?.invoke()
            if (page == Page.HOME) render()
        }
    }
    private val serverProbes by probeDelegate
    private val displayUpdates = Handler(Looper.getMainLooper())
    private var screenStarted = false
    private val scheduleSubscriptions = Runnable { SubscriptionUpdates.reconcile(this) }
    private val updateTraffic = object : Runnable {
        override fun run() {
            if (!screenStarted) return
            if (launching || TunnelClient.status.isActive || pendingServerSwitch != null) syncTunnel()
            val ready = TunnelClient.status == ConnectionStatus.READY
            trafficPanel?.bind(
                TunnelClient.traffic.takeIf { ready },
                if (ready) TunnelClient.connectedSinceElapsed else 0L,
                if (ready) TunnelClient.chainSummary ?: profiles.read().entries.firstOrNull { it.id == TunnelClient.activeProfileId }?.protocol?.label else null,
            )
            if (frozenLog == null) refreshLog()
            refreshDiagnostics?.invoke()
            scheduleDisplayUpdate()
        }
    }

    private fun scheduleDisplayUpdate() {
        displayUpdates.removeCallbacks(updateTraffic)
        if (!screenStarted) return
        val interval = when {
            launching || TunnelClient.status.isBusy || pendingServerSwitch != null -> 1000L
            trafficPanel != null && TunnelClient.status == ConnectionStatus.READY -> 1000L
            logRows != null && frozenLog == null -> 1500L
            refreshDiagnostics != null -> 2500L
            TunnelClient.status.isActive -> 5000L
            else -> return
        }
        displayUpdates.postDelayed(updateTraffic, interval)
    }
    private var page = Page.HOME
    private var pendingProfile: String? = null
    private var pendingConfigExport: String? = null
    private var exportingSubscription = false
    private var launching = false
    private var renderedVpnStatus = ConnectionStatus.IDLE
    private var loadingSubscription = false
    private var readingDocument = false
    private val worker = Executors.newSingleThreadExecutor()

    private val display by lazy { getSharedPreferences("display", MODE_PRIVATE) }
    private val diagnosticHistory by lazy { getSharedPreferences("diagnostic-history", MODE_PRIVATE) }
    private val events = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == SubscriptionUpdates.PROFILES_CHANGED) {
                val latest = profiles.read()
                if (probeDelegate.isInitialized()) serverProbes.retainProfiles(latest.entries)
                serversContent?.replaceProfiles(latest) ?: render()
                return
            }
            syncTunnel()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val theme = selectedTheme()
        val dark = when (theme) {
            1 -> false
            2, 3 -> true
            else -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        }
        setTheme(when {
            theme == 3 -> R.style.BlackAppTheme
            dark -> R.style.AppTheme
            else -> R.style.LightAppTheme
        })
        super.onCreate(savedInstanceState)
        palette = Palette.resolve(theme, dark, selectedAccent())
        if (!dark && Build.VERSION.SDK_INT < 35) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        window.statusBarColor = palette.background
        window.navigationBarColor = palette.background
        profiles = ProfileStore(this)
        page = Page.entries.firstOrNull { it.name == savedInstanceState?.getString("page") } ?: Page.HOME
        pendingProfile = savedInstanceState?.getString("pendingProfile")
        pendingConfigExport = savedInstanceState?.getString("pendingConfigExport")
        pendingLogExport = savedInstanceState?.getString("pendingLogExport")
        exportingSubscription = savedInstanceState?.getBoolean("exportingSubscription") ?: false
        pendingServerSwitch = savedInstanceState?.getString("pendingServerSwitch")
        serverSearch = savedInstanceState?.getString("serverSearch").orEmpty()
        profileSearch = savedInstanceState?.getString("profileSearch").orEmpty()
        quickSettingsDestination = Page.entries.firstOrNull { it.name == savedInstanceState?.getString("quickSettingsDestination") }
        appSearch = savedInstanceState?.getString("appSearch").orEmpty()
        hideSystemApps = savedInstanceState?.getBoolean("hideSystemApps") ?: false
        logParent = when (savedInstanceState?.getString("logParent")) {
            Page.DIAGNOSTICS.name -> Page.DIAGNOSTICS
            Page.SETTINGS.name -> Page.SETTINGS
            else -> Page.HOME
        }
        diagnosticsParent = if (savedInstanceState?.getString("diagnosticsParent") == Page.SETTINGS.name)
            Page.SETTINGS else Page.HOME
        profilesParent = if (savedInstanceState?.getString("profilesParent") == Page.SETTINGS.name)
            Page.SETTINGS else Page.HOME
        detailsProfileId = savedInstanceState?.getString("detailsProfileId")
        detailsParent = if (savedInstanceState?.getString("detailsParent") == Page.SERVERS.name)
            Page.SERVERS else Page.PROFILES
        savedInstanceState?.getString("routingMode")?.let { mode ->
            routingDraft = AppRouting(AppRoutingMode.valueOf(mode),
                savedInstanceState.getStringArrayList("routingInclude").orEmpty().toSet(),
                savedInstanceState.getStringArrayList("routingExclude").orEmpty().toSet())
        }
        root = column().apply {
            if (theme == 3) setBackgroundColor(palette.background)
            else background = BrandBackground(palette.background, palette.accent, palette.tertiary)
            setOnApplyWindowInsetsListener { view, insets ->
                if (Build.VERSION.SDK_INT >= 35) {
                    val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                }
                insets
            }
        }
        val frame = FrameLayout(this).apply { addView(root, FrameLayout.LayoutParams(-1, -1)) }
        setContentView(frame)
        if (Build.VERSION.SDK_INT >= 30) {
            val flags = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (dark) 0 else flags, flags)
        }
        if (savedInstanceState == null && intent.action == Intent.ACTION_MAIN) {
            startupSplash = StartupSplash(this, frame, display.getBoolean("reduceMotion", false)).also { it.show() }
        }
        if (savedInstanceState == null) {
            if (!openLauncherShortcut(intent)) importShared(intent)
        }
    }

    override fun onStart() {
        super.onStart()
        screenStarted = true
        launching = false
        val filter = IntentFilter(TunnelService.STATE_CHANGED).apply { addAction(SubscriptionUpdates.PROFILES_CHANGED) }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(events, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(events, filter)
        TunnelClient.refresh(this)
        if (!TunnelClient.status.isActive) runCatching { profiles.update { it.pruneRemovedProfiles() } }
        if (!completeServerSwitch()) render()
        displayUpdates.post(scheduleSubscriptions)
        scheduleDisplayUpdate()
    }

    private fun syncTunnel() {
        val changed = TunnelClient.refresh(this)
        if (!changed && renderedVpnStatus == TunnelClient.status) return
        launching = false
        if (!TunnelClient.status.isActive) runCatching { profiles.update { it.pruneRemovedProfiles() } }
        if (!completeServerSwitch()) render()
    }

    override fun onStop() {
        screenStarted = false
        displayUpdates.removeCallbacks(scheduleSubscriptions)
        displayUpdates.removeCallbacks(updateTraffic)
        unregisterReceiver(events)
        super.onStop()
    }

    override fun onDestroy() {
        startupSplash?.remove()
        if (probeDelegate.isInitialized()) serverProbes.close()
        internetWorker.shutdownNow()
        worker.shutdownNow()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!openLauncherShortcut(intent)) importShared(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pendingProfile", pendingProfile)
        outState.putString("pendingConfigExport", pendingConfigExport)
        outState.putString("pendingLogExport", pendingLogExport)
        outState.putBoolean("exportingSubscription", exportingSubscription)
        outState.putString("pendingServerSwitch", pendingServerSwitch)
        outState.putString("serverSearch", serverSearch)
        outState.putString("profileSearch", profileSearch)
        outState.putString("quickSettingsDestination", quickSettingsDestination?.name)
        outState.putString("appSearch", appSearch)
        outState.putBoolean("hideSystemApps", hideSystemApps)
        outState.putString("logParent", logParent.name)
        outState.putString("diagnosticsParent", diagnosticsParent.name)
        outState.putString("profilesParent", profilesParent.name)
        outState.putString("detailsProfileId", detailsProfileId)
        outState.putString("detailsParent", detailsParent.name)
        routingDraft?.let {
            outState.putString("routingMode", it.mode.name)
            outState.putStringArrayList("routingInclude", ArrayList(it.included))
            outState.putStringArrayList("routingExclude", ArrayList(it.excluded))
        }
        outState.putString("page", page.name)
        super.onSaveInstanceState(outState)
    }

    override fun onBackPressed() {
        if (page == quickSettingsDestination) {
            open(Page.HOME)
            return
        }
        when (page) {
            Page.HOME -> super.onBackPressed()
            Page.APPS, Page.REGIONAL_APPS, Page.TRAFFIC_FILTERS -> open(Page.PRIVACY)
            Page.WIFI_GUIDE -> open(Page.INBOUND)
            Page.LOGS -> open(logParent)
            Page.ABOUT, Page.GENERAL, Page.TUNNEL, Page.DNS, Page.INBOUND, Page.CHAIN -> open(Page.SETTINGS)
            Page.PROFILES -> open(profilesParent)
            Page.PROFILE_DETAILS -> open(detailsParent)
            Page.DIAGNOSTICS -> open(diagnosticsParent)
            else -> open(Page.HOME)
        }
    }

    private fun open(destination: Page) {
        if (destination != quickSettingsDestination) quickSettingsDestination = null
        if (page == Page.APPS && destination != Page.APPS) routingDraft = null
        if (destination == Page.PROFILES && page != Page.PROFILES && page != Page.PROFILE_DETAILS) profilesParent = page
        if (destination != Page.PROFILE_DETAILS) detailsProfileId = null
        page = destination
        render()
    }

    private fun render() {
        trafficPanel = null
        serversContent = null
        logRows = null
        renderedLog = null
        refreshDiagnostics = null
        refreshProfileDetails = null
        root.removeAllViews()
        val state = profiles.read()
        if (probeDelegate.isInitialized()) serverProbes.retainProfiles(state.entries)
        val status = TunnelClient.status
        renderedVpnStatus = status
        val busy = launching || status.isBusy || pendingServerSwitch != null
        val editable = !busy && !status.isActive && !loadingSubscription && !readingDocument
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(12), 0)
        }
        if (page != Page.HOME && page != Page.PRIVACY && page != Page.SETTINGS) {
            header.addView(iconAction(R.drawable.native_back_arrow, "Назад", ::onBackPressed), fixed(48, 48))
        }
        if (page == Page.HOME) {
            header.addView(ImageView(this).apply { setImageResource(R.drawable.vetroff_app_logo) },
                fixed(28, 28).apply { marginEnd = dp(8) })
        }
        val heading = if (page == Page.HOME) "VetrOFF Client" else page.label(this)
        header.addView(label(heading, 20, palette.text, true).apply { gravity = Gravity.CENTER_VERTICAL },
            LinearLayout.LayoutParams(0, dp(54), 1f))
        if (page == Page.HOME) {
            header.addView(iconAction(R.drawable.home_health, tr("Диагностика", "Diagnostics"), ::openDiagnostics), fixed(48, 48))
        }
        if (page == Page.SERVERS) {
            header.addView(iconAction(R.drawable.native_outbound_sort, tr("Сортировка", "Sort"), ::serverSortDialog), fixed(48, 48))
        }
        if (page == Page.HOME || page == Page.PROFILES) {
            header.addView(iconAction(R.drawable.home_add, tr("Добавить профиль", "Add profile"), ::addMenu, tonal = true).apply { isEnabled = editable }, fixed(48, 48))
        }
        if (page == Page.SETTINGS) {
            header.addView(iconAction(R.drawable.settings_more, tr("Меню настроек", "Settings menu"), { settingsOverflowMenu(editable) }), fixed(48, 48))
        }
        if (page == Page.LOGS) logActions(header)
        root.addView(header)

        if (page == Page.APPS) {
            showAppRouting(editable)
            scheduleDisplayUpdate()
            return
        }
        if (page == Page.LOGS) {
            showLogContent()
            scheduleDisplayUpdate()
            return
        }

        if (page == Page.SERVERS) {
            val list = ServersContent(this, state, serverSearch, serverOrder(),
                !busy && !loadingSubscription && !readingDocument, palette, serverProbes,
                { serverSearch = it }, ::selectServer, ::openProfileDetails, ::chooseFastestServer)
            serversContent = list
            list.setPadding(dp(20), dp(12), dp(20), dp(12))
            root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
            scheduleDisplayUpdate()
            return
        }

        val content = column().apply { setPadding(dp(20), dp(12), dp(20), dp(20)) }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        when (page) {
            Page.HOME -> home(content, state.selected, status, busy, editable)
            Page.PROFILES -> showProfiles(content, state, editable)
            Page.PROFILE_DETAILS -> showProfileDetails(content, state, status, busy, editable)
            Page.SERVERS, Page.APPS, Page.LOGS -> Unit
            Page.ABOUT -> showAbout(content)
            Page.DIAGNOSTICS -> showDiagnostics(content, state.entries.firstOrNull { it.id == TunnelClient.activeProfileId }
                ?: state.selected, status, busy)
            Page.TUNNEL, Page.DNS -> showTunnelSettings(content, editable)
            Page.GENERAL -> showGeneralSettings(content)
            Page.REGIONAL_APPS -> RegionalAppsContent.render(
                this, content, palette, profiles.appRouting(), editable,
                onApplyRouting = { updated, msg ->
                    profiles.setAppRouting(updated)
                    routingDraft = null
                    toast(msg)
                    render()
                },
                onOpenAppList = { open(Page.APPS) },
            )
            Page.TRAFFIC_FILTERS -> {
                val store = TunnelSettingsStore(this)
                TrafficFiltersContent.render(
                    this, content, palette, store.trafficFilters(), editable,
                    onSave = { next ->
                        store.saveTrafficFilters(next)
                        render()
                    },
                    onEditCustom = ::dnsFilterDialog,
                )
            }
            Page.INBOUND -> showInbound(content, state.selected, editable)
            Page.WIFI_GUIDE -> {
                val lan = TunnelSettingsStore(this).lanProxy()
                if (detectedLanIp == null) detectedLanIp = LanNetworkInfo.detectHostIp()
                WifiGuideContent.render(
                    this, content, palette, wifiGuidePlatform, lan, detectedLanIp,
                    onSelectPlatform = { wifiGuidePlatform = it; render() },
                    onRefreshIp = { detectedLanIp = LanNetworkInfo.detectHostIp(); render() },
                    onOpenUrl = ::openProjectLink,
                )
            }
            Page.CHAIN -> showChain(content, state, editable)
            Page.PRIVACY -> showPrivacy(content, editable)
            Page.SETTINGS -> showSettingsOverview(content, state, editable)
        }
        if (page in listOf(Page.HOME, Page.PRIVACY, Page.SETTINGS)) root.addView(navigation())
        scheduleDisplayUpdate()
    }

    private fun showPrivacy(content: LinearLayout, editable: Boolean) {
        section(content, tr("Защита соединения", "Connection protection"))
        val protection = when {
            TunnelClient.lockdown -> tr("Блокировка без VPN включена", "Block connections without VPN enabled")
            TunnelClient.alwaysOn -> tr("Постоянный VPN · без блокировки", "Always-on VPN · without lockdown")
            else -> tr("Проверить и настроить в Android", "Configure in Android VPN settings")
        }
        content.addView(settingRow(R.drawable.privacy_shield_filled, tr("Блокировка трафика без VPN", "Block traffic without VPN"), protection, true, ::vpnSystemSettings))
        gap(content, 8)
        content.addView(label(tr("Android управляет блокировкой. Без неё трафик может идти напрямую при разрыве туннеля.",
            "Android enforces lockdown. Without it, traffic may bypass VPN during drops."), 13, palette.muted))
        gap(content, 16)
        section(content, tr("Маршрутизация и фильтрация", "Routing & Filtering"))
        val routing = profiles.appRouting()
        content.addView(settingRow(R.drawable.settings_layers, tr("Приложения", "Per-app routing"),
            if (routing.mode == AppRoutingMode.ALL) routing.mode.title else "${routing.mode.title} · ${routing.selection.size}",
            true) { open(Page.APPS) })
        gap(content, 8)
        content.addView(settingRow(R.drawable.privacy_apps, tr("Региональные приложения", "Regional app presets"),
            tr("Быстрый обход банков/локальных сервисов · все 5 ядер", "One-tap bypass & service presets · all 5 cores"),
            true) { open(Page.REGIONAL_APPS) })
        gap(content, 8)
        val routeCount = TunnelSettingsStore(this).excludedRoutes().size
        content.addView(settingRow(R.drawable.privacy_route, tr("IP-исключения", "IP route exclusions"),
            if (Build.VERSION.SDK_INT < 33) tr("Требуется Android 13+", "Requires Android 13+") else
                if (routeCount == 0) tr("Выключены", "Off") else tr("$routeCount подсетей вне VPN", "$routeCount CIDR bypassed"),
            editable && Build.VERSION.SDK_INT >= 33, ::routeExclusionsDialog))
        gap(content, 8)
        val filters = TunnelSettingsStore(this).trafficFilters()
        val filterCount = filters.ruleCount()
        content.addView(settingRow(R.drawable.settings_dns, tr("Фильтры трафика и DNS", "Traffic & DNS filters"),
            if (filterCount == 0) tr("Выключены", "Off") else tr("$filterCount правил · реклама, трекеры, домены", "$filterCount rules · ads, trackers, domains"),
            true) { open(Page.TRAFFIC_FILTERS) })
        gap(content, 8)
        content.addView(settingRow(R.drawable.native_file, tr("Перенос правил приложений", "App routing backup"),
            tr("Через VPN: ${routing.included.size} · Вне VPN: ${routing.excluded.size}",
                "VPN: ${routing.included.size} · Bypass: ${routing.excluded.size}"),
            !readingDocument) { routingBackupMenu(editable) })
    }

    private fun showSettingsOverview(content: LinearLayout, state: Profiles, editable: Boolean) {
        val store = TunnelSettingsStore(this)
        val lan = store.lanProxy()
        val chain = store.chain()
        val sections = listOf(
            Triple(Page.PROFILES, "${state.entries.size} · ${state.subscriptions.size} " + tr("подписок", "subs"), true),
            Triple(Page.GENERAL, "${themeLabels[selectedTheme()]} · ${selectedAccent().let { if (AppLocale.isRussian(this)) it.labelRu else it.labelEn }}", true),
            Triple(Page.CHAIN, if (chain.enabled) tr("Включена", "Enabled") else tr("Одиночный сервер", "Single hop"), state.entries.size >= 2),
            Triple(Page.TUNNEL, "MTU ${store.read().mtu} · ${if (store.read().ipv6) "IPv4/IPv6" else "IPv4"}", true),
            Triple(Page.DNS, store.read().dns4, true),
            Triple(Page.INBOUND, if (lan.enabled) tr("Порт ${lan.port}", "Port ${lan.port}") else tr("Выключена", "Off"), true),
            Triple(Page.LOGS, tr("События VPN и ядер", "VPN & core events"), true),
            Triple(Page.ABOUT, packageManager.getPackageInfo(packageName, 0).versionName.orEmpty(), true),
        )
        for ((destination, summary, show) in sections) {
            if (!show) continue
            content.addView(settingRow(destination.icon, destination.label(this), summary, true) {
                if (destination == Page.LOGS) showLog() else open(destination)
            })
            gap(content, 8)
        }
        content.addView(settingRow(R.drawable.native_file, tr("Резервная копия профилей", "Profiles backup"),
            tr("Профили и подписки (JSON)", "Profiles & subscriptions (JSON)"), editable, ::backupMenu))
    }

    private fun showInbound(content: LinearLayout, selected: Profile?, editable: Boolean) {
        val store = TunnelSettingsStore(this)
        val lan = store.lanProxy()
        if (detectedLanIp == null) detectedLanIp = LanNetworkInfo.detectHostIp()
        InboundContent.render(
            context = this,
            content = content,
            palette = palette,
            config = lan,
            hostIp = detectedLanIp,
            activeProtocol = selected?.protocol,
            lanRunning = TunnelClient.lanActive && TunnelClient.status == ConnectionStatus.READY,
            editable = editable,
            onToggleEnabled = { enabled ->
                val updated = if (enabled && lan.password.isBlank()) {
                    lan.copy(enabled = true, password = UUID.randomUUID().toString().substring(0, 12))
                } else lan.copy(enabled = enabled)
                store.saveLanProxy(updated)
                render()
            },
            onEditPort = {
                val f = form()
                val portField = field(f, "1024–65535", lan.port.toString())
                portField.inputType = InputType.TYPE_CLASS_NUMBER
                formDialog(tr("Порт LAN-прокси", "LAN proxy port"), f, tr("Сохранить", "Save")) {
                    val p = portField.text.toString().trim().toIntOrNull()
                    if (p == null || p !in LanProxyConfig.PORT_RANGE) {
                        portField.error = "1024–65535"
                        false
                    } else {
                        store.saveLanProxy(lan.copy(port = p))
                        render()
                        true
                    }
                }.show()
            },
            onEditCredentials = {
                val f = form()
                val userField = field(f, tr("Логин (например vetroff)", "Username"), lan.username)
                val passField = field(f, tr("Пароль (пусто — без пароля)", "Password (blank = none)"), lan.password)
                f.addView(button(tr("Сгенерировать пароль", "Generate password"), true) {
                    passField.setText(UUID.randomUUID().toString().replace("-", "").substring(0, 12))
                })
                formDialog(tr("Аутентификация LAN", "LAN authentication"), f, tr("Сохранить", "Save")) {
                    val candidate = runCatching {
                        lan.copy(
                            username = userField.text.toString().trim().ifEmpty { LanProxyConfig.DEFAULT_USER },
                            password = passField.text.toString(),
                        ).validated()
                    }
                    if (candidate.isFailure) {
                        userField.error = tr("Недопустимые символы в логине или пароле", "Invalid characters")
                        false
                    } else {
                        store.saveLanProxy(candidate.getOrThrow())
                        render()
                        true
                    }
                }.show()
            },
            onRefreshIp = {
                detectedLanIp = LanNetworkInfo.detectHostIp()
                render()
            },
            onCopyLink = { http ->
                val ip = detectedLanIp
                if (LanProxyConfig.isLocalOnly(ip)) {
                    toast(tr("Подключитесь к Wi-Fi или включите точку доступа.", "Connect to Wi-Fi or enable hotspot."))
                } else {
                    val url = if (http) lan.httpUrl(ip!!) else lan.socksUrl(ip!!)
                    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("LAN Proxy", url))
                    toast(tr("Ссылка LAN-прокси скопирована.", "LAN proxy link copied."))
                }
            },
            onShowQr = { http ->
                val ip = detectedLanIp
                if (LanProxyConfig.isLocalOnly(ip)) {
                    toast(tr("Подключитесь к Wi-Fi или включите точку доступа.", "Connect to Wi-Fi or enable hotspot."))
                } else {
                    val url = if (http) lan.httpUrl(ip!!) else lan.socksUrl(ip!!)
                    showConfigurationQr(tr("LAN-прокси", "LAN Proxy"), url)
                }
            },
            onOpenWifiGuide = { open(Page.WIFI_GUIDE) },
        )
    }

    private fun showChain(content: LinearLayout, state: Profiles, editable: Boolean) {
        val store = TunnelSettingsStore(this)
        val selection = store.chain()
        val primary = state.selected
        ChainContent.render(
            context = this,
            content = content,
            palette = palette,
            profiles = state,
            selection = selection,
            editable = editable,
            onToggle = { enabled ->
                store.saveChain(selection.copy(enabled = enabled))
                render()
            },
            onPickExit = {
                val candidates = state.entries.filter {
                    !it.removedFromSubscription && primary != null && ChainConfig.canChain(primary, it)
                }
                if (candidates.isEmpty()) {
                    toast(tr("Добавьте профиль Sudoku или Mieru (TCP) для выходного звена.", "Add a Sudoku or Mieru (TCP) profile as exit hop."))
                    return@render
                }
                val labels = candidates.map { "${it.name} (${it.protocol.label})" }.toTypedArray()
                val checked = candidates.indexOfFirst { it.id == selection.exitProfileId }
                AlertDialog.Builder(this).setTitle(tr("Выходной сервер", "Exit server"))
                    .setSingleChoiceItems(labels, checked) { dialog, idx ->
                        store.saveChain(selection.copy(enabled = true, exitProfileId = candidates[idx].id))
                        dialog.dismiss()
                        render()
                    }
                    .setNegativeButton(tr("Отмена", "Cancel"), null).show()
            },
        )
    }

    private fun settingsOverflowMenu(editable: Boolean) {
        val items = arrayOf(
            tr("Экспорт настроек (без паролей)", "Export settings (anonymous)"),
            tr("Экспорт настроек (полный)", "Export settings (full)"),
            tr("Импорт настроек из файла", "Import settings from file"),
            tr("Сбросить настройки по умолчанию", "Reset settings to defaults"),
        )
        AlertDialog.Builder(this).setTitle(tr("Настройки", "Settings")).setItems(items) { _, choice ->
            when (choice) {
                0 -> {
                    pendingSettingsExportSecrets = false
                    chooseBackupDocument(Intent.ACTION_CREATE_DOCUMENT, EXPORT_SETTINGS_DOCUMENT, "VetrOFF-settings.json")
                }
                1 -> confirm(tr("Экспорт с паролями?", "Include secrets?"),
                    tr("Файл будет содержать пароль раздачи LAN.", "File will include LAN proxy password."),
                    tr("Экспортировать", "Export")) {
                    pendingSettingsExportSecrets = true
                    chooseBackupDocument(Intent.ACTION_CREATE_DOCUMENT, EXPORT_SETTINGS_DOCUMENT, "VetrOFF-settings-full.json")
                }
                2 -> if (editable) chooseBackupDocument(Intent.ACTION_OPEN_DOCUMENT, IMPORT_SETTINGS_DOCUMENT)
                else toast(tr("Остановите VPN перед импортом настроек.", "Disconnect VPN before importing settings."))
                3 -> if (editable) confirm(tr("Сбросить настройки?", "Reset settings?"),
                    tr("Профили и подписки сохранятся. Настройки туннеля, DNS, фильтров, LAN и оформления вернутся к стандартным.",
                        "Profiles and subscriptions are kept. Tunnel, DNS, filters, LAN, and theme settings will be reset."),
                    tr("Сбросить", "Reset")) {
                    TunnelSettingsStore(this).reset()
                    display.edit().clear().apply()
                    recreate()
                } else toast(tr("Остановите VPN перед сбросом настроек.", "Disconnect VPN before resetting settings."))
            }
        }.show()
    }

    private fun home(content: LinearLayout, selected: Profile?, status: ConnectionStatus, busy: Boolean, editable: Boolean) {
        if (selected == null && !status.isActive) {
            content.gravity = Gravity.CENTER
            content.addView(icon(R.drawable.home_add_moderator, palette.accent), fixed(72, 72))
            gap(content, 20)
            content.addView(label("Добавьте профиль, чтобы подключиться", 19, palette.text, true).centered())
            gap(content, 12)
            content.addView(button("Добавить профиль", editable, ::addMenu))
            return
        }
        content.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = surfaceDrawable(palette, 22)
            elevation = dp(1).toFloat()
            setPadding(dp(14), dp(12), dp(14), dp(12))
            val region = selected?.let { ServerRegionDetector.detect(it.name) }
            addView(FrameLayout(this@MainActivity).apply {
                background = GradientDrawable().apply {
                    setColor(palette.accent.withAlpha(0.14f))
                    cornerRadius = dp(14).toFloat()
                }
                if (region != null) {
                    addView(label(region.flag, 19, palette.accent).centered(), FrameLayout.LayoutParams(-1, -1))
                } else {
                    addView(icon(R.drawable.settings_view_list, palette.accent), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
                }
            }, fixed(42, 42).apply { marginEnd = dp(12) })
            addView(column().apply {
                addView(label(selected?.name ?: tr("Профили", "Profiles"), 16, palette.text, true))
                selected?.let { p ->
                    val meta = LinearLayout(this@MainActivity).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        addView(uiPill(p.protocol.label, palette.accent.withAlpha(0.14f), palette.accent))
                        ProfileForm.endpointSummary(p)?.let { ep ->
                            addView(label(" · $ep", 12, palette.muted).apply { maxLines = 1 })
                        }
                    }
                    gap(this, 4)
                    addView(meta)
                }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(icon(R.drawable.native_chevron, palette.muted), fixed(22, 22))
            setOnClickListener { open(Page.PROFILES) }
            isFocusable = true
        })
        gap(content, 28)
        val ready = status == ConnectionStatus.READY
        val starting = launching || status == ConnectionStatus.STARTING
        val canStop = pendingServerSwitch == null && (ready || starting)
        val actionName = when {
            TunnelClient.alwaysOn && (ready || starting) -> tr("Настройки VPN", "VPN Settings")
            starting -> tr("Отменить", "Cancel")
            status == ConnectionStatus.STOPPING -> tr("Отключение…", "Stopping…")
            ready -> tr("Отключить", "Disconnect")
            else -> tr("Подключить", "Connect")
        }
        val color = when {
            busy -> Color.rgb(242, 184, 75)
            ready -> Color.rgb(76, 175, 80)
            status == ConnectionStatus.FAILED -> Color.rgb(211, 47, 47)
            else -> palette.indicator
        }
        val text = when {
            busy || ready -> Color.rgb(14, 30, 21)
            status == ConnectionStatus.FAILED -> Color.WHITE
            else -> palette.accent
        }
        val power = column().apply {
            gravity = Gravity.CENTER
            background = shape(color, 100)
            elevation = dp(4).toFloat()
            contentDescription = actionName
            stateDescriptionCompat(this, statusText(status))
            isEnabled = canStop || (!busy && !loadingSubscription && !readingDocument && selected != null)
            addView(icon(if (status == ConnectionStatus.FAILED) R.drawable.privacy_error else R.drawable.home_power, text), fixed(48, 48))
            gap(this, 12)
            addView(label(actionName, 16, text, true).centered())
            setOnClickListener { view ->
                haptic(view)
                if (canStop) requestStop()
                else selected?.let { requestVpn(it.id) }
            }
        }
        val available = (resources.configuration.screenWidthDp - 88).coerceAtLeast(100)
        val powerSize = (176 * resources.configuration.fontScale.coerceIn(1f, 1.6f)).roundToInt().coerceAtMost(available)
        content.addView(power, fixed(powerSize, powerSize).apply { gravity = Gravity.CENTER_HORIZONTAL })
        gap(content, 14)
        content.addView(label(statusText(status), 15,
            if (status == ConnectionStatus.FAILED) palette.error else palette.muted).centered())
        TunnelClient.chainSummary?.takeIf { ready }?.let { chain ->
            gap(content, 4)
            content.addView(label(tr("Цепочка: ", "Chain: ") + chain, 13, palette.accent, true).centered())
        }
        if (ready && TunnelClient.lanActive) {
            gap(content, 4)
            content.addView(label(tr("Раздача LAN активна · порт ", "LAN sharing active · port ") +
                TunnelSettingsStore(this).lanProxy().port, 12, palette.success).centered())
        }
        gap(content, 8)
        val health = when (status) {
            ConnectionStatus.READY -> tr("Проверка соединения", "Check connection")
            ConnectionStatus.IDLE -> tr("Диагностика", "Diagnostics")
            else -> tr("Диагностика", "Diagnostics")
        }
        content.addView(button(health, true, ::openDiagnostics))
        gap(content, 10)
        if (selected != null) {
            val result = serverProbes.results[selected]
            val serverCard = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = surfaceDrawable(palette, 22)
                elevation = dp(1).toFloat()
                setPadding(dp(14), dp(12), dp(8), dp(12))
                addView(uiIconBadge(R.drawable.native_flash, palette), fixed(42, 42).apply { marginEnd = dp(12) })
                addView(column().apply {
                    addView(label(tr("Серверы", "Servers"), 13, palette.muted))
                    addView(label(selected.name, 15, palette.text, true).apply { maxLines = 1 })
                }, LinearLayout.LayoutParams(0, -2, 1f))
                when (result) {
                    is ServerProbeResult.Success -> {
                        val tone = when {
                            result.millis < 150 -> palette.success
                            result.millis < 400 -> palette.warning
                            else -> palette.error
                        }
                        addView(uiPill("${result.millis} ms", tone.withAlpha(0.15f), tone),
                            LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(4) })
                    }
                    ServerProbeResult.Running -> addView(label("…", 13, palette.accent, true))
                    ServerProbeResult.Failed -> addView(uiPill(tr("Сбой", "Fail"), palette.error.withAlpha(0.15f), palette.error))
                    null -> Unit
                }
                addView(iconAction(R.drawable.native_wifi_signal, tr("Проверить задержку", "Ping server"), {
                    if (!serverProbes.isTesting) serverProbes.start(listOf(selected))
                }), fixed(42, 42))
                setOnClickListener { open(Page.SERVERS) }
                isFocusable = true
            }
            content.addView(serverCard)
            gap(content, 12)
        }
        TrafficPanel(this, palette.accent, palette.surface, palette.text, palette.muted, palette.outline).also {
            trafficPanel = it
            it.bind(
                TunnelClient.traffic.takeIf { ready },
                if (ready) TunnelClient.connectedSinceElapsed else 0L,
                if (ready) TunnelClient.chainSummary ?: selected?.protocol?.label else null,
            )
            content.addView(it)
        }
        gap(content, 14)
        content.addView(settingRow(R.drawable.home_tune, tr("Быстрые настройки", "Quick settings"), "", true, ::quickSettings))
    }

    private fun quickSettings() {
        val dialog = Dialog(this)
        val panel = form().apply {
            setPadding(dp(16), dp(16), dp(16), dp(20))
            addView(label(tr("Быстрые настройки", "Quick settings"), 20, palette.text, true))
            gap(this, 12)
        }
        val store = TunnelSettingsStore(this)
        val settings = store.read()
        val lan = store.lanProxy()
        val chain = store.chain()
        val state = profiles.read()
        val active = state.entries.firstOrNull { it.id == TunnelClient.activeProfileId } ?: state.selected
        val status = TunnelClient.status
        if (status == ConnectionStatus.READY && active != null && !TunnelClient.alwaysOn) {
            panel.addView(settingRow(R.drawable.native_refresh, tr("Переподключить VPN", "Reconnect VPN"), active.name, true) {
                dialog.dismiss()
                pendingServerSwitch = active.id
                if (!requestStop()) pendingServerSwitch = null
                render()
            })
            gap(panel, 8)
            panel.addView(settingRow(R.drawable.home_health, tr("Проверить соединение", "Check connection"), active.name, true) {
                dialog.dismiss()
                openDiagnostics()
            })
            gap(panel, 8)
        } else if ((status == ConnectionStatus.IDLE || status == ConnectionStatus.FAILED) && active != null) {
            panel.addView(settingRow(R.drawable.home_power, tr("Подключить", "Connect"), active.name, true) {
                dialog.dismiss()
                requestVpn(active.id)
            })
            gap(panel, 8)
        }
        fun shortcut(destination: Page, description: String) {
            panel.addView(settingRow(destination.icon, destination.label(this), description, true) {
                dialog.dismiss()
                quickSettingsDestination = destination
                open(destination)
            })
            gap(panel, 8)
        }
        shortcut(Page.INBOUND, if (lan.enabled) tr("Включена · порт ${lan.port}", "On · port ${lan.port}") else tr("Выключена", "Off"))
        if (state.entries.size >= 2) {
            shortcut(Page.CHAIN, if (chain.enabled) tr("Цепочка активна", "Chain enabled") else tr("Выключена", "Off"))
        }
        shortcut(Page.TUNNEL, "MTU · ${settings.mtu}")
        shortcut(Page.DNS, if (active?.protocol == Protocol.NAIVE) tr("Встроенный DNS NaiveProxy", "Built-in NaiveProxy DNS") else active?.dns4Override ?: settings.dns4)
        shortcut(Page.APPS, profiles.appRouting().mode.title)
        shortcut(Page.GENERAL, themeLabels[selectedTheme()])
        panel.addView(settingRow(R.drawable.settings_description, tr("Журнал подключения", "Connection logs"), statusText(status), true) {
            dialog.dismiss()
            showLog()
        })
        gap(panel, 8)
        panel.addView(button(tr("Закрыть", "Close"), true, dialog::dismiss))
        showBottomPanel(dialog, panel)
    }

    private fun showProfiles(content: LinearLayout, state: Profiles, editable: Boolean) {
        val search = field(content, "Название, протокол или подписка", profileSearch)
        gap(content, 12)
        val results = column()
        content.addView(results)
        fun showResults() {
            results.removeAllViews()
            val groups = state.profileGroups(profileSearch)
            if (groups.isEmpty()) {
                results.addView(label(if (profileSearch.isBlank()) "Профилей пока нет." else "Ничего не найдено.", 15, palette.muted))
                gap(results, 8)
                if (state.entries.isEmpty()) results.addView(button("Добавить профиль", editable, ::addMenu))
            }
            for (group in groups) {
                val subscription = group.subscription
                if (subscription == null) {
                    section(results, "Локальные профили")
                } else {
                    val description = "${subscriptionSummary(this, subscription)}\nСерверов: ${group.serverCount}"
                    results.addView(row(subscription.name, description, !loadingSubscription) {
                        subscriptionActions(subscription, editable)
                    })
                    gap(results, 8)
                }
                for (profile in group.profiles) {
                    val marker = when {
                        profile.removedFromSubscription -> " · Удалён из подписки"
                        profile.id == state.selectedId -> " · Выбран"
                        else -> ""
                    }
                    results.addView(settingRow(R.drawable.settings_view_list, profile.name,
                        profile.protocol.label + marker, true) { openProfileDetails(profile) })
                    gap(results, 8)
                }
                gap(results, 8)
            }
        }
        search.observeText { profileSearch = it; showResults() }
        content.isFocusableInTouchMode = true
        content.requestFocus()
        showResults()
        content.addView(button(if (loadingSubscription) "Загрузка…" else "Добавить подписку", editable) { subscriptionDialog() })
    }

    private fun openProfileDetails(profile: Profile) {
        detailsProfileId = profile.id
        detailsParent = page
        open(Page.PROFILE_DETAILS)
    }

    private fun showProfileDetails(content: LinearLayout, state: Profiles, status: ConnectionStatus,
                                   busy: Boolean, editable: Boolean) {
        val profile = state.entries.firstOrNull { it.id == detailsProfileId }
        if (profile == null) {
            content.addView(label("Профиль больше недоступен.", 16, palette.muted))
            return
        }
        val subscription = state.subscriptions.firstOrNull { it.id == profile.subscription }
        val selected = state.selectedId == profile.id
        val active = TunnelClient.activeProfileId == profile.id && status.isActive
        val profileState = when {
            profile.removedFromSubscription -> "Удалён из подписки · до отключения"
            active -> statusText(status)
            selected -> "Выбран"
            else -> "Не выбран"
        }
        diagnosticCard(content, tr("Профиль", "Profile"), profile.name)
        diagnosticCard(content, tr("Протокол", "Protocol"), profile.protocol.label)
        ProfileForm.endpointSummary(profile)?.let { ep ->
            diagnosticCard(content, tr("Адрес сервера", "Server endpoint"), ep)
        }
        diagnosticCard(content, tr("Состояние", "State"), profileState)
        if (subscription == null) {
            diagnosticCard(content, "Источник", "Локальный профиль")
        } else {
            content.addView(settingRow(R.drawable.native_arrow_down, subscription.name,
                subscriptionSummary(this, subscription), !loadingSubscription) {
                subscriptionActions(subscription, editable)
            })
            gap(content, 8)
        }
        val globalMtu = TunnelSettingsStore(this).read().mtu
        content.addView(settingRow(R.drawable.settings_layers, "MTU профиля",
            profile.mtuOverride?.toString() ?: "Общий · $globalMtu", editable && !profile.removedFromSubscription) {
            profileMtuDialog(profile)
        })
        gap(content, 8)
        val global = TunnelSettingsStore(this).read()
        val (dns4, dns6) = profile.effectiveDns(global.dns4, global.dns6)
        val customDns = profile.protocol != Protocol.NAIVE
        val useIpv6 = global.ipv6 || profile.protocol == Protocol.VETROFF
        val dnsDescription = if (!customDns) "Встроенный DNS NaiveProxy" else
            "IPv4: $dns4 · " + (if (profile.dns4Override == null) "общий" else "свой") +
                "\nIPv6: " + (if (useIpv6) "$dns6 · " + (if (profile.dns6Override == null) "общий" else "свой")
                else "не используется")
        content.addView(settingRow(R.drawable.settings_dns, "DNS профиля", dnsDescription,
            editable && customDns && !profile.removedFromSubscription) { profileDnsDialog(profile) })
        gap(content, 8)
        if (profile.protocol == Protocol.HYSTERIA) {
            val summary = "SNI: ${profile.tlsSni ?: tr("Из ссылки", "From link")}\n" +
                tr("Отпечаток: ", "Pin: ") + (if (profile.tlsPin == null) tr("Из ссылки", "From link") else tr("Задан", "Custom"))
            content.addView(settingRow(R.drawable.native_shield, "TLS Hysteria2", summary,
                editable && !profile.removedFromSubscription) { profileTlsDialog(profile) })
            gap(content, 8)
            val bwSummary = if (profile.hysteriaUpMbps == null && profile.hysteriaDownMbps == null) {
                tr("По умолчанию (авто)", "Default (auto)")
            } else {
                "↑ ${profile.hysteriaUpMbps ?: "—"} Mbps · ↓ ${profile.hysteriaDownMbps ?: "—"} Mbps"
            }
            content.addView(settingRow(R.drawable.native_flash, tr("Полоса Hysteria2", "Hysteria2 bandwidth"), bwSummary,
                editable && !profile.removedFromSubscription) { profileBandwidthDialog(profile) })
            gap(content, 8)
        }
        val measurement = diagnosticCard(content, "Проверка сервера", "")
        val check = Button(this).apply {
            isAllCaps = false
            setTextColor(palette.accent)
            setOnClickListener {
                if (serverProbes.total == 1 && serverProbes.results[profile] == ServerProbeResult.Running) {
                    serverProbes.cancel()
                } else {
                    serverProbes.start(listOf(profile))
                }
            }
        }
        content.addView(check)
        refreshProfileDetails = {
            val result = serverProbes.results[profile]
            val canCancel = serverProbes.isTesting && serverProbes.total == 1 && result == ServerProbeResult.Running
            measurement.text = ConnectionDiagnostics.probe(result)
            check.text = if (canCancel) "Остановить проверку" else "Проверить сервер"
            check.isEnabled = canCancel || (!busy && !serverProbes.isTesting && !profile.removedFromSubscription)
        }
        refreshProfileDetails?.invoke()
        if (!selected && !profile.removedFromSubscription) {
            content.addView(button(if (status == ConnectionStatus.READY) "Переподключиться к профилю" else "Выбрать профиль",
                !busy && !loadingSubscription && !readingDocument) { selectServer(profile) })
        }
        content.addView(button("Поделиться профилем", true) {
            shareConfiguration(profile.name, ProfileTransfer.text(profile), profile.id)
        })
        if (subscription != null) {
            content.addView(button("Поделиться подпиской", true) {
                shareConfiguration(subscription.name, subscription.url, subscription.id, isSubscription = true)
            })
        }
        if (profile.subscription.isEmpty()) {
            gap(content, 12)
            content.addView(button("Редактировать", editable) { profileDialog(profile) })
            content.addView(button("Удалить профиль", editable) {
                confirm("Удалить профиль?", profile.name) {
                    if (!TunnelClient.status.isActive && !launching) {
                        update { it.delete(profile.id) }
                        open(detailsParent)
                    }
                }
            })
        }
    }

    private fun profileMtuDialog(profile: Profile) {
        val form = form()
        val field = field(form, "1280–1500 или пусто для общего MTU", profile.mtuOverride?.toString().orEmpty())
        field.inputType = InputType.TYPE_CLASS_NUMBER
        formDialog("MTU профиля", form, "Сохранить") {
            val value = field.text.toString().trim()
            val mtu = value.toIntOrNull()
            if (value.isNotEmpty() && (mtu == null || mtu !in TunnelSettings.MTU_RANGE)) {
                field.error = "Допустимый диапазон 1280–1500"
                false
            } else if (TunnelClient.status.isActive || launching || loadingSubscription || readingDocument) {
                toast("Остановите VPN перед изменением профиля.")
                false
            } else {
                update { state -> state.copy(entries = state.entries.map {
                    if (it.id == profile.id && !it.removedFromSubscription) it.copy(mtuOverride = mtu) else it
                }) }
                true
            }
        }.show()
    }

    private fun profileDnsDialog(profile: Profile) {
        if (profile.protocol == Protocol.NAIVE) return
        val settings = TunnelSettingsStore(this).read()
        val form = form()
        form.addView(label("Пустое поле наследует общий DNS. Изменения действуют после следующего подключения.", 13, palette.muted))
        val ipv4 = field(form, "IPv4 · ${settings.dns4}", profile.dns4Override.orEmpty())
        val ipv6 = field(form, "IPv6 · ${settings.dns6}", profile.dns6Override.orEmpty())
        if (!settings.ipv6 && profile.protocol != Protocol.VETROFF) {
            form.addView(label("IPv6 DNS сохранится, но не используется в режиме только IPv4.", 13, palette.muted))
        }
        formDialog("DNS профиля", form, "Сохранить") {
            val dns4 = ipv4.text.toString().trim().ifEmpty { null }
            val dns6 = ipv6.text.toString().trim().ifEmpty { null }
            TunnelClient.refresh(this)
            when {
                dns4 != null && !TunnelSettings.validDns(dns4, false) -> {
                    ipv4.error = "Введите числовой адрес IPv4"
                    false
                }
                dns6 != null && !TunnelSettings.validDns(dns6, true) -> {
                    ipv6.error = "Введите числовой адрес IPv6"
                    false
                }
                TunnelClient.status.isActive || launching || loadingSubscription || readingDocument -> {
                    toast("Остановите VPN перед изменением профиля.")
                    false
                }
                else -> {
                    val current = profiles.read().entries.firstOrNull { it.id == profile.id }
                    if (current == null || current.removedFromSubscription || current.protocol == Protocol.NAIVE) {
                        toast("Профиль больше недоступен.")
                        false
                    } else {
                        update { state -> state.copy(entries = state.entries.map {
                            if (it.id == current.id) it.copy(dns4Override = dns4, dns6Override = dns6) else it
                        }) }
                        true
                    }
                }
            }
        }.show()
    }

    private fun profileTlsDialog(profile: Profile) {
        if (profile.protocol != Protocol.HYSTERIA) return
        val form = form()
        form.addView(label("Пустые поля сохраняют параметры исходной ссылки. SNI должен соответствовать серверу; SHA-256 берите из доверенного источника. Проверка сертификатов не отключается этой настройкой.", 13, palette.muted))
        val sni = field(form, "Имя сервера (SNI)", profile.tlsSni.orEmpty())
        val pin = field(form, "SHA-256 сертификата (64 hex)", profile.tlsPin.orEmpty())
        formDialog("TLS Hysteria2", form, "Сохранить") {
            val name = sni.text.toString().trim().ifEmpty { null }
            val fingerprint = pin.text.toString().trim().ifEmpty { null }
            TunnelClient.refresh(this)
            when {
                name != null && !app.vetroff.client.core.HysteriaTls.validSni(name) -> {
                    sni.error = "Введите корректное доменное имя"
                    false
                }
                fingerprint != null && !app.vetroff.client.core.HysteriaTls.validPin(fingerprint) -> {
                    pin.error = "Ожидается SHA-256: 64 шестнадцатеричных символа"
                    false
                }
                TunnelClient.status.isActive || launching || loadingSubscription || readingDocument -> {
                    toast("Остановите VPN перед изменением профиля.")
                    false
                }
                else -> {
                    val current = profiles.read().entries.firstOrNull { it.id == profile.id }
                    if (current != profile || current.removedFromSubscription) {
                        toast("Профиль изменился. Откройте настройки заново.")
                        false
                    } else {
                        update { state -> state.copy(entries = state.entries.map {
                            if (it.id == current.id) it.copy(tlsSni = name, tlsPin = fingerprint) else it
                        }) }
                        true
                    }
                }
            }
        }.show()
    }

    private fun shareConfiguration(title: String, data: String, id: String, isSubscription: Boolean = false) {
        val actions = arrayOf("Скопировать", "Отправить", "Показать QR-код", "Сохранить в файл")
        val content = form()
        content.addView(label("Конфигурация может содержать данные для подключения.", 14, palette.muted))
        val dialog = AlertDialog.Builder(this).setTitle(title).setView(content)
            .setNegativeButton("Закрыть", null).create()
        val qrFits = data.length <= 2953 && data.toByteArray(Charsets.UTF_8).size <= 2953
        val fitsAndroidMessage = data.length <= 128 * 1024
        actions.forEachIndexed { index, action ->
            val enabled = when (index) {
                0, 1 -> fitsAndroidMessage
                2 -> qrFits
                else -> true
            }
            content.addView(button(action, enabled) {
                when (index) {
                    0 -> runCatching {
                        val clip = ClipData.newPlainText(title, data)
                        clip.description.extras = PersistableBundle().apply {
                            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                        }
                        getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                    }.onSuccess {
                        if (Build.VERSION.SDK_INT <= 32) toast("Конфигурация скопирована.")
                    }.onFailure { toast("Не удалось скопировать конфигурацию.") }
                    1 -> {
                        try {
                            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_TEXT, data), title))
                        } catch (_: ActivityNotFoundException) {
                            toast("Android не нашёл приложение для отправки.")
                        }
                    }
                    2 -> showConfigurationQr(title, data)
                    3 -> chooseConfigurationExport(id, isSubscription, data.trimStart().startsWith("{"))
                }
            })
        }
        if (!fitsAndroidMessage) {
            content.addView(label("Для конфигурации такого размера используйте сохранение в файл.", 13, palette.muted))
        } else if (!qrFits) {
            content.addView(label("Конфигурация слишком велика для QR-кода.", 13, palette.muted))
        }
        dialog.show()
    }

    private fun chooseConfigurationExport(id: String, isSubscription: Boolean, json: Boolean) {
        if (readingDocument || pendingConfigExport != null) return
        val name = if (isSubscription) "VetrOFF-subscription" else "VetrOFF-profile"
        val extension = if (json) "json" else "txt"
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(if (json) "application/json" else "text/plain")
            .putExtra(Intent.EXTRA_TITLE, "$name.$extension")
        pendingConfigExport = id
        exportingSubscription = isSubscription
        try {
            startActivityForResult(intent, EXPORT_CONFIG_DOCUMENT)
        } catch (_: ActivityNotFoundException) {
            pendingConfigExport = null
            exportingSubscription = false
            toast("Android не нашёл приложение для выбора файла.")
        }
    }

    private fun exportConfiguration(uri: Uri?) {
        val id = pendingConfigExport
        val isSubscription = exportingSubscription
        pendingConfigExport = null
        exportingSubscription = false
        if (id == null || uri == null) return
        val snapshot = profiles.read()
        val data = if (isSubscription) snapshot.subscriptions.firstOrNull { it.id == id }?.url
            else snapshot.entries.firstOrNull { it.id == id }?.let(ProfileTransfer::text)
        if (data.isNullOrBlank()) {
            toast("Конфигурация больше недоступна.")
            return
        }
        runDocumentTask({
            contentResolver.openOutputStream(uri)?.use { it.write(data.toByteArray(Charsets.UTF_8)) }
                ?: throw IOException("Could not write configuration")
        }) {
            toast(if (it.isSuccess) "Конфигурация сохранена." else "Не удалось сохранить конфигурацию.")
        }
    }

    private fun showConfigurationQr(title: String, data: String) {
        val bitmap = runCatching { ProfileQr.encode(data) }.getOrNull()
        if (bitmap == null) {
            toast("Не удалось создать QR-код. Скопируйте или отправьте конфигурацию.")
            return
        }
        val content = form()
        val image = ImageView(this).apply {
            setImageBitmap(bitmap)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "QR-код конфигурации"
        }
        content.addView(image, LinearLayout.LayoutParams(-1, dp(284)))
        AlertDialog.Builder(this).setTitle(title).setView(content)
            .setPositiveButton("Закрыть", null).show()
    }

    private fun profileBandwidthDialog(profile: Profile) {
        if (profile.protocol != Protocol.HYSTERIA) return
        val f = form()
        f.addView(label(tr("Необязательные лимиты Brutal для Hysteria2 (Мбит/с, 1–10000). Пустые поля отключают ограничение.",
            "Optional Hysteria2 Brutal bandwidth limits (Mbps, 1–10000). Leave empty for default."), 13, palette.muted))
        val upField = field(f, tr("Отдача (Mbps)", "Upload (Mbps)"), profile.hysteriaUpMbps?.toString().orEmpty()).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val downField = field(f, tr("Загрузка (Mbps)", "Download (Mbps)"), profile.hysteriaDownMbps?.toString().orEmpty()).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        formDialog(tr("Полоса Hysteria2", "Hysteria2 bandwidth"), f, tr("Сохранить", "Save")) {
            val upText = upField.text.toString().trim()
            val downText = downField.text.toString().trim()
            val up = upText.toIntOrNull()
            val down = downText.toIntOrNull()
            when {
                upText.isNotEmpty() && (up == null || up !in 1..10000) -> { upField.error = "1–10000"; false }
                downText.isNotEmpty() && (down == null || down !in 1..10000) -> { downField.error = "1–10000"; false }
                TunnelClient.status.isActive || launching -> { toast(tr("Остановите VPN перед изменением профиля.", "Disconnect VPN first.")); false }
                else -> {
                    update { state -> state.copy(entries = state.entries.map {
                        if (it.id == profile.id && !it.removedFromSubscription) it.copy(hysteriaUpMbps = up, hysteriaDownMbps = down) else it
                    }) }
                    true
                }
            }
        }.show()
    }

    private fun navigation(): View = LinearLayout(this).apply {
        background = surfaceDrawable(palette, 28)
        elevation = dp(2).toFloat()
        layoutParams = LinearLayout.LayoutParams(-1, dp(67)).apply {
            setMargins(dp(16), dp(4), dp(16), dp(10))
        }
        for (destination in listOf(Page.HOME, Page.PRIVACY, Page.SETTINGS)) {
            addView(column().apply {
                gravity = Gravity.CENTER
                isSelected = page == destination
                val color = if (isSelected) palette.accent else palette.muted
                addView(FrameLayout(this@MainActivity).apply {
                    if (isSelected) background = shape(palette.indicator, 18)
                    addView(icon(destination.icon, color), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
                }, fixed(64, 32))
                addView(label(destination.label(this@MainActivity), 12, color, isSelected).centered())
                setOnClickListener { open(destination) }
                contentDescription = destination.label(this@MainActivity)
            }, LinearLayout.LayoutParams(0, -1, 1f))
        }
    }

    private fun serverOrder(): ServerOrder =
        ServerOrder.entries.firstOrNull { it.name == display.getString("serverOrder", null) } ?: ServerOrder.DEFAULT

    private fun serverSortDialog() {
        val labels = arrayOf("По порядку", "По названию", "По задержке")
        AlertDialog.Builder(this).setTitle("Сортировка серверов")
            .setSingleChoiceItems(labels, serverOrder().ordinal) { dialog, index ->
                display.edit().putString("serverOrder", ServerOrder.entries[index].name).apply()
                dialog.dismiss()
                render()
            }.show()
    }

    private fun chooseFastestServer(candidates: List<Profile>) {
        if (candidates.isEmpty() || serverProbes.isTesting || launching || loadingSubscription || readingDocument) return
        serverProbes.chooseFastest(candidates) { best ->
            if (!screenStarted || page != Page.SERVERS || isFinishing || isDestroyed) return@chooseFastest
            if (best == null) {
                toast("Нет серверов с успешной HTTPS-проверкой.")
                return@chooseFastest
            }
            TunnelClient.refresh(this)
            if (launching || loadingSubscription || readingDocument || pendingServerSwitch != null || TunnelClient.status.isBusy) return@chooseFastest
            val latest = profiles.read()
            if (best !in latest.entries || best.removedFromSubscription) return@chooseFastest
            if (latest.selectedId == best.id) toast("Самый быстрый проверенный сервер уже выбран.")
            else selectServer(best)
        }
    }

    private fun selectServer(profile: Profile) {
        val state = profiles.read()
        if (state.selectedId == profile.id || state.entries.none { it.id == profile.id && !it.removedFromSubscription }) return
        TunnelClient.refresh(this)
        if (TunnelClient.alwaysOn && TunnelClient.status.isActive) {
            toast("Сначала отключите постоянный VPN в настройках Android.")
            return
        }
        when (TunnelClient.status) {
            ConnectionStatus.IDLE, ConnectionStatus.FAILED -> update { it.copy(selectedId = profile.id) }
            ConnectionStatus.READY -> confirm("Переподключиться?", "VPN на короткое время отключится. Новый сервер: ${profile.name}", "Переподключиться") {
                if (TunnelClient.status != ConnectionStatus.READY || pendingServerSwitch != null) return@confirm
                pendingServerSwitch = profile.id
                if (!requestStop()) pendingServerSwitch = null
                render()
            }
            else -> Unit
        }
    }

    private fun completeServerSwitch(): Boolean {
        val next = pendingServerSwitch ?: return false
        if (TunnelClient.status.isActive) return false
        pendingServerSwitch = null
        if (TunnelClient.status != ConnectionStatus.IDLE) return false
        if (profiles.read().entries.none { it.id == next && !it.removedFromSubscription }) return false
        update { it.copy(selectedId = next) }
        requestVpn(next)
        return true
    }

    private fun addMenu() {
        val dialog = Dialog(this)
        val menu = form().apply {
            setPadding(dp(16), dp(16), dp(16), dp(20))
            addView(label("Добавить профиль", 20, palette.text, true))
            gap(this, 16)
        }
        val choices = LinearLayout(this).apply { setBaselineAligned(false) }
        fun tile(text: String, iconId: Int, action: () -> Unit) {
            choices.addView(column().apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                setPadding(dp(3), dp(6), dp(3), dp(6))
                addView(FrameLayout(this@MainActivity).apply {
                    background = shape(palette.indicator, 18)
                    addView(icon(iconId, palette.accent), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
                }, fixed(52, 48))
                gap(this, 8)
                addView(label(text, 13, palette.text).centered())
                setOnClickListener { dialog.dismiss(); action() }
                isFocusable = true
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        tile("Буфер обмена", R.drawable.native_clipboard) { importText(clipboard().orEmpty()) }
        tile("Файл", R.drawable.native_file, ::chooseDocument)
        tile("QR-код", R.drawable.native_qr) {
            startActivityForResult(Intent(this, QrScannerActivity::class.java), SCAN_QR)
        }
        tile("Вручную", R.drawable.native_add, ::manualImport)
        menu.addView(choices)
        showBottomPanel(dialog, menu)
    }

    private fun showBottomPanel(dialog: Dialog, content: LinearLayout) {
        val panel = ScrollView(this).apply {
            background = shape(palette.background, 26)
            clipToOutline = true
            addView(content)
        }
        dialog.setContentView(panel)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
        }
        dialog.show()
        val maxHeight = dp((resources.configuration.screenHeightDp - 48).coerceAtLeast(160))
        val width = minOf(resources.displayMetrics.widthPixels, dp(456))
        panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST))
        dialog.window?.setLayout(width, panel.measuredHeight)
    }

    private fun manualImport() {
        AlertDialog.Builder(this).setTitle("Добавить вручную")
            .setItems(arrayOf("Ссылка или конфигурация", "Подписка по ссылке")) { _, choice ->
                if (choice == 0) profileDialog() else subscriptionDialog()
            }.show()
    }

    private fun chooseDocument() {
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/*", "application/json", "image/*", "application/octet-stream"))
        startActivityForResult(pick, PROFILE_DOCUMENT)
    }

    private fun backupMenu() {
        AlertDialog.Builder(this).setTitle("Резервная копия")
            .setItems(arrayOf("Сохранить копию", "Восстановить из файла")) { _, choice ->
                if (choice == 0) {
                    confirm("Сохранить копию?", "Файл содержит ссылки, пароли профилей и подписок. Храните его в закрытом месте.", "Выбрать файл") {
                        chooseBackupDocument(Intent.ACTION_CREATE_DOCUMENT, EXPORT_BACKUP_DOCUMENT)
                    }
                } else {
                    chooseBackupDocument(Intent.ACTION_OPEN_DOCUMENT, RESTORE_BACKUP_DOCUMENT)
                }
            }.show()
    }

    private fun chooseBackupDocument(action: String, request: Int, filename: String = "VetrOFF-profiles.json") {
        val intent = Intent(action).addCategory(Intent.CATEGORY_OPENABLE)
        if (action == Intent.ACTION_CREATE_DOCUMENT) {
            intent.setType("application/json").putExtra(Intent.EXTRA_TITLE, filename)
        } else {
            intent.setType("*/*")
        }
        try {
            startActivityForResult(intent, request)
        } catch (_: ActivityNotFoundException) {
            toast("Android не нашёл приложение для выбора файла.")
        }
    }

    private fun routingBackupMenu(editable: Boolean) {
        val actions = if (editable) arrayOf("Сохранить правила", "Восстановить из файла") else arrayOf("Сохранить правила")
        AlertDialog.Builder(this).setTitle("Перенос правил приложений").setItems(actions) { _, choice ->
            if (choice == 0) {
                chooseBackupDocument(Intent.ACTION_CREATE_DOCUMENT, EXPORT_ROUTING_DOCUMENT, "VetrOFF-app-routing.json")
            } else {
                chooseBackupDocument(Intent.ACTION_OPEN_DOCUMENT, RESTORE_ROUTING_DOCUMENT)
            }
        }.setNegativeButton("Закрыть", null).show()
    }

    private fun exportRouting(uri: Uri) {
        val routing = profiles.appRouting()
        runDocumentTask({
            val data = AppRoutingBackup.encode(routing)
            contentResolver.openOutputStream(uri)?.use { it.write(data) }
                ?: throw IOException("Could not write routing backup")
        }) {
            toast(if (it.isSuccess) "Правила приложений сохранены." else "Не удалось сохранить правила приложений.")
        }
    }

    private fun restoreRouting(uri: Uri) {
        runDocumentTask({
            AppRoutingBackup.decode(ProfileDocument.readText(contentResolver, uri, AppRoutingBackup.MAX_BYTES))
        }) { result ->
            val routing = result.getOrNull()
            if (routing == null) {
                toast("Не удалось прочитать файл правил приложений.")
                return@runDocumentTask
            }
            val summary = "${routing.mode.title}\nЧерез VPN: ${routing.included.size} · Вне VPN: ${routing.excluded.size}"
            confirm("Заменить правила приложений?", summary, "Восстановить") {
                TunnelClient.refresh(this)
                if (TunnelClient.status.isActive || launching || pendingServerSwitch != null) {
                    toast("Остановите VPN, чтобы восстановить правила приложений.")
                } else {
                    profiles.setAppRouting(routing)
                    routingDraft = null
                    render()
                    toast("Правила приложений восстановлены.")
                }
            }
        }
    }

    private fun exportBackup(uri: Uri) {
        val snapshot = profiles.read()
        runDocumentTask({
            val data = ProfileBackup.encode(snapshot)
            contentResolver.openOutputStream(uri)?.use { it.write(data) }
                ?: throw IOException("Could not write backup")
        }) {
            toast(if (it.isSuccess) "Копия сохранена." else "Не удалось сохранить копию.")
        }
    }

    private fun restoreBackup(uri: Uri) {
        if (TunnelClient.status.isActive || launching || loadingSubscription) return
        runDocumentTask({
            ProfileBackup.decode(ProfileDocument.readText(contentResolver, uri, ProfileBackup.MAX_BYTES))
        }) { result ->
            val restored = result.getOrNull()
            if (restored == null) {
                toast("Не удалось прочитать резервную копию.")
            } else {
                val counts = "Профилей: ${restored.entries.size}. Подписок: ${restored.subscriptions.size}."
                confirm("Восстановить профили и подписки?", "$counts Текущие профили и подписки будут заменены.", "Восстановить") {
                    if (TunnelClient.status.isActive || launching || loadingSubscription) {
                        toast("Остановите VPN и дождитесь завершения обновления подписок.")
                    } else {
                        update { restored }
                    }
                }
            }
        }
    }

    private fun importDocument(uri: Uri) {
        runDocumentTask({ ProfileDocument.read(contentResolver, uri) }) { result ->
            val value = result.getOrNull()
            if (value.isNullOrBlank()) toast("Не удалось прочитать профиль или QR-код.")
            else importText(value)
        }
    }

    private fun <T> runDocumentTask(operation: () -> T, finished: (Result<T>) -> Unit) {
        if (readingDocument) return
        readingDocument = true
        render()
        worker.execute {
            val result = runCatching(operation)
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                readingDocument = false
                render()
                finished(result)
            }
        }
    }

    private fun openLauncherShortcut(intent: Intent?): Boolean {
        val destination = when (intent?.action) {
            "app.vetroff.client.SHOW_SERVERS" -> Page.SERVERS
            "app.vetroff.client.SHOW_DIAGNOSTICS" -> Page.DIAGNOSTICS
            else -> return false
        }
        startupSplash?.remove()
        if (destination == Page.DIAGNOSTICS) diagnosticsParent = Page.HOME
        TunnelClient.refresh(this)
        open(destination)
        return true
    }

    private fun importShared(intent: Intent?) {
        if (intent == null || TunnelClient.status.isActive || loadingSubscription || readingDocument) return
        val content = when (intent.action) {
            Intent.ACTION_SEND -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        }
        content?.let(::importText)
    }

    private fun importText(raw: String) {
        val value = raw.trim().removePrefix("\uFEFF").trimStart()
        if (value.length <= 65536 && SubscriptionImport.acceptsUrl(value)) {
            val existing = profiles.read().subscriptions.firstOrNull { it.url == value }
            if (existing == null) {
                subscriptionDialog(value)
            } else {
                toast("Эта подписка уже добавлена.")
                subscriptionActions(existing, !TunnelClient.status.isActive && !launching && !loadingSubscription)
            }
            return
        }
        val batch = SubscriptionImport.parseBatch(value)
        if (batch.entries.isEmpty()) {
            toast(if (value.isBlank()) "Нет данных для импорта." else "Поддерживаемые профили не найдены.")
            return
        }
        val additions = profiles.read().newImportEntries(batch.entries)
        val duplicates = batch.repeated + batch.entries.size - additions.size
        val counts = additions.groupingBy { it.protocol }.eachCount()
        val message = buildString {
            append("Новых профилей: ${additions.size}")
            Protocol.entries.forEach { protocol ->
                counts[protocol]?.let { append("\n${protocol.label}: $it") }
            }
            append("\nДубликатов: $duplicates")
            if (batch.unrecognized > 0) append("\nНеподдерживаемых строк: ${batch.unrecognized}")
            if (batch.limited) append("\nДостигнут лимит профилей за один импорт.")
        }
        AlertDialog.Builder(this).setTitle("Предпросмотр импорта").setMessage(message)
            .setNegativeButton(if (additions.isEmpty()) "Закрыть" else "Отмена", null)
            .apply {
                if (additions.isNotEmpty()) setPositiveButton("Импортировать") { _, _ ->
                    update { it.importEntries(additions) }
                }
            }.create().apply { setCanceledOnTouchOutside(false) }.show()
    }

    private fun profileDialog(profile: Profile? = null) {
        ProfileEditor.show(
            context = this,
            palette = palette,
            profile = profile,
            clipboard = ::clipboard,
            canSubmit = {
                profile == null || (!TunnelClient.status.isActive && !launching && profile in profiles.read().entries)
            },
            onSave = { title, protocol, address ->
                update {
                    if (profile == null) it.save(null, title, protocol, address)
                    else it.editManualProfile(profile, title, protocol, address)
                }
            },
        )
    }

    private fun subscriptionDialog(url: String = "") {
        val form = form()
        val name = field(form, "Название", "")
        val address = field(form, "HTTPS-ссылка на подписку", url, secret = true)
        formDialog("Добавить подписку", form, "Загрузить") {
            val source = address.text.toString().trim()
            if (source.length > 65536 || !SubscriptionImport.acceptsUrl(source)) {
                address.error = "Нужна корректная HTTPS-ссылка."
                false
            } else if (profiles.read().subscriptions.any { it.url == source }) {
                address.error = "Эта подписка уже добавлена."
                false
            } else {
                refresh(Subscription(UUID.randomUUID().toString(),
                    name.text.toString().trim().ifEmpty { "Подписка" }, source), allowNew = true)
                true
            }
        }.show()
    }

    private fun subscriptionActions(subscription: Subscription, editable: Boolean) {
        val toggle = if (subscription.autoRefresh) "Отключить автообновление" else "Включить автообновление"
        val actions = arrayOf("Обновить", toggle, "Поделиться подпиской", "Интервал автообновления")
        val labels = if (editable) actions + "Удалить" else actions
        AlertDialog.Builder(this).setTitle(subscription.name).setItems(labels) { _, choice ->
            when (choice) {
                0 -> refresh(subscription)
                1 -> update { current ->
                    current.copy(subscriptions = current.subscriptions.map {
                        if (it.id == subscription.id) it.copy(autoRefresh = !it.autoRefresh) else it
                    })
                }
                2 -> shareConfiguration(subscription.name, subscription.url, subscription.id, isSubscription = true)
                3 -> subscriptionInterval(subscription)
                4 -> confirm("Удалить подписку и её профили?", subscription.name) {
                    if (!TunnelClient.status.isActive) update { it.deleteSubscription(subscription.id) }
                }
            }
        }.show()
    }

    private fun subscriptionInterval(subscription: Subscription) {
        val intervals = SubscriptionInterval.entries
        AlertDialog.Builder(this).setTitle("Интервал автообновления")
            .setSingleChoiceItems(intervals.map { "${it.hours} ч" }.toTypedArray(), subscription.interval.ordinal) { dialog, index ->
                update { state ->
                    state.copy(subscriptions = state.subscriptions.map {
                        if (it.id == subscription.id) it.copy(interval = intervals[index]) else it
                    })
                }
                dialog.dismiss()
            }.setNegativeButton("Отмена", null).show()
    }

    private fun subscriptionUpdatesDialog() {
        AlertDialog.Builder(this).setTitle("Автообновление подписок")
            .setSingleChoiceItems(arrayOf("Включено", "Выключено"), if (SubscriptionUpdates.enabled(this)) 0 else 1) { dialog, index ->
                val scheduled = SubscriptionUpdates.setEnabled(this, index == 0)
                dialog.dismiss()
                if (!scheduled) toast("Android пока не запланировал обновления.")
                render()
            }.setNegativeButton("Отмена", null).show()
    }

    private fun refresh(subscription: Subscription, allowNew: Boolean = false) {
        if (loadingSubscription) return
        val current = profiles.read().subscriptions.firstOrNull { it.id == subscription.id }
        if (current == null && !allowNew) {
            render()
            return
        }
        val requested = current ?: subscription
        loadingSubscription = true
        render()
        worker.execute {
            val result = runCatching { SubscriptionImport.fetch(requested.url) }.getOrNull()
            val time = System.currentTimeMillis()
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                loadingSubscription = false
                val changed = runCatching {
                    profiles.update {
                        it.refreshSubscription(requested, result?.profiles, time, TunnelClient.activeProfileId,
                            allowNew = allowNew && current == null, usage = result?.usage)
                    }
                }.getOrElse {
                    toast("Не удалось сохранить профили.")
                    render()
                    return@runOnUiThread
                }
                SubscriptionUpdates.reconcile(this)
                when {
                    result == null -> toast("Не удалось обновить подписку.")
                    changed -> toast("Загружено профилей: ${result.profiles.size}")
                    else -> toast("Подписка уже изменилась.")
                }
                render()
            }
        }
    }

    private fun showAppRouting(editable: Boolean) {
        root.addView(AppRoutingContent(this, palette, routingDraft ?: profiles.appRouting(),
            appSearch, hideSystemApps, editable, { routingDraft = it }, { appSearch = it },
            { hideSystemApps = it }) { draft ->
            TunnelClient.refresh(this)
            if (TunnelClient.status.isActive || launching) {
                toast("Отключите VPN, чтобы изменить маршрутизацию.")
            } else {
                profiles.setAppRouting(draft)
                onBackPressed()
            }
        }, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun selectedTheme(): Int = display.getInt("theme", 0).takeIf { it in themeLabels.indices } ?: 0

    private fun selectedAccent(): AccentChoice = AccentChoice.fromStored(display.getString("accent", null))

    private fun selectedReleaseChannel(): ReleaseChannel =
        ReleaseChannel.entries.firstOrNull { it.name == display.getString("releaseChannel", null) } ?: ReleaseChannel.STABLE

    private fun tr(ru: String, en: String): String = AppLocale.tr(this, ru, en)

    private fun themeDialog() {
        AlertDialog.Builder(this).setTitle(tr("Оформление", "Theme"))
            .setSingleChoiceItems(themeLabels, selectedTheme()) { dialog, selected ->
                display.edit().putInt("theme", selected).apply()
                dialog.dismiss()
                recreate()
            }.setNegativeButton(tr("Отмена", "Cancel"), null).show()
    }

    private fun accentDialog() {
        val choices = AccentChoice.entries
        val ru = AppLocale.isRussian(this)
        val labels = choices.map { if (ru) it.labelRu else it.labelEn }.toTypedArray()
        AlertDialog.Builder(this).setTitle(tr("Акцентный цвет", "Accent color"))
            .setSingleChoiceItems(labels, selectedAccent().ordinal) { dialog, index ->
                display.edit().putString("accent", choices[index].name).apply()
                dialog.dismiss()
                recreate()
            }.setNegativeButton(tr("Отмена", "Cancel"), null).show()
    }

    private fun languageDialog() {
        val choices = AppLanguage.entries
        val ru = AppLocale.isRussian(this)
        val labels = choices.map { if (ru) it.labelRu else it.labelEn }.toTypedArray()
        AlertDialog.Builder(this).setTitle(tr("Язык интерфейса", "Language"))
            .setSingleChoiceItems(labels, AppLocale.current(this).ordinal) { dialog, index ->
                AppLocale.save(this, choices[index])
                dialog.dismiss()
                recreate()
            }.setNegativeButton(tr("Отмена", "Cancel"), null).show()
    }

    private fun showGeneralSettings(content: LinearLayout) {
        val ru = AppLocale.isRussian(this)
        content.addView(settingRow(R.drawable.native_settings, tr("Оформление", "Theme"), themeLabels[selectedTheme()], true, ::themeDialog))
        gap(content, 8)
        val accent = selectedAccent()
        content.addView(settingRow(R.drawable.home_tune, tr("Акцентный цвет", "Accent color"),
            if (ru) accent.labelRu else accent.labelEn, true, ::accentDialog))
        gap(content, 8)
        val lang = AppLocale.current(this)
        content.addView(settingRow(R.drawable.settings_description, tr("Язык", "Language"),
            if (ru) lang.labelRu else lang.labelEn, true, ::languageDialog))
        gap(content, 8)
        content.addView(settingRow(R.drawable.native_settings, tr("Уменьшение движения", "Reduce motion"),
            if (display.getBoolean("reduceMotion", false)) tr("Включено · статичная заставка", "Enabled · static splash")
            else tr("По настройкам Android", "Follow Android setting"),
            true) {
            val current = display.getBoolean("reduceMotion", false)
            AlertDialog.Builder(this).setTitle(tr("Уменьшение движения", "Reduce motion"))
                .setSingleChoiceItems(arrayOf(tr("По настройкам Android", "Follow Android"),
                    tr("Без анимации заставки", "Disable splash animation")), if (current) 1 else 0) { dialog, selected ->
                    display.edit().putBoolean("reduceMotion", selected == 1).apply()
                    dialog.dismiss()
                    render()
                }.setNegativeButton(tr("Отмена", "Cancel"), null).show()
        })
        gap(content, 8)
        content.addView(settingRow(R.drawable.native_arrow_down, tr("Автообновление подписок", "Auto-refresh subscriptions"),
            if (SubscriptionUpdates.enabled(this)) tr("Включено · по интервалам подписок", "Enabled · per-subscription interval")
            else tr("Выключено", "Off"),
            true, ::subscriptionUpdatesDialog))
        gap(content, 8)
        content.addView(uiToggleRow(R.drawable.native_power, tr("Тактильный отклик", "Haptic feedback"),
            if (hapticsEnabled()) tr("Вибрация при подключении и отключении", "Vibrate on connect and disconnect")
            else tr("Выключен", "Off"), hapticsEnabled(), palette, true) { checked ->
            display.edit().putBoolean("haptics", checked).apply()
            render()
        })
        gap(content, 8)
        val dynNotif = display.getBoolean("dynamicNotification", true)
        content.addView(uiToggleRow(R.drawable.native_info, tr("Динамическое уведомление", "Dynamic notification"),
            if (dynNotif) tr("Показывать активный сервер и протокол", "Show active server and protocol")
            else tr("Только статус подключения", "Connection state only"), dynNotif, palette, true) { checked ->
            display.edit().putBoolean("dynamicNotification", checked).apply()
            render()
        })
    }

    private fun hapticsEnabled() = display.getBoolean("haptics", true)

    private fun haptic(view: View) {
        if (!hapticsEnabled()) return
        view.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) android.view.HapticFeedbackConstants.CONFIRM
            else android.view.HapticFeedbackConstants.VIRTUAL_KEY)
    }

    private fun showTunnelSettings(content: LinearLayout, editable: Boolean) {
        val store = TunnelSettingsStore(this)
        val settings = store.read()
        if (page == Page.TUNNEL) {
            content.addView(settingRow(R.drawable.settings_layers, "MTU", settings.mtu.toString(), editable) {
                val form = form()
                val field = field(form, "1280–1500", settings.mtu.toString())
                field.inputType = InputType.TYPE_CLASS_NUMBER
                formDialog("MTU туннеля", form, "Сохранить") {
                    val mtu = field.text.toString().toIntOrNull()
                    if (mtu == null || mtu !in TunnelSettings.MTU_RANGE) {
                        field.error = "Допустимый диапазон 1280–1500"
                        false
                    } else {
                        store.save(settings.copy(mtu = mtu))
                        render()
                        true
                    }
                }.show()
            })
            gap(content, 8)
            val vetroff = profiles.read().selected?.protocol == Protocol.VETROFF
            content.addView(settingRow(R.drawable.settings_layers, "IPv6",
                if (vetroff) "VetroffProxy · включён" else if (settings.ipv6) "Через VPN" else "Блокируется для VPN-приложений",
                editable && !vetroff) {
                AlertDialog.Builder(this).setTitle("IPv6")
                    .setMessage("В режиме только IPv4 Android блокирует IPv6 для приложений в VPN. Исключённые приложения и соединение самого ядра не ограничиваются. VetroffProxy сохраняет двухстековый режим.")
                    .setPositiveButton(if (settings.ipv6) "Только IPv4" else "Включить IPv6") { _, _ ->
                        store.save(settings.copy(ipv6 = !settings.ipv6))
                        render()
                    }.setNegativeButton("Отмена", null).show()
            })
            gap(content, 8)
            content.addView(settingRow(R.drawable.native_power, tr("Восстановление VPN", "VPN auto-recovery"),
                if (settings.autoRecover) tr("Включено · до 4 попыток", "Enabled · up to 4 retries") else tr("Выключено", "Off"), editable) {
                AlertDialog.Builder(this).setTitle(tr("Восстановление VPN", "VPN auto-recovery"))
                    .setMessage(tr("После обрыва ядра или возврата сети клиент может пересоздать туннель. Пока туннель закрыт, трафик может идти вне VPN. Это не блокировка трафика.",
                        "After a core crash or network return, the client can rebuild the tunnel. Traffic may bypass VPN while recreating. This is not a kill switch."))
                    .setPositiveButton(if (settings.autoRecover) tr("Выключить", "Disable") else tr("Включить", "Enable")) { _, _ ->
                        store.save(settings.copy(autoRecover = !settings.autoRecover))
                        render()
                    }.setNegativeButton(tr("Отмена", "Cancel"), null).show()
            })
            gap(content, 8)
            content.addView(uiToggleRow(R.drawable.settings_layers, tr("VetroffProxy: только TCP", "VetroffProxy: TCP-only"),
                tr("Отключить UDP-транспорт в VetroffProxy при блокировке UDP", "Disable UDP transport in VetroffProxy when UDP is throttled"),
                settings.vetroffTcpOnly, palette, editable) { checked ->
                store.save(settings.copy(vetroffTcpOnly = checked))
                render()
            })
        } else {
            val protocol = profiles.read().selected?.protocol
            val customDns = protocol != Protocol.NAIVE
            val ipv6Enabled = settings.ipv6 || protocol == Protocol.VETROFF
            if (!customDns) content.addView(label("NaiveProxy использует встроенный DNS. Настройки ниже применяются к другим протоколам.", 14, palette.muted))
            else {
                content.addView(settingRow(R.drawable.settings_dns, "Восстановить DNS по умолчанию",
                    "Quad9 · IPv4 и IPv6", editable) {
                    confirm("Сбросить DNS?", "Оба адреса вернутся к значениям по умолчанию.", "Сбросить") {
                        store.save(settings.copy(dns4 = TunnelSettings.DEFAULT.dns4, dns6 = TunnelSettings.DEFAULT.dns6))
                        render()
                    }
                })
                gap(content, 8)
            }
            for (ipv6 in listOf(false, true)) {
                val name = if (ipv6) "DNS IPv6" else "DNS IPv4"
                val value = if (ipv6) settings.dns6 else settings.dns4
                content.addView(settingRow(R.drawable.settings_dns, name, value, editable && customDns && (!ipv6 || ipv6Enabled)) {
                    val form = form()
                    val field = field(form, name, value)
                    formDialog(name, form, "Сохранить") {
                        val address = field.text.toString().trim()
                        if (!TunnelSettings.validDns(address, ipv6)) {
                            field.error = "Введите числовой адрес ${if (ipv6) "IPv6" else "IPv4"}"
                            false
                        } else {
                            store.save(if (ipv6) settings.copy(dns6 = address) else settings.copy(dns4 = address))
                            render()
                            true
                        }
                    }.show()
                })
                gap(content, 8)
            }
            if (!ipv6Enabled) content.addView(label("DNS IPv6 не используется в режиме только IPv4.", 13, palette.muted))
        }
        gap(content, 8)
        if (!editable) content.addView(label("Остановите VPN, чтобы изменить параметры.", 13, palette.muted))
    }

    private fun requestVpn(id: String) {
        pendingProfile = id
        val permission = VpnService.prepare(this)
        if (permission == null) startTunnel() else startActivityForResult(permission, VPN_PERMISSION)
    }

    private fun routeExclusionsDialog() {
        if (Build.VERSION.SDK_INT < 33) return
        val store = TunnelSettingsStore(this)
        val form = form()
        form.addView(label("Указанные IP-подсети будут идти напрямую, вне VPN. Одна CIDR на строку (например 192.168.1.0/24). Пустой список отключает исключения. При системной блокировке, пересечении с DNS или выключенном IPv6 соответствующие правила не применяются. Это не маршрутизация по доменам.", 13, palette.muted))
        val field = field(form, "IP/CIDR", store.excludedRoutes().joinToString("\n"), multiline = true)
        formDialog("IP-исключения", form, "Сохранить") {
            val ranges = runCatching { app.vetroff.client.core.RouteExclusions.parse(field.text.toString()) }
            TunnelClient.refresh(this)
            when {
                ranges.isFailure -> {
                    field.error = "Некорректная или служебная подсеть; максимум 128 CIDR"
                    false
                }
                TunnelClient.status.isActive || launching || pendingServerSwitch != null -> {
                    toast("Остановите VPN перед изменением маршрутов.")
                    false
                }
                else -> {
                    store.saveExcludedRoutes(ranges.getOrThrow())
                    render()
                    true
                }
            }
        }.show()
    }

    private fun dnsFilterDialog() {
        val store = TunnelSettingsStore(this)
        val form = form()
        form.addView(label("Экспериментальная блокировка обычных UDP DNS-запросов к настроенным DNS через Sudoku, Hysteria2 и Mieru. Один домен или *.поддомен на строку. Пустой список отключает фильтр. TCP DNS, DoH/DoT, прямые IP, фрагменты и другие DNS не фильтруются. Это не полная блокировка сайтов. NaiveProxy и VetroffProxy не затрагиваются.", 13, palette.muted))
        val rules = field(form, "example.org\n*.example.org", store.dnsFilterRules(), multiline = true)
        formDialog("Фильтр UDP DNS", form, "Сохранить") {
            val validated = runCatching { app.vetroff.client.core.DnsFilterPolicy.rules(rules.text.toString()) }
            TunnelClient.refresh(this)
            when {
                validated.isFailure -> {
                    rules.error = "Некорректный список доменов; максимум 256 правил"
                    false
                }
                TunnelClient.status.isActive || launching || pendingServerSwitch != null -> {
                    toast("Остановите VPN перед изменением фильтра.")
                    false
                }
                else -> {
                    store.saveDnsFilterRules(validated.getOrThrow())
                    render()
                    true
                }
            }
        }.show()
    }

    private fun vpnSystemSettings() {
        AlertDialog.Builder(this).setTitle("Защита от утечек")
            .setMessage("В системных настройках VPN выберите VetrOFF Client, включите постоянный VPN и блокировку соединений без VPN. Если профиль не работает, Android может полностью заблокировать доступ в Интернет. Исключённые из VPN приложения тоже могут быть заблокированы. Для отключения защиты вернитесь в настройки Android. Сначала добавьте и проверьте профиль.")
            .setPositiveButton("Настройки Android") { _, _ ->
                try {
                    startActivity(Intent(android.provider.Settings.ACTION_VPN_SETTINGS))
                } catch (_: ActivityNotFoundException) {
                    toast("Настройки VPN недоступны на этом устройстве.")
                }
            }.setNegativeButton("Отмена", null).show()
    }

    private fun requestStop(): Boolean {
        TunnelClient.refresh(this)
        if (TunnelClient.alwaysOn) {
            vpnSystemSettings()
            return false
        }
        try {
            startService(Intent(this, TunnelService::class.java).setAction(TunnelService.STOP))
            return true
        } catch (_: IllegalStateException) {
            toast("Android не принял запрос на отключение VPN.")
        } catch (_: SecurityException) {
            toast("Android не разрешил отключить VPN.")
        }
        return false
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            VPN_PERMISSION -> if (resultCode == RESULT_OK) startTunnel() else pendingProfile = null
            PROFILE_DOCUMENT -> if (resultCode == RESULT_OK) data?.data?.let(::importDocument) else Unit
            SCAN_QR -> if (resultCode == RESULT_OK) data?.getStringExtra(QrScannerActivity.RESULT_QR)?.let(::importText) else Unit
            EXPORT_BACKUP_DOCUMENT -> if (resultCode == RESULT_OK) data?.data?.let(::exportBackup) else Unit
            RESTORE_BACKUP_DOCUMENT -> if (resultCode == RESULT_OK) data?.data?.let(::restoreBackup) else Unit
            EXPORT_CONFIG_DOCUMENT -> exportConfiguration(data?.data.takeIf { resultCode == RESULT_OK })
            EXPORT_ROUTING_DOCUMENT -> if (resultCode == RESULT_OK) data?.data?.let(::exportRouting) else Unit
            RESTORE_ROUTING_DOCUMENT -> if (resultCode == RESULT_OK) data?.data?.let(::restoreRouting) else Unit
            EXPORT_LOG_DOCUMENT -> exportLog(data?.data.takeIf { resultCode == RESULT_OK })
            EXPORT_SETTINGS_DOCUMENT -> if (resultCode == RESULT_OK) data?.data?.let(::exportSettings) else Unit
            IMPORT_SETTINGS_DOCUMENT -> if (resultCode == RESULT_OK) data?.data?.let(::importSettings) else Unit
        }
    }

    private fun currentSettingsSnapshot(): AppSettingsSnapshot {
        val store = TunnelSettingsStore(this)
        val tunnel = store.read()
        val filters = store.trafficFilters()
        val lan = store.lanProxy()
        return AppSettingsSnapshot(
            theme = selectedTheme(),
            accent = selectedAccent().name,
            language = AppLocale.current(this).name,
            reduceMotion = display.getBoolean("reduceMotion", false),
            haptics = hapticsEnabled(),
            dynamicNotification = display.getBoolean("dynamicNotification", true),
            releaseChannel = selectedReleaseChannel(),
            mtu = tunnel.mtu,
            dns4 = tunnel.dns4,
            dns6 = tunnel.dns6,
            ipv6 = tunnel.ipv6,
            autoRecover = tunnel.autoRecover,
            vetroffTcpOnly = tunnel.vetroffTcpOnly,
            excludedRoutes = store.excludedRoutes().map { it.toString() },
            blockAds = filters.blockAds,
            blockTelemetry = filters.blockTelemetry,
            blockMalware = filters.blockMalware,
            dnsCustomRules = filters.customRules,
            lanEnabled = lan.enabled,
            lanPort = lan.port,
            lanUser = lan.username,
            lanPassword = lan.password,
        )
    }

    private fun exportSettings(uri: Uri) {
        val snap = currentSettingsSnapshot()
        val withSecrets = pendingSettingsExportSecrets
        runDocumentTask({
            val data = SettingsTransfer.encode(snap, includeSecrets = withSecrets)
            contentResolver.openOutputStream(uri)?.use { it.write(data) }
                ?: throw IOException("Could not write settings")
        }) {
            toast(if (it.isSuccess) tr("Настройки сохранены.", "Settings exported.") else tr("Не удалось сохранить настройки.", "Export failed."))
        }
    }

    private fun importSettings(uri: Uri) {
        if (TunnelClient.status.isActive || launching) return
        runDocumentTask({
            SettingsTransfer.decode(ProfileDocument.readText(contentResolver, uri, SettingsTransfer.MAX_BYTES))
        }) { result ->
            val decoded = result.getOrNull()
            if (decoded == null) {
                toast(tr("Не удалось прочитать файл настроек.", "Invalid settings file."))
                return@runDocumentTask
            }
            confirm(tr("Импортировать настройки?", "Import settings?"),
                "MTU ${decoded.mtu} · DNS ${decoded.dns4} · LAN ${if (decoded.lanEnabled) decoded.lanPort else "off"}",
                tr("Импортировать", "Import")) {
                if (TunnelClient.status.isActive || launching) {
                    toast(tr("Остановите VPN перед импортом настроек.", "Disconnect VPN first."))
                } else {
                    val store = TunnelSettingsStore(this)
                    store.save(TunnelSettings(decoded.mtu, decoded.dns4, decoded.dns6, decoded.autoRecover, decoded.ipv6, decoded.vetroffTcpOnly))
                    store.saveExcludedRoutes(app.vetroff.client.core.RouteExclusions.parse(decoded.excludedRoutes.joinToString("\n")))
                    store.saveTrafficFilters(app.vetroff.client.core.TrafficFilterState(
                        decoded.blockAds, decoded.blockTelemetry, decoded.blockMalware, decoded.dnsCustomRules,
                    ))
                    store.saveLanProxy(LanProxyConfig(decoded.lanEnabled, decoded.lanPort, decoded.lanUser, decoded.lanPassword))
                    display.edit()
                        .putInt("theme", decoded.theme)
                        .putString("accent", decoded.accent)
                        .putString("language", decoded.language)
                        .putBoolean("reduceMotion", decoded.reduceMotion)
                        .putBoolean("haptics", decoded.haptics)
                        .putBoolean("dynamicNotification", decoded.dynamicNotification)
                        .putString("releaseChannel", decoded.releaseChannel.name)
                        .apply()
                    recreate()
                }
            }
        }
    }

    private fun startTunnel() {
        val id = pendingProfile ?: return
        pendingProfile = null
        val profile = profiles.read().entries.firstOrNull { it.id == id } ?: return
        try {
            startForegroundService(TunnelClient.startIntent(this, profile))
            launching = true
        } catch (_: IllegalStateException) {
            toast("Android не разрешил запуск VPN.")
        } catch (_: SecurityException) {
            toast("Android не разрешил запуск VPN.")
        }
        render()
    }

    private fun openDiagnostics() {
        diagnosticsParent = page
        open(Page.DIAGNOSTICS)
    }

    private fun checkActiveInternet(protocol: Protocol) {
        val session = TunnelClient.readySession ?: return
        if (checkingInternet) return
        checkingInternet = true
        internetSession = session
        internetResult = ActiveInternetResult.Running
        refreshDiagnostics?.invoke()
        internetWorker.execute {
            val result = TunnelClient.checkInternet(applicationContext, session)
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                checkingInternet = false
                syncTunnel()
                internetResult = result.takeIf { TunnelClient.readySession == session }
                when (val completed = internetResult) {
                    is ActiveInternetResult.Success -> recordCheck(protocol, Scope.ACTIVE, Outcome.SUCCESS, completed.millis)
                    ActiveInternetResult.Failed -> recordCheck(protocol, Scope.ACTIVE, Outcome.FAILED)
                    ActiveInternetResult.Unavailable -> recordCheck(protocol, Scope.ACTIVE, Outcome.UNAVAILABLE)
                    else -> Unit
                }
                refreshDiagnostics?.invoke()
            }
        }
    }

    private fun showDiagnostics(content: LinearLayout, profile: Profile?, status: ConnectionStatus, busy: Boolean) {
        section(content, "Подключение")
        val vpn = diagnosticCard(content, "Состояние VPN", statusText(status))
        val network = diagnosticCard(content, "Оценка сети Android", "")
        val protocol = profile?.protocol?.label ?: "Профиль не выбран"
        diagnosticCard(content, "Профиль", profile?.let { "${it.name} · $protocol" } ?: protocol)
        val routing = profiles.appRouting()
        val routingSummary = if (routing.mode == AppRoutingMode.ALL) routing.mode.title
            else "${routing.mode.title} · ${routing.selection.size}"
        diagnosticCard(content, "Маршрутизация приложений", routingSummary)
        val applied = diagnosticCard(content, tr("Параметры запущенного TUN", "Applied TUN parameters"), TunnelClient.appliedParameters ?: tr("Нет активного туннеля", "No active tunnel"))
        val vetroffLive = if (profile?.protocol == Protocol.VETROFF) {
            diagnosticCard(content, tr("Состояние VetroffProxy AAR", "VetroffProxy AAR snapshot"),
                TunnelClient.vetroffStatusJson?.takeIf { it.isNotBlank() && it != "{}" } ?: tr("Нет данных активной сессии", "No active session snapshot"))
        } else null
        gap(content, 12)
        section(content, "Интернет через VPN")
        val activeInternet = diagnosticCard(content, "HTTPS через ядро текущего сеанса", "")
        val checkInternet = Button(this).apply {
            isAllCaps = false
            setTextColor(palette.accent)
            setOnClickListener { profile?.let { checkActiveInternet(it.protocol) } }
        }
        content.addView(checkInternet)
        gap(content, 12)
        section(content, "Проверка сервера")
        val probe = diagnosticCard(content, "HTTPS-запрос через выбранный профиль", "")
        content.addView(label("Google, затем Cloudflare при сбое. Проверка выполняется отдельно от текущего VPN.", 13, palette.muted))
        val check = Button(this).apply {
            isAllCaps = false
            setTextColor(palette.accent)
            setOnClickListener {
                if (serverProbes.isTesting) serverProbes.cancel()
                else profile?.let { selected ->
                    serverProbes.start(listOf(selected)) { result ->
                        when (result) {
                            is ServerProbeResult.Success -> recordCheck(selected.protocol, Scope.PROFILE, Outcome.SUCCESS, result.millis)
                            ServerProbeResult.Failed -> recordCheck(selected.protocol, Scope.PROFILE, Outcome.FAILED)
                            ServerProbeResult.Running -> Unit
                        }
                    }
                }
            }
        }
        content.addView(check)
        gap(content, 12)
        content.addView(settingRow(R.drawable.settings_view_list, "История проверок", "Последние 20 результатов", true, ::showCheckHistory))
        gap(content, 8)
        content.addView(settingRow(R.drawable.settings_description, "Журнал подключения", "События и ошибки", true, ::showLog))
        gap(content, 8)
        content.addView(settingRow(R.drawable.native_more, "Поделиться отчётом", "Состояние и результат проверки", true) {
            refreshDiagnostics?.invoke()
            val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
            val summary = listOf("VetrOFF Client $version · Android ${Build.VERSION.RELEASE}",
                "VPN · ${vpn.text}", "Оценка сети Android · ${network.text}", "Протокол · $protocol",
                "Маршрутизация · $routingSummary", "TUN · ${applied.text}", "Интернет через ядро · ${activeInternet.text}",
                "Проверка профиля · ${probe.text}").joinToString("\n")
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, summary), null))
        })
        refreshDiagnostics = {
            network.text = ConnectionDiagnostics.network(this)
            applied.text = TunnelClient.appliedParameters ?: tr("Нет активного туннеля", "No active tunnel")
            vetroffLive?.text = TunnelClient.vetroffStatusJson?.takeIf { it.isNotBlank() && it != "{}" }
                ?: tr("Нет данных активной сессии", "No active session snapshot")
            val session = TunnelClient.readySession
            val isVetroff = profile?.protocol == Protocol.VETROFF
            activeInternet.text = when {
                session == null -> "Подключите VPN, чтобы проверить Интернет."
                isVetroff -> "Для VetroffProxy доступна проверка сервера ниже."
                else -> ConnectionDiagnostics.internet(internetResult.takeIf { session == internetSession })
            }
            checkInternet.text = "Проверить интернет через VPN"
            checkInternet.visibility = if (isVetroff) View.GONE else View.VISIBLE
            checkInternet.isEnabled = session != null && profile != null && !checkingInternet
            val result = profile?.let { serverProbes.results[it] }
            probe.text = if (profile == null) "Выберите профиль" else ConnectionDiagnostics.probe(result)
            check.text = if (serverProbes.isTesting) "Остановить проверку" else "Проверить сервер"
            check.isEnabled = serverProbes.isTesting || (profile != null && !busy)
        }
        refreshDiagnostics?.invoke()
    }

    private fun checkHistory(): List<ConnectionCheckHistory.Entry> =
        ConnectionCheckHistory.decode(diagnosticHistory.getString("entries", "[]").orEmpty())

    private fun recordCheck(protocol: Protocol, scope: Scope, outcome: Outcome, millis: Long? = null) {
        val entry = ConnectionCheckHistory.Entry(System.currentTimeMillis(), protocol, scope, outcome, millis)
        diagnosticHistory.edit().putString("entries", ConnectionCheckHistory.encode(listOf(entry) + checkHistory())).apply()
    }

    private fun showCheckHistory() {
        val history = checkHistory()
        val message = history.joinToString("\n\n") { entry ->
            val date = DateFormat.format("dd.MM.yyyy HH:mm:ss", entry.timestamp)
            val scope = if (entry.scope == Scope.ACTIVE) "Текущий сеанс" else "Тест профиля"
            val result = when (entry.outcome) {
                Outcome.SUCCESS -> "HTTPS 204 · ${entry.millis} мс"
                Outcome.FAILED -> "HTTPS-проверка не прошла"
                Outcome.UNAVAILABLE -> "Результат недоступен"
            }
            "$date · $scope\n${entry.protocol.label} · $result"
        }
        AlertDialog.Builder(this).setTitle("История проверок")
            .setMessage(message.ifEmpty { "Завершённых проверок пока нет." })
            .setPositiveButton("Закрыть", null)
            .apply {
                if (history.isNotEmpty()) setNeutralButton("Очистить") { _, _ ->
                    confirm("Очистить историю проверок?", "Все сохранённые результаты будут удалены.") {
                        diagnosticHistory.edit().remove("entries").apply()
                    }
                }
            }.show()
    }

    private fun diagnosticCard(content: LinearLayout, title: String, description: String): TextView {
        val value = label(description, 15, palette.text)
        content.addView(column().apply {
            background = shape(palette.surface, 20)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            addView(label(title, 13, palette.muted, true))
            gap(this, 4)
            addView(value)
        })
        gap(content, 8)
        return value
    }

    private fun showLog() {
        logParent = page
        open(Page.LOGS)
    }

    private fun logActions(header: LinearLayout) {
        val paused = frozenLog != null
        header.addView(iconAction(if (paused) R.drawable.native_log_play else R.drawable.native_log_pause,
            if (paused) "Продолжить обновление" else "Приостановить обновление", {
                frozenLog = if (paused) null else TunnelClient.logs(this)
                render()
            }), fixed(42, 48))
        header.addView(iconAction(R.drawable.native_log_clear, "Очистить журнал", {
            confirm("Очистить журнал?", "Записи текущего сеанса будут удалены.", "Очистить") {
                TunnelClient.clearLogs(this)
                if (frozenLog != null) frozenLog = emptyList()
                refreshLog()
            }
        }), fixed(42, 48))
        header.addView(iconAction(R.drawable.native_more, "Действия с журналом", {
            val text = matchingLog().joinToString("\n") { it.text() }
            if (text.isEmpty()) toast("Нет записей для отправки.")
            else AlertDialog.Builder(this).setTitle("Журнал")
                .setItems(arrayOf("Отправить", "Сохранить в файл")) { _, choice ->
                    if (choice == 0) startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, text), null))
                    else {
                        pendingLogExport = diagnosticLogHeader() + text + "\n"
                        val stamp = DateFormat.format("yyyyMMdd-HHmmss", System.currentTimeMillis())
                        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("text/plain").putExtra(Intent.EXTRA_TITLE, "VetrOFF-log-$stamp.txt")
                        try {
                            startActivityForResult(intent, EXPORT_LOG_DOCUMENT)
                        } catch (_: ActivityNotFoundException) {
                            pendingLogExport = null
                            toast("Android не нашёл приложение для выбора файла.")
                        }
                    }
                }.setNegativeButton("Отмена", null).show()
        }), fixed(42, 48))
    }

    /** Header for exported logs. It never includes links, passwords or subscription tokens. */
    private fun diagnosticLogHeader(): String {
        val info = packageManager.getPackageInfo(packageName, 0)
        val state = profiles.read()
        val active = state.entries.firstOrNull { it.id == TunnelClient.activeProfileId } ?: state.selected
        return buildString {
            appendLine("VetrOFF Client ${info.versionName} (${info.longVersionCode})")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.SUPPORTED_ABIS.firstOrNull().orEmpty()}")
            appendLine("VPN: ${statusText(TunnelClient.status)} · протокол: ${active?.protocol?.label ?: "—"}")
            appendLine("Маршрутизация: ${profiles.appRouting().mode.title}")
            TunnelClient.appliedParameters?.let { appendLine(it) }
            appendLine("---")
        }
    }

    private fun exportLog(uri: Uri?) {
        val text = pendingLogExport
        pendingLogExport = null
        if (uri == null || text == null) return
        runDocumentTask({
            contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                ?: throw IOException("Could not write log")
        }) {
            toast(if (it.isSuccess) "Журнал сохранён." else "Не удалось сохранить журнал.")
        }
    }

    private fun showLogContent() {
        val content = column().apply { setPadding(dp(20), dp(8), dp(20), dp(16)) }
        val search = field(content, tr("Поиск в журнале", "Search logs"), logSearch)
        val filtersRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val sourceFilter = Spinner(this).apply {
            contentDescription = tr("Источник журнала", "Log source")
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_item,
                listOf(tr("Все источники", "All sources")) + TunnelLog.Source.entries.map { it.title })
                .apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
            setSelection(logSource?.ordinal?.plus(1) ?: 0)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, selected: View?, index: Int, id: Long) {
                    logSource = TunnelLog.Source.entries.getOrNull(index - 1)
                    refreshLog()
                }
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        }
        val levelFilter = Spinner(this).apply {
            contentDescription = tr("Уровень журнала", "Log level")
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_item,
                listOf(tr("Все уровни", "All levels")) + TunnelLog.Level.entries.map { it.title })
                .apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
            setSelection(logLevel?.ordinal?.plus(1) ?: 0)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, selected: View?, index: Int, id: Long) {
                    logLevel = TunnelLog.Level.entries.getOrNull(index - 1)
                    refreshLog()
                }
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        }
        filtersRow.addView(sourceFilter, LinearLayout.LayoutParams(0, dp(48), 1f))
        filtersRow.addView(levelFilter, LinearLayout.LayoutParams(0, dp(48), 1f))
        content.addView(filtersRow)
        val rows = column()
        logRows = rows
        content.addView(ScrollView(this).apply { addView(rows) }, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        search.observeText { logSearch = it; refreshLog() }
        refreshLog()
    }

    private fun matchingLog(): List<TunnelLog.Entry> = (frozenLog ?: TunnelClient.logs(this)).filter {
        (logLevel == null || logLevel == it.level) &&
            (logSource == null || logSource == it.source) &&
            it.text().contains(logSearch.trim(), ignoreCase = true)
    }

    private fun refreshLog() {
        val rows = logRows ?: return
        val entries = matchingLog()
        if (entries == renderedLog) return
        renderedLog = entries
        rows.removeAllViews()
        if (entries.isEmpty()) rows.addView(label(tr("Нет записей", "No entries"), 14, palette.muted))
        for (entry in entries) {
            rows.addView(column().apply {
                background = surfaceDrawable(palette, 14)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                val color = when (entry.level) {
                    TunnelLog.Level.ERROR -> palette.error
                    TunnelLog.Level.WARN -> palette.warning
                    TunnelLog.Level.DEBUG -> palette.muted
                    TunnelLog.Level.INFO -> palette.accent
                }
                addView(label("${entry.time}  ·  [${entry.source.title}]  ·  ${entry.level.title}", 12, color, true))
                addView(label(entry.message, 14, palette.text).apply { setTextIsSelectable(true) })
            })
            gap(rows, 6)
        }
    }

    private fun showAbout(content: LinearLayout) {
        val info = packageManager.getPackageInfo(packageName, 0)
        val version = "Версия ${info.versionName} (${info.longVersionCode})"
        content.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(this@MainActivity).apply { setImageResource(R.drawable.vetroff_app_logo) },
                fixed(64, 64).apply { marginEnd = dp(16) })
            addView(column().apply {
                addView(label("VetrOFF Client", 22, palette.text, true))
                addView(label(version, 14, palette.muted))
                addView(label(packageName, 13, palette.muted))
            })
        })
        gap(content, 16)
        content.addView(settingRow(R.drawable.native_clipboard, "Скопировать сведения", "Версия, пакет и Android", true) {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("VetrOFF Client",
                "VetrOFF Client\n$version\n$packageName\nAndroid ${Build.VERSION.RELEASE}"))
            if (Build.VERSION.SDK_INT <= 32) toast("Сведения скопированы.")
        })
        gap(content, 8)
        content.addView(settingRow(R.drawable.settings_description, "Исходный код клиента", "SawaMEN/VetrOFF-Client", true) {
            openProjectLink("https://github.com/SawaMEN/VetrOFF-Client")
        })
        gap(content, 8)
        content.addView(settingRow(R.drawable.settings_layers, "Форк VetrOFF", "SawaMEN/hiddify-app", true) {
            openProjectLink("https://github.com/SawaMEN/hiddify-app")
        })
        gap(content, 16)
        section(content, tr("Обновления", "Updates"))
        val channel = selectedReleaseChannel()
        content.addView(settingRow(R.drawable.home_tune, tr("Канал релизов", "Release channel"),
            if (channel == ReleaseChannel.PRERELEASE) tr("Включая предварительные", "Including pre-releases")
            else tr("Только стабильные", "Stable releases only"), true) {
            AlertDialog.Builder(this).setTitle(tr("Канал релизов", "Release channel"))
                .setSingleChoiceItems(arrayOf(tr("Только стабильные", "Stable only"),
                    tr("Включая предварительные", "Including pre-releases")), channel.ordinal) { dialog, idx ->
                    display.edit().putString("releaseChannel", ReleaseChannel.entries[idx].name).apply()
                    updateResult = null
                    dialog.dismiss()
                    render()
                }.setNegativeButton(tr("Отмена", "Cancel"), null).show()
        })
        gap(content, 8)
        val installed = info.versionName.orEmpty()
        val updateText = when (val result = updateResult) {
            null -> if (checkingUpdate) tr("Проверка…", "Checking…") else "GitHub Releases"
            is AppUpdates.Result.Available -> tr("Доступна версия ", "Available: ") + result.release.version +
                if (result.release.prerelease) " (pre)" else ""
            AppUpdates.Result.UpToDate -> tr("Установлена последняя версия", "Up to date")
            AppUpdates.Result.NoReleases -> tr("Опубликованных релизов пока нет", "No published releases yet")
            AppUpdates.Result.Failed -> tr("Не удалось проверить обновления", "Update check failed")
        }
        content.addView(settingRow(R.drawable.native_arrow_down, tr("Проверить обновления", "Check for updates"), updateText, !checkingUpdate) {
            when (val result = updateResult) {
                is AppUpdates.Result.Available -> openProjectLink(result.release.page)
                else -> checkForUpdates(installed)
            }
        })
        gap(content, 8)
        content.addView(label("Клиент только открывает страницу релиза. APK устанавливается вручную; обновление поверх возможно только с той же подписью.", 13, palette.muted))
        gap(content, 16)
        section(content, "Компоненты")
        val cores = AppUpdates.bundledCores(this)
        content.addView(settingRow(R.drawable.native_flash, "Ядра протоколов",
            if (cores.isEmpty()) "Сведения недоступны" else cores.joinToString(" · ") { it.first }, cores.isNotEmpty()) {
            AlertDialog.Builder(this).setTitle("Ядра протоколов")
                .setMessage(cores.joinToString("\n\n") { "${it.first}\n${it.second}" } +
                    "\n\nВерсии и SHA-256 официальных релизов закреплены при сборке.")
                .setPositiveButton("Закрыть", null).show()
        })
        gap(content, 8)
        val licenses = AppUpdates.licenses(this)
        content.addView(settingRow(R.drawable.settings_description, "Лицензии", "${licenses.size} компонентов", licenses.isNotEmpty()) {
            AlertDialog.Builder(this).setTitle("Лицензии")
                .setItems(licenses.map { it.removeSuffix(".txt") }.toTypedArray()) { _, index ->
                    showLicense(licenses[index])
                }.setNegativeButton("Закрыть", null).show()
        })
    }

    private fun checkForUpdates(installed: String) {
        if (checkingUpdate) return
        checkingUpdate = true
        updateResult = null
        val channel = selectedReleaseChannel()
        render()
        internetWorker.execute {
            val result = AppUpdates.check(installed, channel)
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                checkingUpdate = false
                updateResult = result
                if (page == Page.ABOUT) render()
            }
        }
    }

    private fun showLicense(name: String) {
        val text = AppUpdates.license(this, name) ?: run {
            toast("Не удалось открыть лицензию.")
            return
        }
        val body = label(text, 12, palette.text).apply {
            setTextIsSelectable(true)
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        AlertDialog.Builder(this).setTitle(name.removeSuffix(".txt"))
            .setView(ScrollView(this).apply { addView(body) })
            .setPositiveButton("Закрыть", null).show()
    }

    private fun openProjectLink(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            toast("Android не нашёл приложение для открытия ссылки.")
        }
    }

    private fun update(change: (Profiles) -> Profiles) {
        try {
            profiles.update(change)
            SubscriptionUpdates.reconcile(this)
            render()
        } catch (_: JSONException) {
            toast("Не удалось сохранить профили.")
        }
    }

    private fun confirm(title: String, message: String, positive: String = "Удалить", apply: () -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message).setNegativeButton("Отмена", null)
            .setPositiveButton(positive) { _, _ -> apply() }.show()
    }

    private fun formDialog(title: String, form: View, positive: String, submit: () -> Boolean): AlertDialog =
        AlertDialog.Builder(this).setTitle(title).setView(form).setNegativeButton("Отмена", null)
            .setPositiveButton(positive, null).create().apply {
                setOnShowListener {
                    getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { if (submit()) dismiss() }
                }
            }

    private fun form() = column().apply { setPadding(dp(20), 0, dp(20), 0) }

    private fun field(form: LinearLayout, prompt: String, value: String, secret: Boolean = false,
                      multiline: Boolean = false) = EditText(this).apply {
        hint = prompt
        setSingleLine(!multiline)
        if (secret) {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or (if (multiline) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
            transformationMethod = PasswordTransformationMethod.getInstance()
        }
        if (multiline) maxLines = 5
        setText(value)
        form.addView(this)
    }

    private fun row(title: String, description: String, enabled: Boolean, click: () -> Unit) = column().apply {
        background = shape(palette.surface, 20)
        minimumHeight = dp(66)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        addView(label(title, 17, palette.text, true))
        if (description.isNotEmpty()) addView(label(description, 13, palette.muted))
        setOnClickListener { click() }
        isEnabled = enabled
    }

    private fun settingRow(iconId: Int, title: String, description: String, enabled: Boolean,
                           click: () -> Unit) = uiSettingRow(iconId, title, description, palette, enabled, click)



    private fun section(parent: LinearLayout, title: String) {
        parent.addView(label(title, 16, palette.accent, true))
        gap(parent, 10)
    }

    private fun statusText(status: ConnectionStatus): String = when (status) {
        ConnectionStatus.IDLE -> "Отключено"
        ConnectionStatus.STARTING -> "Подключение…"
        ConnectionStatus.READY -> "Туннель запущен"
        ConnectionStatus.STOPPING -> "Отключение…"
        ConnectionStatus.FAILED -> "VPN отключён из-за ошибки"
    }

    private fun hint(protocol: Protocol): String = when (protocol) {
        Protocol.VETROFF -> "Ссылка vetroff://"
        Protocol.NAIVE -> "Ссылка naive+https:// или naive+quic://"
        Protocol.SUDOKU -> "Ссылка sudoku://"
        Protocol.HYSTERIA -> "Ссылка hysteria2:// или hy2://"
        Protocol.MIERU -> "Конфигурация клиента JSON"
    }

    private fun clipboard(): String? {
        val manager = getSystemService(ClipboardManager::class.java)
        if (manager.primaryClipDescription?.hasMimeType("text/*") != true) return null
        val clip = manager.primaryClip ?: return null
        return if (clip.itemCount == 0) null else clip.getItemAt(0).text?.toString()
    }

    private fun stateDescriptionCompat(view: View, description: CharSequence) {
        if (Build.VERSION.SDK_INT >= 30) view.stateDescription = description
    }

    private fun iconAction(resourceId: Int, description: String, click: () -> Unit, tonal: Boolean = false) =
        icon(resourceId, if (tonal) palette.accent else palette.text).apply {
            contentDescription = description
            setPadding(dp(12), dp(12), dp(12), dp(12))
            if (tonal) background = shape(palette.indicator, 24)
            setOnClickListener { click() }
            isFocusable = true
        }

    private fun icon(resourceId: Int, color: Int) = ImageView(this).apply {
        setImageResource(resourceId)
        setColorFilter(color)
        scaleType = ImageView.ScaleType.FIT_CENTER
    }

    private fun button(title: String, enabled: Boolean, click: () -> Unit) = Button(this).apply {
        text = title
        isAllCaps = false
        isEnabled = enabled
        setTextColor(palette.accent)
        setOnClickListener { click() }
    }

    private fun label(value: String, size: Int, color: Int, bold: Boolean = false) =
        uiLabel(value, size, color, bold)

    private fun TextView.centered() = apply { gravity = Gravity.CENTER }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun shape(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun fixed(width: Int, height: Int) = LinearLayout.LayoutParams(dp(width), dp(height))

    private fun gap(parent: LinearLayout, height: Int) =
        parent.addView(View(this), LinearLayout.LayoutParams(1, dp(height)))

    private fun dp(value: Int) = px(value)

    private fun toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_SHORT).show()

    private companion object {
        const val VPN_PERMISSION = 100
        const val PROFILE_DOCUMENT = 101
        const val SCAN_QR = 102
        const val EXPORT_BACKUP_DOCUMENT = 103
        const val RESTORE_BACKUP_DOCUMENT = 104
        const val EXPORT_CONFIG_DOCUMENT = 105
        const val EXPORT_ROUTING_DOCUMENT = 106
        const val RESTORE_ROUTING_DOCUMENT = 107
        const val EXPORT_LOG_DOCUMENT = 108
        const val EXPORT_SETTINGS_DOCUMENT = 109
        const val IMPORT_SETTINGS_DOCUMENT = 110
        val themeLabels = arrayOf("Системная", "Светлая", "Тёмная", "Чёрная (AMOLED)")
    }
}
