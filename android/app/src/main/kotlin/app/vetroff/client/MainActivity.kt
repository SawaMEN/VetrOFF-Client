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
import app.vetroff.client.core.ConnectionCheckHistory
import app.vetroff.client.core.ConnectionCheckHistory.Outcome
import app.vetroff.client.core.ConnectionCheckHistory.Scope
import app.vetroff.client.core.ConnectionStatus
import app.vetroff.client.core.Profile
import app.vetroff.client.core.ProfileBackup
import app.vetroff.client.core.ProfileTransfer
import app.vetroff.client.core.Profiles
import app.vetroff.client.core.Protocol
import app.vetroff.client.core.ServerOrder
import app.vetroff.client.core.ServerProbeResult
import app.vetroff.client.core.Subscription
import app.vetroff.client.core.SubscriptionImport
import app.vetroff.client.core.SubscriptionInterval
import org.json.JSONException
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private enum class Page(val title: String, val icon: Int) {
        HOME("Главная", R.drawable.native_power),
        PRIVACY("Приватность", R.drawable.native_shield),
        SETTINGS("Настройки", R.drawable.native_settings),
        PROFILES("Профили", R.drawable.settings_view_list),
        PROFILE_DETAILS("Сведения о профиле", R.drawable.native_info),
        SERVERS("Серверы", R.drawable.native_flash),
        APPS("Приложения", R.drawable.settings_layers),
        LOGS("Журнал подключения", R.drawable.settings_description),
        ABOUT("О приложении", R.drawable.settings_info),
        DIAGNOSTICS("Диагностика", R.drawable.home_health),
        GENERAL("Общие настройки", R.drawable.native_settings),
        TUNNEL("Туннель", R.drawable.settings_layers),
        DNS("DNS", R.drawable.settings_dns),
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
    private var logParent = Page.HOME
    private var diagnosticsParent = Page.HOME
    private var profilesParent = Page.HOME
    private var profileSearch = ""
    private var quickSettingsDestination: Page? = null
    private var detailsProfileId: String? = null
    private var detailsParent = Page.PROFILES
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
    private var pendingServerSwitch: String? = null
    private val probeDelegate = lazy {
        ServerProbeController(this) {
            serversContent?.refresh()
            refreshDiagnostics?.invoke()
            refreshProfileDetails?.invoke()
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
            trafficPanel?.bind(TunnelClient.traffic.takeIf { TunnelClient.status == ConnectionStatus.READY })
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
        palette = when {
            theme == 3 -> Palette.BLACK
            dark -> Palette.DARK
            else -> Palette.LIGHT
        }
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
            Page.APPS -> open(Page.PRIVACY)
            Page.LOGS -> open(logParent)
            Page.ABOUT, Page.GENERAL, Page.TUNNEL, Page.DNS -> open(Page.SETTINGS)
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
        val heading = if (page == Page.HOME) "VetrOFF Client" else page.title
        header.addView(label(heading, 20, palette.text, true).apply { gravity = Gravity.CENTER_VERTICAL },
            LinearLayout.LayoutParams(0, dp(54), 1f))
        if (page == Page.HOME) {
            header.addView(iconAction(R.drawable.home_health, "Диагностика", ::openDiagnostics), fixed(48, 48))
        }
        if (page == Page.SERVERS) {
            header.addView(iconAction(R.drawable.native_outbound_sort, "Сортировка", ::serverSortDialog), fixed(48, 48))
        }
        if (page == Page.HOME || page == Page.PROFILES) {
            header.addView(iconAction(R.drawable.home_add, "Добавить профиль", ::addMenu, tonal = true).apply { isEnabled = editable }, fixed(48, 48))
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
                !busy && !loadingSubscription && !readingDocument, palette.surface, palette.accent,
                palette.text, palette.muted, palette.outline, palette.error, serverProbes,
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
            Page.PRIVACY -> {
                section(content, "Защита соединения")
                val protection = when {
                    TunnelClient.lockdown -> "Блокировка без VPN включена"
                    TunnelClient.alwaysOn -> "Постоянный VPN · без блокировки"
                    else -> "Проверить и настроить в Android"
                }
                content.addView(settingRow(R.drawable.native_shield, "Блокировка трафика без VPN", protection, true, ::vpnSystemSettings))
                gap(content, 8)
                content.addView(label("Android управляет блокировкой. Без неё трафик может идти напрямую при разрыве туннеля.", 13, palette.muted))
                gap(content, 16)
                section(content, "Маршрутизация")
                val routing = profiles.appRouting()
                content.addView(settingRow(R.drawable.settings_layers, "Приложения",
                    if (routing.mode == AppRoutingMode.ALL) routing.mode.title else "${routing.mode.title} · ${routing.selection.size}",
                    true) { open(Page.APPS) })
                gap(content, 8)
                val routeCount = TunnelSettingsStore(this).excludedRoutes().size
                content.addView(settingRow(R.drawable.settings_layers, "IP-исключения",
                    if (Build.VERSION.SDK_INT < 33) "Требуется Android 13+" else
                        if (routeCount == 0) "Выключены" else "$routeCount подсетей вне VPN",
                    editable && Build.VERSION.SDK_INT >= 33, ::routeExclusionsDialog))
                gap(content, 8)
                val dnsRules = TunnelSettingsStore(this).dnsFilterRules()
                content.addView(settingRow(R.drawable.settings_dns, "Фильтр UDP DNS (эксперимент)",
                    if (dnsRules.isBlank()) "Выключен" else "${dnsRules.lines().size} доменных правил · 3 протокола",
                    editable, ::dnsFilterDialog))
                gap(content, 8)
                content.addView(settingRow(R.drawable.native_file, "Перенос правил приложений",
                    "Через VPN: ${routing.included.size} · Вне VPN: ${routing.excluded.size}",
                    !readingDocument) { routingBackupMenu(editable) })
            }
            Page.SETTINGS -> {
                val sections = listOf(Page.PROFILES, Page.GENERAL, Page.TUNNEL, Page.DNS, Page.LOGS, Page.ABOUT)
                for (destination in sections) {
                    content.addView(settingRow(destination.icon, destination.title, "", true) {
                        if (destination == Page.LOGS) showLog() else open(destination)
                    })
                    gap(content, 8)
                }
                content.addView(settingRow(R.drawable.native_file, "Резервная копия", "Профили и подписки", editable, ::backupMenu))
            }
        }
        if (page in listOf(Page.HOME, Page.PRIVACY, Page.SETTINGS)) root.addView(navigation())
        scheduleDisplayUpdate()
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
            background = shape(palette.surface, 22)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            addView(column().apply {
                addView(label(selected?.name ?: "Профили", 17, palette.text, true))
                selected?.let { addView(label(it.protocol.label, 14, palette.muted)) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(icon(R.drawable.native_chevron, palette.muted), fixed(24, 24))
            setOnClickListener { open(Page.PROFILES) }
            isFocusable = true
        })
        gap(content, 36)
        val ready = status == ConnectionStatus.READY
        val starting = launching || status == ConnectionStatus.STARTING
        val canStop = pendingServerSwitch == null && (ready || starting)
        val actionName = when {
            TunnelClient.alwaysOn && (ready || starting) -> "Настройки VPN"
            starting -> "Отменить"
            status == ConnectionStatus.STOPPING -> "Отключение…"
            ready -> "Отключить"
            else -> "Подключить"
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
            setOnClickListener {
                if (canStop) requestStop()
                else selected?.let { requestVpn(it.id) }
            }
        }
        val available = (resources.configuration.screenWidthDp - 88).coerceAtLeast(100)
        val powerSize = (176 * resources.configuration.fontScale.coerceIn(1f, 1.6f)).roundToInt().coerceAtMost(available)
        content.addView(power, fixed(powerSize, powerSize).apply { gravity = Gravity.CENTER_HORIZONTAL })
        gap(content, 16)
        content.addView(label(statusText(status), 15,
            if (status == ConnectionStatus.FAILED) palette.error else palette.muted).centered())
        gap(content, 8)
        val health = when (status) {
            ConnectionStatus.READY -> "Проверка соединения"
            ConnectionStatus.IDLE -> "VPN остановлен"
            else -> "Диагностика"
        }
        content.addView(button(health, true, ::openDiagnostics))
        gap(content, 12)
        if (selected != null) {
            val result = serverProbes.results[selected]
            val delay = if (result is ServerProbeResult.Success) " · ${result.millis} мс" else ""
            content.addView(settingRow(R.drawable.native_flash, "Серверы", selected.name + delay, true) { open(Page.SERVERS) })
            gap(content, 12)
        }
        TrafficPanel(this, palette.accent, palette.surface, palette.text, palette.muted, palette.outline).also {
            trafficPanel = it
            it.bind(TunnelClient.traffic.takeIf { ready })
            content.addView(it)
        }
        gap(content, 16)
        content.addView(settingRow(R.drawable.home_tune, "Быстрые настройки", "", true, ::quickSettings))
    }

    private fun quickSettings() {
        val dialog = Dialog(this)
        val panel = form().apply {
            setPadding(dp(16), dp(16), dp(16), dp(20))
            addView(label("Быстрые настройки", 20, palette.text, true))
            gap(this, 12)
        }
        val settings = TunnelSettingsStore(this).read()
        fun shortcut(destination: Page, description: String) {
            panel.addView(settingRow(destination.icon, destination.title, description, true) {
                dialog.dismiss()
                quickSettingsDestination = destination
                open(destination)
            })
            gap(panel, 8)
        }
        shortcut(Page.TUNNEL, "MTU · ${settings.mtu}")
        val active = profiles.read().let { state ->
            state.entries.firstOrNull { it.id == TunnelClient.activeProfileId } ?: state.selected
        }
        shortcut(Page.DNS, if (active?.protocol == Protocol.NAIVE) "Встроенный DNS NaiveProxy" else active?.dns4Override ?: settings.dns4)
        shortcut(Page.APPS, profiles.appRouting().mode.title)
        shortcut(Page.GENERAL, themeLabels[selectedTheme()])
        panel.addView(button("Закрыть", true, dialog::dismiss))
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
        diagnosticCard(content, "Профиль", profile.name)
        diagnosticCard(content, "Протокол", profile.protocol.label)
        diagnosticCard(content, "Состояние", profileState)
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
            val summary = "SNI: ${profile.tlsSni ?: "Из ссылки"}\nОтпечаток: ${if (profile.tlsPin == null) "Из ссылки" else "Задан"}"
            content.addView(settingRow(R.drawable.native_shield, "TLS профиля", summary,
                editable && !profile.removedFromSubscription) { profileTlsDialog(profile) })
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

    private fun navigation(): View = LinearLayout(this).apply {
        background = shape(palette.surface, 28)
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
                addView(label(destination.title, 12, color, isSelected).centered())
                setOnClickListener { open(destination) }
                contentDescription = destination.title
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
        val form = form()
        val name = field(form, "Название", profile?.name.orEmpty())
        val protocols = Protocol.entries
        val selector = Spinner(this).apply {
            contentDescription = "Протокол"
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_item, protocols.map { it.label })
                .apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
            setSelection(profile?.protocol?.ordinal ?: 0)
        }
        form.addView(selector)
        val link = field(form, "Ссылка или конфигурация", profile?.link.orEmpty(), secret = true, multiline = true)
        selector.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>, view: View?, position: Int, id: Long) {
                link.hint = hint(protocols[position])
                link.error = null
            }
            override fun onNothingSelected(parent: AdapterView<*>) = Unit
        }
        form.addView(button("Вставить из буфера", true) { clipboard()?.let(link::setText) })
        val dialog = formDialog(if (profile == null) "Добавить профиль" else "Изменить профиль", form, "Сохранить") {
            val protocol = protocols[selector.selectedItemPosition]
            val address = link.text.toString().trim()
            if (!protocol.accepts(address)) {
                link.error = hint(protocol)
                false
            } else {
                val title = name.text.toString().trim().ifEmpty { protocol.label }
                if (profile != null && (TunnelClient.status.isActive || launching ||
                        profile !in profiles.read().entries)) {
                    name.error = "Профиль изменился или VPN уже запущен."
                    false
                } else {
                    update {
                        if (profile == null) it.save(null, title, protocol, address)
                        else it.editManualProfile(profile, title, protocol, address)
                    }
                    true
                }
            }
        }
        dialog.show()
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

    private fun themeDialog() {
        AlertDialog.Builder(this).setTitle("Оформление")
            .setSingleChoiceItems(themeLabels, selectedTheme()) { dialog, selected ->
                display.edit().putInt("theme", selected).apply()
                dialog.dismiss()
                recreate()
            }.setNegativeButton("Отмена", null).show()
    }

    private fun showGeneralSettings(content: LinearLayout) {
        content.addView(settingRow(R.drawable.native_settings, "Оформление", themeLabels[selectedTheme()], true, ::themeDialog))
        gap(content, 8)
        content.addView(settingRow(R.drawable.native_settings, "Уменьшение движения",
            if (display.getBoolean("reduceMotion", false)) "Включено · статичная заставка" else "По настройкам Android",
            true) {
            val current = display.getBoolean("reduceMotion", false)
            AlertDialog.Builder(this).setTitle("Уменьшение движения")
                .setSingleChoiceItems(arrayOf("По настройкам Android", "Без анимации заставки"), if (current) 1 else 0) { dialog, selected ->
                    display.edit().putBoolean("reduceMotion", selected == 1).apply()
                    dialog.dismiss()
                    render()
                }.setNegativeButton("Отмена", null).show()
        })
        gap(content, 8)
        content.addView(settingRow(R.drawable.native_arrow_down, "Автообновление подписок",
            if (SubscriptionUpdates.enabled(this)) "Включено · по интервалам подписок" else "Выключено",
            true, ::subscriptionUpdatesDialog))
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
            content.addView(settingRow(R.drawable.native_power, "Восстановление VPN",
                if (settings.autoRecover) "Включено · до 4 попыток" else "Выключено", editable) {
                AlertDialog.Builder(this).setTitle("Восстановление VPN")
                    .setMessage("После обрыва ядра или возврата сети клиент может пересоздать туннель. Пока туннель закрыт, трафик может идти вне VPN. Это не блокировка трафика.")
                    .setPositiveButton(if (settings.autoRecover) "Выключить" else "Включить") { _, _ ->
                        store.save(settings.copy(autoRecover = !settings.autoRecover))
                        render()
                    }.setNegativeButton("Отмена", null).show()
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
        val applied = diagnosticCard(content, "Параметры запущенного TUN", TunnelClient.appliedParameters ?: "Нет активного туннеля")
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
            applied.text = TunnelClient.appliedParameters ?: "Нет активного туннеля"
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
        header.addView(iconAction(R.drawable.native_more, "Поделиться журналом", {
            val text = matchingLog().joinToString("\n") { it.text() }
            if (text.isEmpty()) toast("Нет записей для отправки.")
            else startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, text), null))
        }), fixed(42, 48))
    }

    private fun showLogContent() {
        val content = column().apply { setPadding(dp(20), dp(8), dp(20), dp(16)) }
        val search = field(content, "Поиск в журнале", logSearch)
        val filter = Spinner(this).apply {
            contentDescription = "Уровень журнала"
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_item,
                listOf("Все уровни") + TunnelLog.Level.entries.map { it.title })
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
        content.addView(filter, LinearLayout.LayoutParams(-1, dp(48)))
        val rows = column()
        logRows = rows
        content.addView(ScrollView(this).apply { addView(rows) }, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        search.observeText { logSearch = it; refreshLog() }
        refreshLog()
    }

    private fun matchingLog(): List<TunnelLog.Entry> = (frozenLog ?: TunnelClient.logs(this)).filter {
        (logLevel == null || logLevel == it.level) && it.text().contains(logSearch.trim(), ignoreCase = true)
    }

    private fun refreshLog() {
        val rows = logRows ?: return
        val entries = matchingLog()
        if (entries == renderedLog) return
        renderedLog = entries
        rows.removeAllViews()
        if (entries.isEmpty()) rows.addView(label("Нет записей", 14, palette.muted))
        for (entry in entries) {
            rows.addView(column().apply {
                background = shape(palette.surface, 12)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                val color = if (entry.level == TunnelLog.Level.ERROR) palette.error else palette.accent
                addView(label("${entry.time}  ·  ${entry.level.title}", 12, color, true))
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
                           click: () -> Unit) = LinearLayout(this).apply {
        background = shape(palette.surface, 20)
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(66)
        setPadding(dp(16), dp(10), dp(14), dp(10))
        addView(icon(iconId, palette.accent), fixed(24, 24).apply { marginEnd = dp(14) })
        addView(column().apply {
            addView(label(title, 16, palette.text, true))
            addView(label(description, 13, palette.muted))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(icon(R.drawable.native_chevron, palette.muted), fixed(22, 22))
        setOnClickListener { click() }
        isEnabled = enabled
        alpha = if (enabled) 1f else .55f
    }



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
        val themeLabels = arrayOf("Системная", "Светлая", "Тёмная", "Чёрная (AMOLED)")
    }
}
