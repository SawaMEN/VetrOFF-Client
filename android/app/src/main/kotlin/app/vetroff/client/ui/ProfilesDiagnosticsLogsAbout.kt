package app.vetroff.client.ui

import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.vetroff.client.AppLocale
import app.vetroff.client.AppUpdates
import app.vetroff.client.ConnectionDiagnostics
import app.vetroff.client.R
import app.vetroff.client.TunnelLog
import app.vetroff.client.TunnelSettings
import app.vetroff.client.core.ConnectionCheckHistory
import app.vetroff.client.core.ConnectionStatus
import app.vetroff.client.core.HysteriaTls
import app.vetroff.client.core.Profile
import app.vetroff.client.core.ProfileForm
import app.vetroff.client.core.ProfileTransfer
import app.vetroff.client.core.Protocol
import app.vetroff.client.core.ProtocolOptions
import app.vetroff.client.core.ReleaseChannel
import app.vetroff.client.core.Subscription
import app.vetroff.client.core.SubscriptionInterval

/** Exact 1:1 port of hiddify-app's NativeProfilesScreen (Scaffold + ExtendedFAB + ProfileTileCards + SortDialog). */
@Composable
internal fun ProfilesScreen(
    state: VetroffUiState,
    actions: VetroffActions,
    onOpenDetails: (Profile) -> Unit,
    onOpenAdd: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    var search by rememberSaveable { mutableStateOf("") }
    var sortByName by rememberSaveable { mutableStateOf(false) }
    var ascending by rememberSaveable { mutableStateOf(true) }
    var sortOpen by remember { mutableStateOf(false) }
    var activeSubMenu by remember { mutableStateOf<Subscription?>(null) }
    var deleteTarget by remember { mutableStateOf<Profile?>(null) }

    val groups = remember(state.profiles, search, sortByName, ascending) {
        val rawGroups = state.profiles.profileGroups(search)
        if (!sortByName) {
            if (ascending) rawGroups else rawGroups.map { it.copy(profiles = it.profiles.reversed()) }
        } else {
            rawGroups.map { g ->
                val sorted = g.profiles.sortedBy { it.name.lowercase() }
                g.copy(profiles = if (ascending) sorted else sorted.reversed())
            }
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(painterResource(R.drawable.native_back_arrow), contentDescription = if (ru) "Назад" else "Back")
                }
                Text(
                    if (ru) "Профили" else "Profiles",
                    Modifier.weight(1f).padding(start = 4.dp),
                    style = MaterialTheme.typography.titleLarge,
                )
                if (state.profiles.subscriptions.isNotEmpty()) {
                    IconButton(onClick = actions::refreshAllSubscriptions, enabled = state.canRefreshSubscriptions) {
                        NativeRefreshMotionIcon(if (state.refreshingSubscriptions.isNotEmpty()) RefreshPhase.UPDATING else null)
                    }
                }
                IconButton(onClick = { sortOpen = true }) {
                    Icon(painterResource(R.drawable.native_sort), contentDescription = if (ru) "Сортировка" else "Sort")
                }
            }
        },
        floatingActionButton = {
            if (state.editable) {
                ExtendedFloatingActionButton(
                    onClick = onOpenAdd,
                    icon = { Icon(painterResource(R.drawable.native_add), null) },
                    text = { Text(if (ru) "Добавить" else "Add") },
                )
            }
        },
    ) { innerPadding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(top = 8.dp, bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (state.profiles.entries.size > 4 || search.isNotEmpty()) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(if (ru) "Название, протокол или подписка" else "Name, protocol, or subscription") },
                        leadingIcon = { Icon(painterResource(R.drawable.native_search), null, Modifier.size(20.dp)) },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                    )
                }
                if (groups.isEmpty()) {
                    Text(
                        if (ru) "Профилей пока нет." else "No profiles yet.",
                        Modifier.padding(vertical = 24.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                for (group in groups) {
                    val sub = group.subscription
                    if (sub == null) {
                        Text(
                            if (ru) "Локальные профили" else "Local profiles",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    } else {
                        SubscriptionHeaderCard(
                            subscription = sub,
                            serverCount = group.serverCount,
                            refreshing = sub.id in state.refreshingSubscriptions,
                            ru = ru,
                            onRefresh = { actions.refreshSubscription(sub) },
                            onOpenMenu = { activeSubMenu = sub },
                        )
                    }
                    group.profiles.firstOrNull { !it.removedFromSubscription }?.let { anchor ->
                        AutomaticServerRow(state, anchor, ru) {
                            actions.selectProfile(anchor, automatic = true)
                        }
                    }
                    for (profile in group.profiles) {
                        ProfileTileCard(
                            profile = profile,
                            selected = state.isSelected(profile),
                            isActiveAuto = state.automatic && profile.id == state.activeProfileId,
                            editable = state.editable,
                            ru = ru,
                            onSelect = { actions.selectProfile(profile) },
                            onEdit = { onOpenDetails(profile) },
                            onShare = {
                                actions.openShare(ShareTarget(profile.id, profile.name, ProfileTransfer.text(profile)))
                            },
                            onDelete = { deleteTarget = profile },
                        )
                    }
                }
            }
        }
    }

    if (sortOpen) {
        ProfileSortDialog(
            sortByName = sortByName,
            ascending = ascending,
            ru = ru,
            onApply = { byName, asc -> sortByName = byName; ascending = asc },
            onDismiss = { sortOpen = false },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(if (ru) "Удалить профиль?" else "Delete profile?") },
            text = { Text(target.name) },
            confirmButton = {
                NativeTextButton(onClick = { deleteTarget = null; actions.deleteProfile(target) }) {
                    Text(if (ru) "Удалить" else "Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { NativeTextButton(onClick = { deleteTarget = null }) { Text(if (ru) "Отмена" else "Cancel") } },
        )
    }

    activeSubMenu?.let { sub ->
        AlertDialog(
            onDismissRequest = { activeSubMenu = null },
            title = { Text(sub.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NativeButton(
                        onClick = { activeSubMenu = null; actions.refreshSubscription(sub) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = sub.id !in state.refreshingSubscriptions,
                    ) {
                        Text(
                            if (sub.id in state.refreshingSubscriptions) (if (ru) "Обновление…" else "Refreshing…")
                            else if (ru) "Обновить сейчас" else "Refresh now",
                        )
                    }
                    NativeOutlinedButton(
                        onClick = { activeSubMenu = null; actions.toggleSubscriptionAutoRefresh(sub) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            if (sub.autoRefresh) (if (ru) "Отключить автообновление" else "Disable auto-refresh")
                            else (if (ru) "Включить автообновление" else "Enable auto-refresh"),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (interval in SubscriptionInterval.entries) {
                            FilterChip(
                                selected = sub.interval == interval,
                                onClick = { actions.setSubscriptionInterval(sub, interval); activeSubMenu = null },
                                label = { Text("${interval.hours}h") },
                            )
                        }
                    }
                    NativeOutlinedButton(
                        onClick = {
                            activeSubMenu = null
                            actions.openShare(ShareTarget(sub.id, sub.name, sub.url, isSubscription = true))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (ru) "Поделиться подпиской" else "Share subscription") }
                    if (state.editable) {
                        NativeTextButton(onClick = { activeSubMenu = null; actions.deleteSubscription(sub) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (ru) "Удалить подписку" else "Delete subscription", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { NativeTextButton(onClick = { activeSubMenu = null }) { Text(if (ru) "Закрыть" else "Close") } },
        )
    }
}

@Composable
internal fun ProfileDetailsScreen(
    profileId: String?,
    state: VetroffUiState,
    actions: VetroffActions,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    val profile = state.profiles.entries.firstOrNull { it.id == profileId }
    var editDialog by remember { mutableStateOf(false) }
    var mtuDialog by remember { mutableStateOf(false) }
    var dnsDialog by remember { mutableStateOf(false) }
    var tlsDialog by remember { mutableStateOf(false) }
    var bwDialog by remember { mutableStateOf(false) }
    var hy2OptsDialog by remember { mutableStateOf(false) }
    var naiveOptsDialog by remember { mutableStateOf(false) }
    var mieruOptsDialog by remember { mutableStateOf(false) }
    var deleteDialog by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(if (ru) "Сведения о профиле" else "Profile details", onBack)
        if (profile == null) {
            Text(if (ru) "Профиль недоступен" else "Profile unavailable", Modifier.padding(20.dp))
            return
        }
        val probe = state.probeResults[profile]
        val endpoint = remember(profile) { ProfileForm.endpointSummary(profile) }
        val selected = state.isSelected(profile)

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            NativeSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(profile.name, style = MaterialTheme.typography.titleLarge)
                    Text(profile.protocol.label + (endpoint?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    Text(ConnectionDiagnostics.probe(probe, ru), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NativeButton(
                            onClick = { if (profile in state.individualProbes) actions.cancelProbe(profile) else actions.testServer(profile) },
                            modifier = Modifier.weight(1f),
                        ) { Text(if (profile in state.individualProbes) (if (ru) "Остановить" else "Stop") else (if (ru) "Проверить" else "Test")) }
                        if (!selected && !profile.removedFromSubscription) {
                            NativeOutlinedButton(onClick = { actions.selectProfile(profile) }, modifier = Modifier.weight(1f)) {
                                Text(if (ru) "Выбрать" else "Select")
                            }
                        }
                    }
                }
            }

            NativeSurface(Modifier.fillMaxWidth()) {
                Column {
                    NativeSettingsLink(
                        title = if (ru) "MTU профиля" else "Profile MTU",
                        icon = R.drawable.settings_layers,
                        summary = profile.mtuOverride?.toString() ?: (if (ru) "Общий · ${state.tunnelSettings.mtu}" else "Global · ${state.tunnelSettings.mtu}"),
                        enabled = state.editable && !profile.removedFromSubscription,
                        onClick = { mtuDialog = true },
                    )
                    if (profile.protocol != Protocol.NAIVE) {
                        HorizontalDivider(Modifier.padding(start = 74.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        val (d4, d6) = profile.effectiveDns(state.tunnelSettings.dns4, state.tunnelSettings.dns6)
                        NativeSettingsLink(
                            title = if (ru) "DNS профиля" else "Profile DNS",
                            icon = R.drawable.settings_dns,
                            summary = "$d4 · $d6",
                            enabled = state.editable && !profile.removedFromSubscription,
                            onClick = { dnsDialog = true },
                        )
                    }
                    if (profile.protocol == Protocol.HYSTERIA) {
                        HorizontalDivider(Modifier.padding(start = 74.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        NativeSettingsLink(
                            title = "TLS Hysteria2",
                            icon = R.drawable.native_shield,
                            summary = "SNI: ${profile.tlsSni ?: "auto"} · Pin: ${if (profile.tlsPin == null) "auto" else "custom"}",
                            enabled = state.editable && !profile.removedFromSubscription,
                            onClick = { tlsDialog = true },
                        )
                        HorizontalDivider(Modifier.padding(start = 74.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        NativeSettingsLink(
                            title = if (ru) "Полоса Hysteria2" else "Hysteria2 bandwidth",
                            icon = R.drawable.native_flash,
                            summary = if (profile.hysteriaUpMbps == null && profile.hysteriaDownMbps == null) (if (ru) "Авто" else "Auto")
                            else "↑ ${profile.hysteriaUpMbps ?: "—"} / ↓ ${profile.hysteriaDownMbps ?: "—"} Mbps",
                            enabled = state.editable && !profile.removedFromSubscription,
                            onClick = { bwDialog = true },
                        )
                        HorizontalDivider(Modifier.padding(start = 74.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        val hy2Summary = buildList {
                            if (profile.hysteriaFastOpen) add("FastOpen")
                            if (profile.hysteriaLazy) add("Lazy")
                            profile.hysteriaCongestion?.let { c ->
                                val bp = profile.hysteriaBbrProfile?.takeIf { c == "bbr" }?.let { ":$it" }.orEmpty()
                                add("${c.uppercase()}$bp")
                            } ?: profile.hysteriaBbrProfile?.let { add("BBR:$it") }
                            profile.hysteriaHopIntervalSec?.let { add("Hop ${it}s") }
                            if (profile.hysteriaDisablePmtud) add("No PMTUD")
                            if (profile.hysteriaDisableChromeParrot) add("No Parrot")
                            if (profile.hysteriaDisableLossComp) add("No LossComp")
                        }.joinToString(" · ").ifEmpty { if (ru) "По умолчанию" else "Default" }
                        NativeSettingsLink(
                            title = if (ru) "Параметры Hysteria2" else "Hysteria2 options",
                            icon = R.drawable.home_tune,
                            summary = hy2Summary,
                            enabled = state.editable && !profile.removedFromSubscription,
                            onClick = { hy2OptsDialog = true },
                        )
                    }
                    if (profile.protocol == Protocol.NAIVE) {
                        HorizontalDivider(Modifier.padding(start = 74.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        val naiveSummary = buildList {
                            profile.naiveConcurrency?.takeIf { it > 1 }?.let { add("×$it") }
                            if (profile.naiveNoPostQuantum) add("No PQ")
                            if (!profile.naiveExtraHeaders.isNullOrBlank()) add(if (ru) "Заголовки" else "Headers")
                            if (!profile.naiveHostResolverRules.isNullOrBlank()) add("DNS map")
                            profile.naiveTunnelTimeoutSec?.let { add("T:${it}s") }
                            profile.naiveIdleTimeoutSec?.let { add("Idle:${it}s") }
                        }.joinToString(" · ").ifEmpty { if (ru) "По умолчанию (PQ + ×1)" else "Default (PQ + ×1)" }
                        NativeSettingsLink(
                            title = if (ru) "Параметры NaiveProxy" else "NaiveProxy options",
                            icon = R.drawable.home_tune,
                            summary = naiveSummary,
                            enabled = state.editable && !profile.removedFromSubscription,
                            onClick = { naiveOptsDialog = true },
                        )
                    }
                    if (profile.protocol == Protocol.MIERU) {
                        HorizontalDivider(Modifier.padding(start = 74.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        val mieruSummary = buildList {
                            profile.mieruMultiplexing?.let { add(it.removePrefix("MULTIPLEXING_")) }
                            profile.mieruHandshakeMode?.let { add(if (it == "HANDSHAKE_NO_WAIT") "0-RTT" else "Standard") }
                            profile.mieruTcpFragment?.let { add(if (it) "TCP Frag: ON" else "TCP Frag: OFF") }
                            profile.mieruTcpFragmentTarget?.let { add(if (it.endsWith("FIRST_WRITE")) "FirstWrite" else "Session") }
                            profile.mieruLowEntropyMode?.let { add("LE:${it.removePrefix("LOW_ENTROPY_MODE_")}") }
                            profile.mieruNonceType?.let { add("Nonce:${it.removePrefix("NONCE_TYPE_")}") }
                        }.joinToString(" · ").ifEmpty { if (ru) "Из JSON профиля" else "From profile JSON" }
                        NativeSettingsLink(
                            title = if (ru) "Параметры Mieru" else "Mieru options",
                            icon = R.drawable.home_tune,
                            summary = mieruSummary,
                            enabled = state.editable && !profile.removedFromSubscription,
                            onClick = { mieruOptsDialog = true },
                        )
                    }
                }
            }

            if (profile.protocol == Protocol.VETROFF) {
                val info = remember(profile.link) { ProfileForm.inspectVetroff(profile.link) }
                NativeSurface(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("VetroffProxy dev-8d269a9", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        Text(
                            buildString {
                                append(if (ru) "Транспорт: " else "Transport: ")
                                append(info?.transport ?: "auto")
                                val flags = info?.flags.orEmpty()
                                if (flags.isNotEmpty()) {
                                    append("\n")
                                    append(flags.joinToString(" · "))
                                }
                                append("\n")
                                append(if (ru) "Защита внешних сокетов: VpnService.protect" else "Outer socket protection: VpnService.protect")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (profile.protocol == Protocol.SUDOKU) {
                val info = remember(profile.link) { ProfileForm.parseSudoku(profile.link) }
                if (info != null) {
                    NativeSurface(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Sudoku v0.5.2-2", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            Text(
                                buildString {
                                    append("AEAD: ${info.aead} · ASCII: ${info.ascii}")
                                    append("\nDownlink: ${if (info.packedDownlink) "packed" else "pure"}")
                                    append("\nHTTPMask: ")
                                    if (info.disableHttpMask) append("disabled")
                                    else {
                                        append(info.httpMaskMode)
                                        if (info.httpMaskTls) append(" + TLS")
                                        if (info.httpMaskMux.isNotBlank()) append(" · mux:${info.httpMaskMux}")
                                        if (info.httpMaskHost.isNotBlank()) append(" · ${info.httpMaskHost}")
                                        if (info.httpMaskPath.isNotBlank()) append(" /${info.httpMaskPath.trimStart('/')}")
                                    }
                                    if (info.customTable.isNotBlank() || info.customTables.isNotEmpty()) {
                                        val count = if (info.customTables.isNotEmpty()) "${info.customTables.size} tables" else "custom table"
                                        append("\nLayout: $count")
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            NativeOutlinedButton(
                onClick = { actions.openShare(ShareTarget(profile.id, profile.name, ProfileTransfer.text(profile))) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (ru) "Поделиться / QR / Файл" else "Share / QR / Export") }

            if (profile.subscription.isEmpty()) {
                NativeOutlinedButton(onClick = { editDialog = true }, enabled = state.editable, modifier = Modifier.fillMaxWidth()) {
                    Text(if (ru) "Редактировать профиль" else "Edit profile")
                }
                NativeTextButton(onClick = { deleteDialog = true }, enabled = state.editable, modifier = Modifier.fillMaxWidth()) {
                    Text(if (ru) "Удалить профиль" else "Delete profile", color = MaterialTheme.colorScheme.error)
                }
            }
        }

        if (editDialog) {
            ProfileEditorDialog(
                profile = profile,
                onSave = { title, proto, link -> actions.saveManualProfile(profile, title, proto, link) },
                onDismiss = { editDialog = false },
            )
        }
        if (mtuDialog) {
            var v by remember { mutableStateOf(profile.mtuOverride?.toString().orEmpty()) }
            AlertDialog(
                onDismissRequest = { mtuDialog = false },
                title = { Text("MTU") },
                text = { OutlinedTextField(v, { v = it }, label = { Text("1280–1500") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)) },
                confirmButton = {
                    NativeTextButton(onClick = {
                        val parsed = v.trim().toIntOrNull()
                        if (v.isBlank() || (parsed != null && parsed in TunnelSettings.MTU_RANGE)) {
                            actions.updateProfileMtu(profile, parsed)
                            mtuDialog = false
                        }
                    }) { Text(if (ru) "Сохранить" else "Save") }
                },
                dismissButton = { NativeTextButton(onClick = { mtuDialog = false }) { Text(if (ru) "Отмена" else "Cancel") } },
            )
        }
        if (dnsDialog) {
            var d4 by remember { mutableStateOf(profile.dns4Override.orEmpty()) }
            var d6 by remember { mutableStateOf(profile.dns6Override.orEmpty()) }
            AlertDialog(
                onDismissRequest = { dnsDialog = false },
                title = { Text("DNS") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(d4, { d4 = it }, label = { Text("IPv4") }, singleLine = true)
                        OutlinedTextField(d6, { d6 = it }, label = { Text("IPv6") }, singleLine = true)
                    }
                },
                confirmButton = {
                    NativeTextButton(onClick = {
                        val c4 = d4.trim().ifEmpty { null }
                        val c6 = d6.trim().ifEmpty { null }
                        if ((c4 == null || TunnelSettings.validDns(c4, false)) && (c6 == null || TunnelSettings.validDns(c6, true))) {
                            actions.updateProfileDns(profile, c4, c6)
                            dnsDialog = false
                        }
                    }) { Text(if (ru) "Сохранить" else "Save") }
                },
                dismissButton = { NativeTextButton(onClick = { dnsDialog = false }) { Text(if (ru) "Отмена" else "Cancel") } },
            )
        }
        if (tlsDialog) {
            var sni by remember { mutableStateOf(profile.tlsSni.orEmpty()) }
            var pin by remember { mutableStateOf(profile.tlsPin.orEmpty()) }
            AlertDialog(
                onDismissRequest = { tlsDialog = false },
                title = { Text("TLS Hysteria2") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(sni, { sni = it }, label = { Text("SNI") }, singleLine = true)
                        OutlinedTextField(pin, { pin = it }, label = { Text("SHA-256 Pin") }, singleLine = true)
                    }
                },
                confirmButton = {
                    NativeTextButton(onClick = {
                        val s = sni.trim().ifEmpty { null }
                        val p = pin.trim().ifEmpty { null }
                        if ((s == null || HysteriaTls.validSni(s)) && (p == null || HysteriaTls.validPin(p))) {
                            actions.updateProfileTls(profile, s, p)
                            tlsDialog = false
                        }
                    }) { Text(if (ru) "Сохранить" else "Save") }
                },
                dismissButton = { NativeTextButton(onClick = { tlsDialog = false }) { Text(if (ru) "Отмена" else "Cancel") } },
            )
        }
        if (bwDialog) {
            var up by remember { mutableStateOf(profile.hysteriaUpMbps?.toString().orEmpty()) }
            var down by remember { mutableStateOf(profile.hysteriaDownMbps?.toString().orEmpty()) }
            AlertDialog(
                onDismissRequest = { bwDialog = false },
                title = { Text(if (ru) "Полоса Hysteria2 (Mbps)" else "Hysteria2 bandwidth (Mbps)") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(up, { up = it }, label = { Text("Upload Mbps") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        OutlinedTextField(down, { down = it }, label = { Text("Download Mbps") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                },
                confirmButton = {
                    NativeTextButton(onClick = {
                        val u = up.trim().toIntOrNull()
                        val d = down.trim().toIntOrNull()
                        if ((up.isBlank() || (u != null && u in 1..10000)) && (down.isBlank() || (d != null && d in 1..10000))) {
                            actions.updateProfileBandwidth(profile, u, d)
                            bwDialog = false
                        }
                    }) { Text(if (ru) "Сохранить" else "Save") }
                },
                dismissButton = { NativeTextButton(onClick = { bwDialog = false }) { Text(if (ru) "Отмена" else "Cancel") } },
            )
        }
        if (hy2OptsDialog) {
            var fastOpen by remember { mutableStateOf(profile.hysteriaFastOpen) }
            var lazy by remember { mutableStateOf(profile.hysteriaLazy) }
            var disablePmtud by remember { mutableStateOf(profile.hysteriaDisablePmtud) }
            var disableParrot by remember { mutableStateOf(profile.hysteriaDisableChromeParrot) }
            var disableLossComp by remember { mutableStateOf(profile.hysteriaDisableLossComp) }
            var congestion by remember { mutableStateOf(profile.hysteriaCongestion) }
            var bbrProfile by remember { mutableStateOf(profile.hysteriaBbrProfile) }
            var hopSec by remember { mutableStateOf(profile.hysteriaHopIntervalSec?.toString().orEmpty()) }
            var err by remember { mutableStateOf<String?>(null) }
            AlertDialog(
                onDismissRequest = { hy2OptsDialog = false },
                title = { Text(if (ru) "Параметры Hysteria2 v2.14" else "Hysteria2 v2.14 options") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(if (ru) "Управление перегрузкой (Congestion)" else "Congestion control", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = congestion == null, onClick = { congestion = null }, label = { Text("Auto") })
                            for (c in ProtocolOptions.HYSTERIA_CONGESTION) {
                                FilterChip(selected = congestion == c, onClick = { congestion = c }, label = { Text(c.uppercase()) })
                            }
                        }
                        if (congestion == null || congestion == "bbr") {
                            Text("BBR profile", style = MaterialTheme.typography.labelLarge)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(selected = bbrProfile == null, onClick = { bbrProfile = null }, label = { Text("Auto") })
                                for (bp in ProtocolOptions.HYSTERIA_BBR_PROFILES) {
                                    FilterChip(selected = bbrProfile == bp, onClick = { bbrProfile = bp }, label = { Text(bp) })
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Fast Open", style = MaterialTheme.typography.bodyLarge)
                                Text(if (ru) "Меньше задержка старта потоков" else "Lower stream setup latency", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(fastOpen, { fastOpen = it })
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Lazy", style = MaterialTheme.typography.bodyLarge)
                                Text(if (ru) "Подключение по первому запросу" else "Connect on first request", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(lazy, { lazy = it })
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Disable Path MTU", style = MaterialTheme.typography.bodyLarge)
                                Text(if (ru) "Помогает в мобильных сетях LTE/5G" else "Helps on mobile networks with PMTUD drops", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(disablePmtud, { disablePmtud = it })
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Disable Chrome Parrot", style = MaterialTheme.typography.bodyLarge)
                                Text(if (ru) "Отключить имитацию QUIC-отпечатка Chrome" else "Disable Chrome QUIC fingerprint mimicking", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(disableParrot, { disableParrot = it })
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Disable Loss Compensation", style = MaterialTheme.typography.bodyLarge)
                                Text(if (ru) "Не компенсировать потери в Brutal/BBR" else "Disable bandwidth loss compensation", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(disableLossComp, { disableLossComp = it })
                        }
                        OutlinedTextField(
                            value = hopSec,
                            onValueChange = { hopSec = it; err = null },
                            label = { Text(if (ru) "Интервал Port Hopping (5–3600 с)" else "Port Hopping interval (5–3600 s)") },
                            singleLine = true,
                            isError = err != null,
                            supportingText = err?.let { msg -> { Text(msg) } },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                    }
                },
                confirmButton = {
                    NativeTextButton(onClick = {
                        val parsed = hopSec.trim().toIntOrNull()
                        if (hopSec.isNotBlank() && (parsed == null || parsed !in 5..3600)) {
                            err = if (ru) "Укажите 5–3600 или оставьте пустым" else "Enter 5–3600 or leave empty"
                        } else {
                            actions.updateProfileHysteriaOptions(
                                profile, fastOpen, lazy, parsed, disablePmtud,
                                congestion, if (congestion == "reno") null else bbrProfile, disableParrot, disableLossComp,
                            )
                            hy2OptsDialog = false
                        }
                    }) { Text(if (ru) "Сохранить" else "Save") }
                },
                dismissButton = { NativeTextButton(onClick = { hy2OptsDialog = false }) { Text(if (ru) "Отмена" else "Cancel") } },
            )
        }
        if (naiveOptsDialog) {
            var conc by remember { mutableStateOf(profile.naiveConcurrency ?: 1) }
            var noPq by remember { mutableStateOf(profile.naiveNoPostQuantum) }
            var headers by remember { mutableStateOf(profile.naiveExtraHeaders.orEmpty().replace("\r\n", "\n")) }
            var resolverRules by remember { mutableStateOf(profile.naiveHostResolverRules.orEmpty()) }
            var tunnelTimeout by remember { mutableStateOf(profile.naiveTunnelTimeoutSec?.toString().orEmpty()) }
            var idleTimeout by remember { mutableStateOf(profile.naiveIdleTimeoutSec?.toString().orEmpty()) }
            var err by remember { mutableStateOf<String?>(null) }
            AlertDialog(
                onDismissRequest = { naiveOptsDialog = false },
                title = { Text(if (ru) "Параметры NaiveProxy v154" else "NaiveProxy v154 options") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(if (ru) "Параллельные туннели (insecure-concurrency)" else "Concurrent tunnels (insecure-concurrency)", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (n in 1..4) {
                                FilterChip(selected = conc == n, onClick = { conc = n }, label = { Text("×$n") })
                            }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(if (ru) "Отключить Post-Quantum TLS" else "Disable Post-Quantum TLS", style = MaterialTheme.typography.bodyLarge)
                                Text("--no-post-quantum", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(noPq, { noPq = it })
                        }
                        OutlinedTextField(
                            value = headers,
                            onValueChange = { headers = it; err = null },
                            label = { Text(if (ru) "Extra headers (Header: Value по строке)" else "Extra headers (Header: Value per line)") },
                            maxLines = 4,
                        )
                        OutlinedTextField(
                            value = resolverRules,
                            onValueChange = { resolverRules = it; err = null },
                            label = { Text("host-resolver-rules (MAP host ip)") },
                            singleLine = true,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = tunnelTimeout,
                                onValueChange = { tunnelTimeout = it; err = null },
                                modifier = Modifier.weight(1f),
                                label = { Text(if (ru) "Tunnel (60–7200с)" else "Tunnel (60–7200s)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            )
                            OutlinedTextField(
                                value = idleTimeout,
                                onValueChange = { idleTimeout = it; err = null },
                                modifier = Modifier.weight(1f),
                                label = { Text(if (ru) "Idle (30–3600с)" else "Idle (30–3600s)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            )
                        }
                        err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    }
                },
                confirmButton = {
                    NativeTextButton(onClick = {
                        val cleanedHeaders = headers.trim().ifEmpty { null }
                        val cleanedRules = resolverRules.trim().ifEmpty { null }
                        val parsedTunnel = tunnelTimeout.trim().toIntOrNull()
                        val parsedIdle = idleTimeout.trim().toIntOrNull()
                        when {
                            cleanedHeaders != null && !ProtocolOptions.validNaiveHeaders(cleanedHeaders) ->
                                err = if (ru) "Заголовки: Имя: Значение (до 1024 симв.)" else "Headers: Name: Value (max 1024 chars)"
                            cleanedRules != null && !ProtocolOptions.validNaiveHostResolverRules(cleanedRules) ->
                                err = if (ru) "Некорректное правило host-resolver-rules" else "Invalid host-resolver-rules"
                            tunnelTimeout.isNotBlank() && (parsedTunnel == null || parsedTunnel !in 60..7200) ->
                                err = if (ru) "Tunnel timeout: 60–7200 с" else "Tunnel timeout: 60–7200 s"
                            idleTimeout.isNotBlank() && (parsedIdle == null || parsedIdle !in 30..3600) ->
                                err = if (ru) "Idle timeout: 30–3600 с" else "Idle timeout: 30–3600 s"
                            else -> {
                                actions.updateProfileNaiveOptions(
                                    profile, conc.takeIf { it > 1 }, noPq, cleanedHeaders, cleanedRules, parsedTunnel, parsedIdle,
                                )
                                naiveOptsDialog = false
                            }
                        }
                    }) { Text(if (ru) "Сохранить" else "Save") }
                },
                dismissButton = { NativeTextButton(onClick = { naiveOptsDialog = false }) { Text(if (ru) "Отмена" else "Cancel") } },
            )
        }
        if (mieruOptsDialog) {
            var mux by remember { mutableStateOf(profile.mieruMultiplexing) }
            var hs by remember { mutableStateOf(profile.mieruHandshakeMode) }
            var frag by remember { mutableStateOf(profile.mieruTcpFragment) }
            var fragTarget by remember { mutableStateOf(profile.mieruTcpFragmentTarget) }
            var lowEntropy by remember { mutableStateOf(profile.mieruLowEntropyMode) }
            var nonceType by remember { mutableStateOf(profile.mieruNonceType) }
            AlertDialog(
                onDismissRequest = { mieruOptsDialog = false },
                title = { Text(if (ru) "Параметры Mieru v3.41" else "Mieru v3.41 options") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(if (ru) "Мультиплексирование" else "Multiplexing", style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = mux == null, onClick = { mux = null }, label = { Text("JSON") })
                            for (lvl in ProtocolOptions.MIERU_MULTIPLEXING) {
                                FilterChip(selected = mux == lvl, onClick = { mux = lvl }, label = { Text(lvl.removePrefix("MULTIPLEXING_")) })
                            }
                        }
                        Text(if (ru) "Рукопожатие (Handshake)" else "Handshake mode", style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = hs == null, onClick = { hs = null }, label = { Text("JSON") })
                            FilterChip(selected = hs == "HANDSHAKE_STANDARD", onClick = { hs = "HANDSHAKE_STANDARD" }, label = { Text("Standard") })
                            FilterChip(selected = hs == "HANDSHAKE_NO_WAIT", onClick = { hs = "HANDSHAKE_NO_WAIT" }, label = { Text("0-RTT") })
                        }
                        Text(if (ru) "TCP Fragment (обход DPI, Mieru 3.41)" else "TCP Fragment (DPI evasion, Mieru 3.41)", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = frag == null, onClick = { frag = null }, label = { Text("JSON") })
                            FilterChip(selected = frag == true, onClick = { frag = true }, label = { Text(if (ru) "Вкл" else "On") })
                            FilterChip(selected = frag == false, onClick = { frag = false }, label = { Text(if (ru) "Выкл" else "Off") })
                        }
                        if (frag != false) {
                            Text(if (ru) "Цель TCP Fragment" else "TCP Fragment target", style = MaterialTheme.typography.labelLarge)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(selected = fragTarget == null, onClick = { fragTarget = null }, label = { Text("JSON") })
                                FilterChip(selected = fragTarget == "TCP_FRAGMENT_TARGET_SESSION", onClick = { fragTarget = "TCP_FRAGMENT_TARGET_SESSION" }, label = { Text("Session") })
                                FilterChip(selected = fragTarget == "TCP_FRAGMENT_TARGET_FIRST_WRITE", onClick = { fragTarget = "TCP_FRAGMENT_TARGET_FIRST_WRITE" }, label = { Text("FirstWrite") })
                            }
                        }
                        Text(if (ru) "Низкая энтропия (Low Entropy)" else "Low Entropy mode", style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = lowEntropy == null, onClick = { lowEntropy = null }, label = { Text("JSON") })
                            for (mode in ProtocolOptions.MIERU_LOW_ENTROPY_MODES) {
                                FilterChip(selected = lowEntropy == mode, onClick = { lowEntropy = mode }, label = { Text(mode.removePrefix("LOW_ENTROPY_MODE_")) })
                            }
                        }
                        Text(if (ru) "Паттерн Nonce" else "Nonce pattern", style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = nonceType == null, onClick = { nonceType = null }, label = { Text("JSON") })
                            for (nt in ProtocolOptions.MIERU_NONCE_TYPES) {
                                FilterChip(selected = nonceType == nt, onClick = { nonceType = nt }, label = { Text(nt.removePrefix("NONCE_TYPE_")) })
                            }
                        }
                    }
                },
                confirmButton = {
                    NativeTextButton(onClick = {
                        actions.updateProfileMieruOptions(profile, mux, hs, frag, if (frag == false) null else fragTarget, lowEntropy, nonceType)
                        mieruOptsDialog = false
                    }) { Text(if (ru) "Сохранить" else "Save") }
                },
                dismissButton = { NativeTextButton(onClick = { mieruOptsDialog = false }) { Text(if (ru) "Отмена" else "Cancel") } },
            )
        }
        if (deleteDialog) {
            AlertDialog(
                onDismissRequest = { deleteDialog = false },
                title = { Text(if (ru) "Удалить профиль?" else "Delete profile?") },
                text = { Text(profile.name) },
                confirmButton = {
                    NativeTextButton(onClick = { deleteDialog = false; actions.deleteProfile(profile); onBack() }) {
                        Text(if (ru) "Удалить" else "Delete", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = { NativeTextButton(onClick = { deleteDialog = false }) { Text(if (ru) "Отмена" else "Cancel") } },
            )
        }
    }
}

/** 1:1 visual port of hiddify-app's NativeDiagnosticsScreen with VetrOFF NetworkAuditCard & ConnectionLink. */
@Composable
internal fun DiagnosticsScreen(
    state: VetroffUiState,
    actions: VetroffActions,
    onOpenLogs: () -> Unit,
    onOpenConnection: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    val profile = state.activeOrSelectedProfile
    var historyDialog by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(if (ru) "Диагностика" else "Diagnostics", onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                NetworkAuditCard(state, actions, ru)
                if (state.status == ConnectionStatus.READY) ConnectionLink(state, ru, onOpenConnection)
                VetroffStatusCard(state, ru)
                if (profile != null) {
                    NativeOutlinedButton(
                        onClick = { if (profile in state.individualProbes) actions.cancelProbe(profile) else actions.testServer(profile) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            if (profile in state.individualProbes) (if (ru) "Остановить проверку" else "Cancel probe")
                            else if (state.status == ConnectionStatus.READY) (if (ru) "Проверить задержку через VPN" else "Test latency via VPN")
                            else (if (ru) "Проверить выбранный сервер" else "Probe selected server"),
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider()
            DiagListItem(if (ru) "Состояние VPN" else "VPN state", state.status.name)
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            DiagListItem(if (ru) "Сеть Android" else "Android network", state.networkStatusText)
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            DiagListItem(
                if (ru) "Профиль" else "Profile",
                profile?.let { "${it.name} · ${it.protocol.label} (${ConnectionDiagnostics.probe(state.probeResults[it], ru)})" } ?: "—",
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            DiagListItem(if (ru) "Параметры TUN" else "Applied TUN", state.appliedParameters ?: (if (ru) "Туннель не запущен" else "Not running"))
            HorizontalDivider()
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                NativeButton(
                    onClick = actions::shareDiagnosticReport,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(painterResource(R.drawable.native_quick_share), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (ru) "Поделиться отчётом" else "Share report")
                }
            }
            HorizontalDivider()
            NativePreferenceTile(
                title = if (ru) "История проверок" else "Check history",
                summary = "${state.checkHistory.size} / 20",
                icon = R.drawable.settings_view_list,
                onClick = { historyDialog = true },
                trailing = { Icon(painterResource(R.drawable.native_chevron), null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            )
            HorizontalDivider(Modifier.padding(start = 56.dp))
            NativePreferenceTile(
                title = if (ru) "Журнал подключения" else "Connection logs",
                summary = "${state.logs.size}",
                icon = R.drawable.settings_description,
                onClick = onOpenLogs,
                trailing = { Icon(painterResource(R.drawable.native_chevron), null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            )
        }
    }

    if (historyDialog) {
        val text = state.checkHistory.joinToString("\n\n") { entry ->
            val date = DateFormat.format("dd.MM HH:mm:ss", entry.timestamp)
            val res = when (entry.outcome) {
                ConnectionCheckHistory.Outcome.SUCCESS -> "HTTPS 204 · ${entry.millis} ms"
                ConnectionCheckHistory.Outcome.FAILED -> if (ru) "Сбой" else "Failed"
                ConnectionCheckHistory.Outcome.UNAVAILABLE -> if (ru) "Недоступно" else "Unavailable"
            }
            "$date · ${entry.protocol.label}\n$res"
        }.ifEmpty { if (ru) "История пуста." else "No checks yet." }
        AlertDialog(
            onDismissRequest = { historyDialog = false },
            title = { Text(if (ru) "История проверок" else "Check history") },
            text = { Text(text, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { NativeTextButton(onClick = { historyDialog = false }) { Text("OK") } },
            dismissButton = {
                if (state.checkHistory.isNotEmpty()) {
                    NativeTextButton(onClick = { actions.clearCheckHistory(); historyDialog = false }) {
                        Text(if (ru) "Очистить" else "Clear")
                    }
                }
            },
        )
    }
}

@Composable
private fun DiagListItem(title: String, value: String) {
    ListItem(
        headlineContent = { Text(title, style = MaterialTheme.typography.titleSmall) },
        supportingContent = {
            SelectionContainer {
                Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

/** Exact 1:1 port of hiddify-app's NativeLogsScreen (Search + Level dropdown + 3-dot menu + inset dividers). */
@Composable
internal fun LogsScreen(
    state: VetroffUiState,
    actions: VetroffActions,
    onOpenDiagnostics: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    var search by rememberSaveable { mutableStateOf("") }
    var levelFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var sourceFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var levelMenuOpen by remember { mutableStateOf(false) }
    var moreMenuOpen by remember { mutableStateOf(false) }

    val matching = remember(state.logs, search, levelFilter, sourceFilter) {
        state.logs.filter { entry ->
            (levelFilter == null || entry.level.name == levelFilter) &&
                (sourceFilter == null || entry.source.name == sourceFilter) &&
                entry.text().contains(search.trim(), ignoreCase = true)
        }
    }

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(
            title = if (ru) "Журнал" else "Logs",
            onBack = onBack,
            actions = {
                IconButton(onClick = actions::toggleLogsPaused) {
                    Icon(
                        painterResource(if (state.logsPaused) R.drawable.native_log_play else R.drawable.native_log_pause),
                        contentDescription = if (ru) "Пауза" else "Pause",
                    )
                }
                IconButton(onClick = actions::clearLogs) {
                    Icon(painterResource(R.drawable.native_log_clear), contentDescription = if (ru) "Очистить" else "Clear")
                }
                Box {
                    IconButton(onClick = { moreMenuOpen = true }) {
                        Icon(painterResource(R.drawable.native_more), contentDescription = if (ru) "Меню" else "Menu")
                    }
                    DropdownMenu(expanded = moreMenuOpen, onDismissRequest = { moreMenuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(if (ru) "Диагностика" else "Diagnostics") },
                            onClick = { moreMenuOpen = false; onOpenDiagnostics() },
                        )
                        DropdownMenuItem(
                            text = { Text(if (ru) "Поделиться журналом" else "Share logs") },
                            onClick = {
                                moreMenuOpen = false
                                val txt = matching.joinToString("\n") { it.text() }
                                if (txt.isNotEmpty()) actions.shareLogs(txt)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(if (ru) "Сохранить в файл" else "Export to file") },
                            onClick = {
                                moreMenuOpen = false
                                val txt = matching.joinToString("\n") { it.text() }
                                if (txt.isNotEmpty()) actions.exportLogs(txt)
                            },
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = {
                                val currentSource = sourceFilter?.let { n -> TunnelLog.Source.entries.firstOrNull { it.name == n }?.title }
                                    ?: (if (ru) "Все" else "All")
                                Text((if (ru) "Источник: " else "Source: ") + currentSource)
                            },
                            onClick = {
                                val all = listOf<String?>(null) + TunnelLog.Source.entries.map { it.name }
                                val nextIdx = (all.indexOf(sourceFilter) + 1) % all.size
                                sourceFilter = all[nextIdx]
                            },
                        )
                    }
                }
            },
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text(if (ru) "Поиск…" else "Search…") },
                leadingIcon = { Icon(painterResource(R.drawable.native_search), null, Modifier.size(20.dp)) },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
            )
            Box {
                NativeTextButton(onClick = { levelMenuOpen = true }) {
                    Text(
                        levelFilter?.let { n -> TunnelLog.Level.entries.firstOrNull { it.name == n }?.title }
                            ?: (if (ru) "Все" else "All"),
                    )
                    Icon(painterResource(R.drawable.native_drop_down), null)
                }
                DropdownMenu(expanded = levelMenuOpen, onDismissRequest = { levelMenuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(if (ru) "Все уровни" else "All levels") },
                        onClick = { levelFilter = null; levelMenuOpen = false },
                    )
                    TunnelLog.Level.entries.forEach { lvl ->
                        DropdownMenuItem(
                            text = { Text(lvl.title) },
                            onClick = { levelFilter = lvl.name; levelMenuOpen = false },
                        )
                    }
                }
            }
        }
        HorizontalDivider()
        SelectionContainer(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                Modifier.fillMaxSize(),
                reverseLayout = true,
            ) {
                items(matching.asReversed()) { entry ->
                    val tone = when (entry.level) {
                        TunnelLog.Level.ERROR -> MaterialTheme.colorScheme.error
                        TunnelLog.Level.WARN -> Color(0xFFF2B84B)
                        TunnelLog.Level.DEBUG -> MaterialTheme.colorScheme.onSurfaceVariant
                        TunnelLog.Level.INFO -> MaterialTheme.colorScheme.primary
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            "${entry.time} · [${entry.source.title}] · ${entry.level.title}",
                            style = MaterialTheme.typography.labelSmall,
                            color = tone,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            entry.message,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        )
                    }
                    HorizontalDivider(
                        Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )
                }
            }
        }
    }
}

/** Exact 1:1 port of hiddify-app's NativeAboutScreen + NativeAppUpdateCard. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AboutScreen(
    state: VetroffUiState,
    actions: VetroffActions,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    var coresDialog by remember { mutableStateOf(false) }
    var licensesDialog by remember { mutableStateOf(false) }
    var viewingLicense by remember { mutableStateOf<Pair<String, String>?>(null) }

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(if (ru) "О приложении" else "About", onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp),
        ) {
            // Bare top brand row (exact hiddify-app NativeAboutScreen)
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(painterResource(R.drawable.vetroff_app_logo), null, Modifier.size(64.dp))
                Spacer(Modifier.width(16.dp))
                Column {
                    Text("VetrOFF Client", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "${state.versionName} (${state.versionCode})",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Description Card
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        if (ru) "Чистый Android VPN-клиент на 5 официальных нативных ядрах"
                        else "Pure Android VPN client powered by 5 official native protocol cores",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        "VetroffProxy · NaiveProxy · Sudoku · Hysteria2 · Mieru",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Update Card (matches NativeAppUpdateCard with FilterChip channel picker + native_about_sync)
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (ru) "Обновления" else "Updates", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            ReleaseChannel.STABLE to (if (ru) "Стабильные" else "Stable"),
                            ReleaseChannel.PRERELEASE to (if (ru) "Предварительные" else "Pre-releases"),
                        ).forEach { (ch, label) ->
                            FilterChip(
                                selected = state.releaseChannel == ch,
                                onClick = { actions.setReleaseChannel(ch) },
                                label = { Text(label) },
                            )
                        }
                    }
                    val statusLine = when (val res = state.updateResult) {
                        null -> if (state.checkingUpdate) (if (ru) "Проверка обновлений…" else "Checking for updates…")
                        else (if (ru) "Проверить наличие обновлений в GitHub Releases" else "Check GitHub Releases for updates")
                        is AppUpdates.Result.Available -> (if (ru) "Доступна версия " else "Available: ") + res.release.version
                        AppUpdates.Result.UpToDate -> if (ru) "Установлена последняя версия" else "Up to date"
                        AppUpdates.Result.NoReleases -> if (ru) "Опубликованных релизов нет" else "No releases found"
                        AppUpdates.Result.Failed -> if (ru) "Не удалось проверить обновления" else "Update check failed"
                    }
                    Text(statusLine, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    NativeTextButton(
                        onClick = {
                            when (val res = state.updateResult) {
                                is AppUpdates.Result.Available -> actions.openUrl(res.release.page)
                                else -> actions.checkForUpdates()
                            }
                        },
                        enabled = !state.checkingUpdate,
                    ) {
                        Icon(painterResource(R.drawable.native_about_sync), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (state.updateResult is AppUpdates.Result.Available) (if (ru) "Открыть релиз" else "Open release")
                            else (if (ru) "Проверить обновления" else "Check for updates"),
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider()

            AboutLinkRow(
                title = if (ru) "Встроенные ядра (5)" else "Bundled cores (5)",
                subtitle = state.bundledCores.joinToString(" · ") { it.first }.ifEmpty { "cores.lock.json" },
                onClick = { coresDialog = true },
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            AboutLinkRow(
                title = if (ru) "Лицензии компонентов" else "Open-source licenses",
                subtitle = "${state.licenses.size}",
                onClick = { licensesDialog = true },
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            AboutLinkRow(
                title = if (ru) "Исходный код" else "Source code",
                subtitle = "github.com/SawaMEN/VetrOFF-Client",
                onClick = { actions.openUrl("https://github.com/SawaMEN/VetrOFF-Client") },
            )
        }
    }

    if (coresDialog) {
        AlertDialog(
            onDismissRequest = { coresDialog = false },
            title = { Text(if (ru) "Встроенные ядра" else "Bundled cores") },
            text = { Text(state.bundledCores.joinToString("\n\n") { "${it.first}\n${it.second}" }) },
            confirmButton = { NativeTextButton(onClick = { coresDialog = false }) { Text("OK") } },
        )
    }

    if (licensesDialog) {
        AlertDialog(
            onDismissRequest = { licensesDialog = false },
            title = { Text(if (ru) "Лицензии" else "Licenses") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    state.licenses.forEach { file ->
                        NativeTextButton(onClick = {
                            licensesDialog = false
                            actions.readLicense(file)?.let { viewingLicense = file.removeSuffix(".txt") to it }
                        }) { Text(file.removeSuffix(".txt")) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { NativeTextButton(onClick = { licensesDialog = false }) { Text(if (ru) "Закрыть" else "Close") } },
        )
    }

    viewingLicense?.let { (name, body) ->
        AlertDialog(
            onDismissRequest = { viewingLicense = null },
            title = { Text(name) },
            text = {
                SelectionContainer {
                    Text(body, Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                }
            },
            confirmButton = { NativeTextButton(onClick = { viewingLicense = null }) { Text("OK") } },
        )
    }
}

@Composable
private fun AboutLinkRow(title: String, subtitle: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        trailingContent = { Icon(painterResource(R.drawable.native_about_open), null, Modifier.size(20.dp)) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}
