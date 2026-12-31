package app.vetroff.client.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.vetroff.client.AppLocale
import app.vetroff.client.R

internal const val PAGE_HOME = "home"
internal const val PAGE_PRIVACY = "privacy"
internal const val PAGE_SETTINGS = "settings"
internal const val PAGE_PROFILES = "profiles"
internal const val PAGE_PROFILE_DETAILS = "profile_details"
internal const val PAGE_PER_APP = "per_app"
internal const val PAGE_REGIONAL_APPS = "regional_apps"
internal const val PAGE_GENERAL = "general"
internal const val PAGE_TUNNEL = "tunnel"
internal const val PAGE_DNS = "dns"
internal const val PAGE_INBOUND = "inbound"
internal const val PAGE_WIFI_GUIDE = "wifi_guide"
internal const val PAGE_CHAIN = "chain"
internal const val PAGE_DIAGNOSTICS = "diagnostics"
internal const val PAGE_LOGS = "logs"
internal const val PAGE_ABOUT = "about"

@Composable
internal fun VetroffApp(
    state: VetroffUiState,
    actions: VetroffActions,
    initialPage: String = PAGE_HOME,
    openServersInitially: Boolean = false,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    var page by rememberSaveable { mutableStateOf(initialPage) }
    var trail by rememberSaveable { mutableStateOf("") }
    var navDirection by rememberSaveable { mutableIntStateOf(0) }
    val privacyScroll = rememberScrollState()
    var editMode by rememberSaveable { mutableStateOf(state.appRouting.mode) }
    var privacyExpanded by rememberSaveable { mutableStateOf("") }
    var detailsProfileId by rememberSaveable { mutableStateOf<String?>(null) }

    var addProfileOpen by rememberSaveable { mutableStateOf(false) }
    var profilesSheetOpen by rememberSaveable { mutableStateOf(false) }
    var serversSheetOpen by rememberSaveable { mutableStateOf(openServersInitially) }
    var connectionOpen by rememberSaveable { mutableStateOf(false) }
    var quickSettingsOpen by rememberSaveable { mutableStateOf(false) }

    fun navigate(destination: String) {
        if (destination == page) return
        val roots = setOf(PAGE_HOME, PAGE_PRIVACY, PAGE_SETTINGS)
        if (destination in roots) {
            navDirection = 0
            trail = ""
            page = destination
        } else {
            navDirection = 1
            trail = if (trail.isEmpty()) page else "$trail,$page"
            page = destination
        }
    }

    fun goBack() {
        val stack = trail.split(',').filter(String::isNotBlank)
        if (stack.isNotEmpty()) {
            navDirection = -1
            page = stack.last()
            trail = stack.dropLast(1).joinToString(",")
        } else if (page != PAGE_HOME) {
            navDirection = -1
            page = PAGE_HOME
        }
    }

    BackHandler(enabled = page != PAGE_HOME) { goBack() }

    val density = LocalDensity.current
    var navBarHeight by androidx.compose.runtime.remember { mutableStateOf(80.dp) }
    val isRootTab = page in setOf(PAGE_HOME, PAGE_PRIVACY, PAGE_SETTINGS)

    Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        NativePageTransition(
            page = page,
            direction = navDirection,
            modifier = Modifier.fillMaxSize(),
        ) { visible ->
            VetroffPageFrame(visible, navBarHeight) {
                when (visible) {
                    PAGE_HOME -> HomeScreen(
                        state = state,
                        actions = actions,
                        onOpenAddProfile = { addProfileOpen = true },
                        onOpenProfilesSheet = { profilesSheetOpen = true },
                        onOpenServersSheet = { serversSheetOpen = true },
                        onOpenQuickSettings = { actions.refreshLanIp(); quickSettingsOpen = true },
                        onOpenDiagnostics = { navigate(PAGE_DIAGNOSTICS) },
                        onOpenConnection = { connectionOpen = true },
                        onOpenAbout = { navigate(PAGE_ABOUT) },
                        onOpenChain = { navigate(PAGE_CHAIN) },
                        onOpenProfileDetails = { p -> detailsProfileId = p.id; navigate(PAGE_PROFILE_DETAILS) },
                    )
                    PAGE_PRIVACY -> PrivacyOverviewScreen(
                        state = state,
                        actions = actions,
                        scrollState = privacyScroll,
                        editApps = { mode -> editMode = mode; navigate(PAGE_PER_APP) },
                        expanded = privacyExpanded.split('|').filter(String::isNotBlank).toSet(),
                        onToggle = { name ->
                            val next = privacyExpanded.split('|').filter(String::isNotBlank).toMutableSet()
                            if (!next.add(name)) next.remove(name)
                            privacyExpanded = next.joinToString("|")
                        },
                        navigate = ::navigate,
                    )
                    PAGE_SETTINGS -> SettingsOverviewScreen(
                        state = state,
                        actions = actions,
                        onNavigate = ::navigate,
                    )
                    PAGE_PROFILES -> ProfilesScreen(
                        state = state,
                        actions = actions,
                        onOpenDetails = { p -> detailsProfileId = p.id; navigate(PAGE_PROFILE_DETAILS) },
                        onOpenAdd = { addProfileOpen = true },
                        onBack = ::goBack,
                    )
                    PAGE_PROFILE_DETAILS -> ProfileDetailsScreen(
                        profileId = detailsProfileId,
                        state = state,
                        actions = actions,
                        onBack = ::goBack,
                    )
                    PAGE_PER_APP -> PerAppScreen(state, actions, ::goBack, editMode)
                    PAGE_REGIONAL_APPS -> RegionalAppsScreen(state, actions, { editMode = state.appRouting.mode; navigate(PAGE_PER_APP) }, ::goBack)
                    PAGE_GENERAL -> GeneralSettingsScreen(state, actions, ::goBack)
                    PAGE_TUNNEL -> TunnelSettingsScreen(state, actions, ::goBack)
                    PAGE_DNS -> DnsSettingsScreen(state, actions, ::goBack)
                    PAGE_INBOUND -> InboundScreen(state, actions, { navigate(PAGE_WIFI_GUIDE) }, ::goBack)
                    PAGE_WIFI_GUIDE -> WifiGuideScreen(state, actions, ::goBack)
                    PAGE_CHAIN -> ChainScreen(state, actions, ::goBack)
                    PAGE_DIAGNOSTICS -> DiagnosticsScreen(state, actions, { navigate(PAGE_LOGS) }, { connectionOpen = true }, ::goBack)
                    PAGE_LOGS -> LogsScreen(state, actions, { navigate(PAGE_DIAGNOSTICS) }, ::goBack)
                    PAGE_ABOUT -> AboutScreen(state, actions, ::goBack)
                }
            }
        }

        // Floating pill bottom NavigationBar matching hiddify-app 1:1
        AnimatedVisibility(
            visible = isRootTab,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(tween(if (LocalVetroffMotionEnabled.current) 180 else 0)),
            exit = fadeOut(tween(if (LocalVetroffMotionEnabled.current) 80 else 0)),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { navBarHeight = with(density) { it.height.toDp() } }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                NativeSurface(
                    Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                    shape = MaterialTheme.shapes.extraLarge,
                ) {
                    NavigationBar(
                        windowInsets = WindowInsets(0, 0, 0, 0),
                        containerColor = Color.Transparent,
                        tonalElevation = 0.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        val tabs = listOf(
                            Triple(PAGE_HOME, R.drawable.native_power, if (ru) "Главная" else "Home"),
                            Triple(PAGE_PRIVACY, R.drawable.native_shield, if (ru) "Скрытие VPN" else "Hide VPN"),
                            Triple(PAGE_SETTINGS, R.drawable.native_settings, if (ru) "Настройки" else "Settings"),
                        )
                        for ((dest, icon, title) in tabs) {
                            NavigationBarItem(
                                selected = page == dest,
                                onClick = { navigate(dest) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                icon = { Icon(painterResource(icon), contentDescription = title, Modifier.size(26.dp)) },
                                label = { Text(title, maxLines = 2, textAlign = TextAlign.Center) },
                            )
                        }
                    }
                }
            }
        }
    }

    // Modal Bottom Sheets & Dialogs
    if (connectionOpen) {
        ConnectionSheet(state, actions,
            onServers = { connectionOpen = false; serversSheetOpen = true },
            onDiagnostics = { connectionOpen = false; navigate(PAGE_DIAGNOSTICS) },
            onDismiss = { connectionOpen = false },
        )
    }
    if (addProfileOpen) {
        AddProfileSheet(state, actions) { addProfileOpen = false }
    }
    if (profilesSheetOpen) {
        ProfilesSheet(
            state = state,
            actions = actions,
            onOpenDetails = { p -> detailsProfileId = p.id; navigate(PAGE_PROFILE_DETAILS) },
            onOpenAdd = { addProfileOpen = true },
            onDismiss = { profilesSheetOpen = false },
        )
    }
    if (serversSheetOpen) {
        ServersSheet(
            state = state,
            actions = actions,
            onOpenDetails = { p -> detailsProfileId = p.id; navigate(PAGE_PROFILE_DETAILS) },
            onDismiss = { serversSheetOpen = false },
        )
    }
    if (quickSettingsOpen) {
        QuickSettingsSheet(state, actions, ::navigate) { quickSettingsOpen = false }
    }
    state.shareTarget?.let { target ->
        ShareConfigSheet(target, actions, actions::dismissShare)
    }
    state.importPreview?.let { preview ->
        ImportPreviewDialog(preview, actions::confirmImportPreview, actions::dismissImportPreview)
    }
    state.pendingReconnect?.let { choice ->
        val target = if (choice.automatic) (if (ru) "Автовыбор" else "Automatic") else choice.profile.name
        AlertDialog(
            onDismissRequest = actions::dismissReconnectSwitch,
            title = { Text(if (ru) "Переподключиться?" else "Reconnect?") },
            text = {
                Text(
                    if (ru) "VPN ненадолго отключится при переходе на «$target»."
                    else "VPN will briefly disconnect when switching to “$target”."
                )
            },
            confirmButton = {
                NativeTextButton(onClick = actions::confirmReconnectSwitch) {
                    Text(if (ru) "Переподключиться" else "Reconnect")
                }
            },
            dismissButton = {
                NativeTextButton(onClick = actions::dismissReconnectSwitch) { Text(if (ru) "Отмена" else "Cancel") }
            },
        )
    }
}

/** Exact port of hiddify-app's NativePageFrame so edge-to-edge vs inset pages match 1:1. */
@Composable
private fun VetroffPageFrame(page: String, navigationBarHeight: Dp, content: @Composable () -> Unit) {
    val edgeToEdge = page in setOf(
        PAGE_HOME, PAGE_PRIVACY, PAGE_PROFILES, PAGE_PROFILE_DETAILS, PAGE_SETTINGS,
        PAGE_ABOUT, PAGE_LOGS, PAGE_DIAGNOSTICS, PAGE_WIFI_GUIDE,
        PAGE_PER_APP, PAGE_DNS, PAGE_INBOUND,
    )
    val fullWidth = page in setOf(PAGE_HOME, PAGE_PROFILES, PAGE_PROFILE_DETAILS, PAGE_SETTINGS)
    Box(
        Modifier
            .fillMaxSize()
            .padding(
                top = if (edgeToEdge) 0.dp else 8.dp,
                bottom = if (page in setOf(PAGE_HOME, PAGE_SETTINGS, PAGE_PRIVACY)) navigationBarHeight else 0.dp,
            ),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            (if (fullWidth) Modifier else Modifier.widthIn(max = 680.dp))
                .fillMaxSize()
                .padding(horizontal = if (edgeToEdge) 0.dp else 20.dp),
        ) {
            content()
        }
    }
}
