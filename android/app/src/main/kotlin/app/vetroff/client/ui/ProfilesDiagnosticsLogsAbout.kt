package app.vetroff.client.ui

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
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
import app.vetroff.client.core.ServerProbeResult
import app.vetroff.client.core.ServerRegionDetector
import app.vetroff.client.core.Subscription
import app.vetroff.client.core.SubscriptionInterval
import app.vetroff.client.subscriptionSummary

/** Exact Material 3 port of hiddify-app's NativeProfilesScreen (Scaffold + ExtendedFAB + Sort & Update All + NativeProfileTile cards). */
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
    var sortModeName by rememberSaveable { mutableStateOf(ProfileSortMode.DEFAULT.name) }
    var sortAscending by rememberSaveable { mutableStateOf(true) }
    var sortDialogOpen by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<Profile?>(null) }
    var infoProfile by remember { mutableStateOf<Profile?>(null) }
    var subIntervalDialog by remember { mutableStateOf<Subscription?>(null) }

    val sortMode = ProfileSortMode.entries.firstOrNull { it.name == sortModeName } ?: ProfileSortMode.DEFAULT
    val groups = remember(state.profiles, search, sortMode, sortAscending) {
        state.profiles.profileGroups(search).map { grp ->
            val sorted = when (sortMode) {
                ProfileSortMode.DEFAULT -> if (sortAscending) grp.profiles else grp.profiles.reversed()
                ProfileSortMode.NAME -> {
                    val base = grp.profiles.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                    if (sortAscending) base else base.reversed()
                }
            }
            grp.copy(profiles = sorted)
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        floatingActionButton = {
            if (state.editable) {
                ExtendedFloatingActionButton(
                    onClick = onOpenAdd,
                    icon = { Icon(painterResource(R.drawable.home_add), contentDescription = null) },
                    text = { Text(if (ru) "Добавить профиль" else "Add profile") },
                )
            }
        },
    ) { innerPadding ->
        Column(Modifier.fillMaxSize().padding(innerPadding)) {
            NativePageHeader(
                title = if (ru) "Профили" else "Profiles",
                onBack = onBack,
                actions = {
                    IconButton(onClick = { sortDialogOpen = true }) {
                        Icon(painterResource(R.drawable.native_sort), contentDescription = if (ru) "Сортировка" else "Sort")
                    }
                    if (state.profiles.subscriptions.isNotEmpty()) {
                        IconButton(onClick = actions::refreshAllSubscriptions, enabled = !state.loadingSubscription) {
                            NativeRefreshMotionIcon(phase = if (state.refreshTargetId == "__all__") state.refreshPhase else null)
                        }
                    }
                },
            )
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(if (ru) "Название, протокол или подписка" else "Name, protocol, or subscription") },
                    leadingIcon = { Icon(painterResource(R.drawable.native_search), null, Modifier.size(20.dp)) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                )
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
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 6.dp, start = 4.dp),
                        )
                    } else {
                        SubscriptionHeaderCard(
                            subscription = sub,
                            serverCount = group.serverCount,
                            refreshPhase = if (state.refreshTargetId == sub.id || state.refreshTargetId == "__all__") state.refreshPhase else null,
                            busy = state.loadingSubscription,
                            editable = state.editable,
                            ru = ru,
                            onRefresh = { actions.refreshSubscription(sub) },
                            onShare = { actions.openShare(ShareTarget(sub.id, sub.name, sub.url, isSubscription = true)) },
                            onToggleAuto = { subIntervalDialog = sub },
                            onDelete = { actions.deleteSubscription(sub) },
                        )
                    }
                    for (profile in group.profiles) {
                        val selected = profile.id == state.profiles.selectedId
                        ProfileTileCard(
                            profile = profile,
                            selected = selected,
                            editable = state.editable,
                            ru = ru,
                            onSelect = { onOpenDetails(profile) },
                            onInfo = { infoProfile = profile },
                            onShare = { actions.openShare(ShareTarget(profile.id, profile.name, ProfileTransfer.text(profile))) },
                            onDetails = { onOpenDetails(profile) },
                            onEdit = { editingProfile = profile },
                            onDelete = { actions.deleteProfile(profile) },
                        )
                    }
                }
            }
        }
    }

    if (sortDialogOpen) {
        AlertDialog(
            onDismissRequest = { sortDialogOpen = false },
            title = { Text(if (ru) "Сортировка профилей" else "Sort profiles") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        ProfileSortMode.DEFAULT to (if (ru) "По умолчанию" else "Default"),
                        ProfileSortMode.NAME to (if (ru) "По имени" else "By name"),
                    ).forEach { (mode, label) ->
                        val active = sortMode == mode
                        Surface(
                            onClick = {
                                if (active) sortAscending = !sortAscending
                                else {
                                    sortModeName = mode.name
                                    sortAscending = true
                                }
                            },
                            shape = MaterialTheme.shapes.medium,
                            color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                if (active) Text(if (sortAscending) "↑" else "↓", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            },
            confirmButton = { NativeTextButton(onClick = { sortDialogOpen = false }) { Text("OK") } },
        )
    }

    subIntervalDialog?.let { sub ->
        AlertDialog(
            onDismissRequest = { subIntervalDialog = null },
            title = { Text(sub.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(subscriptionSummary(context, sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (ru) "Автообновление" else "Auto-refresh", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Switch(checked = sub.autoRefresh, onCheckedChange = { actions.toggleSubscriptionAutoRefresh(sub); subIntervalDialog = null })
                    }
                    Text(if (ru) "Интервал обновления" else "Refresh interval", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (interval in SubscriptionInterval.entries) {
                            FilterChip(
                                selected = sub.interval == interval,
                                onClick = { actions.setSubscriptionInterval(sub, interval); subIntervalDialog = null },
                                label = { Text("${interval.hours}${if (ru) "ч" else "h"}") },
                            )
                        }
                    }
                }
            },
            confirmButton = { NativeTextButton(onClick = { subIntervalDialog = null }) { Text("OK") } },
        )
    }

    editingProfile?.let { target ->
        ProfileEditorDialog(
            profile = target,
            onSave = { title, proto, link -> actions.saveManualProfile(target, title, proto, link) },
            onDismiss = { editingProfile = null },
        )
    }

    infoProfile?.let { target ->
        ServerInfoDialog(
            profile = target,
            selected = target.id == state.profiles.selectedId,
            probe = state.probeResults[target],
            ru = ru,
            onOpenDetails = { onOpenDetails(target) },
            onDismiss = { infoProfile = null },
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
        val selected = state.profiles.selectedId == profile.id

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            NativeSurface(Modifier.fillMaxWidth()) {
                val region = remember(profile.name) { ServerRegionDetector.detect(profile.name) }
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        NativeOutboundCountryBadge(region?.code.orEmpty(), size = 44.dp, organization = profile.name)
                        Column(Modifier.weight(1f)) {
                            Text(profile.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(profile.protocol.label + (endpoint?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Text(ConnectionDiagnostics.probe(probe), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NativeButton(
                            onClick = { if (state.probing) actions.cancelProbes() else actions.testServer(profile) },
                            modifier = Modifier.weight(1f),
                        ) { Text(if (state.probing) (if (ru) "Остановить" else "Stop") else (if (ru) "Проверить" else "Test")) }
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
                        Text("VetroffProxy v0.1.7", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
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

/** Exact Material 3 port of hiddify-app's NativeDiagnosticsScreen (6-stage check pipeline + Download speed test + Report preview). */
@Composable
internal fun DiagnosticsScreen(
    state: VetroffUiState,
    actions: VetroffActions,
    onOpenLogs: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    val scheme = MaterialTheme.colorScheme
    val motion = LocalVetroffMotionEnabled.current
    val profile = state.activeOrSelectedProfile
    var historyDialog by remember { mutableStateOf(false) }
    var reportPreviewOpen by remember { mutableStateOf(false) }

    val fallbackReport = remember(state.versionName, state.status, state.networkStatusText, profile, state.appliedParameters, state.diagnosticReport) {
        state.diagnosticReport.ifBlank {
            listOf(
                "VetrOFF Client ${state.versionName} (${state.versionCode})",
                "VPN: ${state.status.name}",
                "Network: ${state.networkStatusText}",
                "Protocol: ${profile?.protocol?.label ?: "—"}",
                "TUN: ${state.appliedParameters ?: "—"}",
            ).joinToString("\n")
        }
    }

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(
            title = if (ru) "Диагностика" else "Diagnostics",
            onBack = onBack,
            actions = {
                IconButton(onClick = { reportPreviewOpen = true }) {
                    Icon(painterResource(R.drawable.native_report_share), contentDescription = if (ru) "Отчёт" else "Report")
                }
            },
        )
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. Automated 6-Stage Diagnostic Pipeline Card
            NativeSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        NativeIconBadge(R.drawable.home_health)
                        Column(Modifier.weight(1f)) {
                            Text(if (ru) "Комплексная проверка" else "Full connection check", style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (ru) "Сеть Android → DNS → Профиль → Сервер → VPN → Интернет"
                                else "Network → DNS → Profile → Server → VPN → Internet",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (state.diagnosticBusy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    NativeButton(
                        onClick = actions::runFullDiagnostics,
                        enabled = !state.diagnosticBusy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(painterResource(R.drawable.native_diagnostic_play), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (state.diagnosticBusy) (if (ru) "Выполняется проверка…" else "Running diagnostics…")
                            else (if (ru) "Запустить диагностику" else "Run diagnostics"),
                        )
                    }
                    if (state.diagnosticChecks.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.diagnosticChecks.forEachIndexed { idx, check ->
                                AnimatedVisibility(
                                    visible = true,
                                    enter = fadeIn(tween(if (motion) 180 else 0, delayMillis = if (motion) idx * 40 else 0)) +
                                        slideInVertically(tween(if (motion) 180 else 0)) { it / 5 },
                                ) {
                                    DiagnosticCheckRow(check, ru)
                                }
                            }
                        }
                    }
                }
            }

            // 2. Download Speed Test & Active Tunnel Check Card
            NativeSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        NativeIconBadge(R.drawable.native_proxy_speedometer)
                        Column(Modifier.weight(1f)) {
                            Text(if (ru) "Тест скорости загрузки" else "Download speed test", style = MaterialTheme.typography.titleMedium)
                            Text(
                                when {
                                    state.speedTestBusy -> if (ru) "Измерение скорости через VPN (до 5 МБ)…" else "Measuring download via VPN (up to 5 MB)…"
                                    state.speedTestMbps != null -> if (ru) "Средняя скорость через туннель" else "Average tunnel throughput"
                                    state.speedTestFailed -> if (ru) "Не удалось измерить скорость" else "Speed test failed"
                                    state.status != ConnectionStatus.READY -> if (ru) "Подключите VPN для запуска теста" else "Connect VPN to run speed test"
                                    else -> if (ru) "Cloudflare 5 МБ через активное ядро" else "Cloudflare 5 MB through active core"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (state.speedTestFailed) scheme.error else scheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (state.speedTestBusy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    state.speedTestMbps?.let { mbps ->
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                mbps,
                                style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.Bold,
                                color = scheme.primary,
                            )
                            Text(
                                "Mbps",
                                style = MaterialTheme.typography.titleSmall,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 4.dp),
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.speedTestBusy) {
                            NativeOutlinedButton(onClick = actions::cancelSpeedTest, modifier = Modifier.weight(1f)) {
                                Text(if (ru) "Отмена" else "Cancel")
                            }
                        } else {
                            NativeButton(
                                onClick = actions::runSpeedTest,
                                enabled = state.status == ConnectionStatus.READY && profile?.protocol != Protocol.VETROFF,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(if (ru) "Тест скорости" else "Speed test")
                            }
                        }
                        if (profile != null && profile.protocol != Protocol.VETROFF) {
                            NativeOutlinedButton(
                                onClick = actions::checkActiveInternet,
                                enabled = state.status == ConnectionStatus.READY && !state.checkingInternet,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(if (state.checkingInternet) "…" else (if (ru) "HTTPS 204" else "HTTPS 204"))
                            }
                        }
                    }
                    if (state.internetResult != null) {
                        Text(
                            ConnectionDiagnostics.internet(state.internetResult),
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 3. Live System & TUN Details
            DiagCard(if (ru) "Состояние VPN" else "VPN state", state.status.name)
            DiagCard(if (ru) "Сеть Android" else "Android network", state.networkStatusText)
            DiagCard(if (ru) "Профиль" else "Profile", profile?.let { "${it.name} · ${it.protocol.label}" } ?: "—")
            DiagCard(if (ru) "Параметры TUN" else "Applied TUN", state.appliedParameters ?: (if (ru) "Туннель не запущен" else "Not running"))
            if (profile?.protocol == Protocol.VETROFF && !state.vetroffStatusJson.isNullOrBlank() && state.vetroffStatusJson != "{}") {
                DiagCard("VetroffProxy AAR", state.vetroffStatusJson)
            }

            // 4. History, Logs & Report Preview Links
            NativeSurface(Modifier.fillMaxWidth()) {
                Column {
                    NativeSettingsLink(
                        title = if (ru) "Предпросмотр и отправка отчёта" else "Preview & share report",
                        icon = R.drawable.native_report_share,
                        summary = if (ru) "Обезличенный отчёт без ссылок и паролей" else "Sanitized report without secrets",
                        onClick = { reportPreviewOpen = true },
                    )
                    HorizontalDivider(Modifier.padding(start = 74.dp), color = scheme.outlineVariant.copy(alpha = 0.4f))
                    NativeSettingsLink(
                        title = if (ru) "История проверок" else "Check history",
                        icon = R.drawable.native_history,
                        summary = "${state.checkHistory.size} / 20",
                        onClick = { historyDialog = true },
                    )
                    HorizontalDivider(Modifier.padding(start = 74.dp), color = scheme.outlineVariant.copy(alpha = 0.4f))
                    NativeSettingsLink(
                        title = if (ru) "Журнал подключения" else "Connection logs",
                        icon = R.drawable.settings_description,
                        summary = "${state.logs.size}",
                        onClick = onOpenLogs,
                    )
                }
            }
        }
    }

    if (reportPreviewOpen) {
        AlertDialog(
            onDismissRequest = { reportPreviewOpen = false },
            title = { Text(if (ru) "Диагностический отчёт" else "Diagnostic report") },
            text = {
                SelectionContainer {
                    Text(
                        fallbackReport,
                        modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    )
                }
            },
            confirmButton = {
                NativeTextButton(onClick = {
                    reportPreviewOpen = false
                    actions.shareDiagnosticReport(fallbackReport)
                }) { Text(if (ru) "Поделиться" else "Share") }
            },
            dismissButton = {
                Row {
                    NativeTextButton(onClick = {
                        actions.copySensitive("Diagnostic Report", fallbackReport)
                    }) { Text(if (ru) "Копировать" else "Copy") }
                    NativeTextButton(onClick = { reportPreviewOpen = false }) { Text(if (ru) "Закрыть" else "Close") }
                }
            },
        )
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
private fun DiagnosticCheckRow(item: DiagnosticCheckItem, ru: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.medium, color = scheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (item.outcome) {
                DiagnosticOutcome.PASSED -> Icon(painterResource(R.drawable.native_check), null, Modifier.size(20.dp), tint = Color(0xFF4CAF50))
                DiagnosticOutcome.FAILED -> Icon(painterResource(R.drawable.privacy_error), null, Modifier.size(20.dp), tint = scheme.error)
                DiagnosticOutcome.SKIPPED -> Box(Modifier.size(12.dp).background(scheme.outline, CircleShape))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (ru) item.titleRu else item.titleEn, style = MaterialTheme.typography.titleSmall)
                Text(if (ru) item.detailRu else item.detailEn, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DiagCard(title: String, value: String) {
    NativeSurface(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            SelectionContainer { Text(value, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

/** Exact Material 3 port of hiddify-app's NativeLogsScreen (Inline Search + Level dropdown + 3-dot Share/Export/Diagnostics menu). */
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
        }.reversed()
    }
    val selectedLevelTitle = levelFilter?.let { n -> TunnelLog.Level.entries.firstOrNull { it.name == n }?.title }
        ?: (if (ru) "Все" else "All")

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(
            title = if (ru) "Журнал" else "Logs",
            onBack = onBack,
            actions = {
                IconButton(onClick = actions::toggleLogsPaused) {
                    Icon(painterResource(if (state.logsPaused) R.drawable.native_log_play else R.drawable.native_log_pause), contentDescription = "Pause")
                }
                IconButton(onClick = actions::clearLogs) {
                    Icon(painterResource(R.drawable.native_log_clear), contentDescription = "Clear")
                }
                Box {
                    IconButton(onClick = { moreMenuOpen = true }) {
                        Icon(painterResource(R.drawable.settings_more), contentDescription = "More")
                    }
                    DropdownMenu(expanded = moreMenuOpen, onDismissRequest = { moreMenuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(if (ru) "Поделиться журналом" else "Share logs") },
                            enabled = matching.isNotEmpty(),
                            onClick = {
                                moreMenuOpen = false
                                actions.shareLogs(matching.reversed().joinToString("\n") { it.text() })
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(if (ru) "Сохранить в файл" else "Export to file") },
                            enabled = matching.isNotEmpty(),
                            onClick = {
                                moreMenuOpen = false
                                actions.exportLogs(matching.reversed().joinToString("\n") { it.text() })
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(if (ru) "Копировать видимое" else "Copy visible") },
                            enabled = matching.isNotEmpty(),
                            onClick = {
                                moreMenuOpen = false
                                actions.copySensitive("VetrOFF Logs", matching.reversed().joinToString("\n") { it.text() })
                            },
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(if (ru) "Открыть диагностику" else "Open diagnostics") },
                            onClick = {
                                moreMenuOpen = false
                                onOpenDiagnostics()
                            },
                        )
                    }
                }
            },
        )
        Column(Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Inline Search + Level Dropdown row (matching hiddify-app NativeLogsScreen)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(if (ru) "Поиск в журнале…" else "Search logs…") },
                    leadingIcon = { Icon(painterResource(R.drawable.native_search), null, Modifier.size(20.dp)) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                )
                Box {
                    NativeOutlinedButton(onClick = { levelMenuOpen = true }) {
                        Text(selectedLevelTitle)
                        Icon(painterResource(R.drawable.native_drop_down), null, Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = levelMenuOpen, onDismissRequest = { levelMenuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(if (ru) "Все уровни" else "All levels") },
                            trailingIcon = { if (levelFilter == null) Icon(painterResource(R.drawable.native_check), null, Modifier.size(18.dp)) },
                            onClick = { levelFilter = null; levelMenuOpen = false },
                        )
                        for (lvl in TunnelLog.Level.entries) {
                            DropdownMenuItem(
                                text = { Text(lvl.title) },
                                trailingIcon = { if (levelFilter == lvl.name) Icon(painterResource(R.drawable.native_check), null, Modifier.size(18.dp)) },
                                onClick = { levelFilter = lvl.name; levelMenuOpen = false },
                            )
                        }
                    }
                }
            }

            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = sourceFilter == null, onClick = { sourceFilter = null }, label = { Text(if (ru) "Все" else "All") })
                for (src in TunnelLog.Source.entries) {
                    FilterChip(selected = sourceFilter == src.name, onClick = { sourceFilter = src.name }, label = { Text(src.title) })
                }
            }

            if (matching.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        if (ru) "Записей пока нет" else "No log entries yet",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 20.dp),
                ) {
                    items(matching) { entry ->
                        val tone = when (entry.level) {
                            TunnelLog.Level.ERROR -> MaterialTheme.colorScheme.error
                            TunnelLog.Level.WARN -> Color(0xFFF2B84B)
                            TunnelLog.Level.DEBUG -> MaterialTheme.colorScheme.onSurfaceVariant
                            TunnelLog.Level.INFO -> MaterialTheme.colorScheme.primary
                        }
                        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                "${entry.time} · [${entry.source.title}] · ${entry.level.title}",
                                style = MaterialTheme.typography.labelSmall,
                                color = tone,
                                fontWeight = FontWeight.Bold,
                            )
                            SelectionContainer {
                                Text(entry.message, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    }
                }
            }
        }
    }
}

/** Exact Material 3 port of hiddify-app's NativeAboutScreen (Copy App Info menu + clean ListItem links with native_about_open). */
@Composable
internal fun AboutScreen(
    state: VetroffUiState,
    actions: VetroffActions,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    var menuOpen by remember { mutableStateOf(false) }
    var coresDialog by remember { mutableStateOf(false) }
    var licensesDialog by remember { mutableStateOf(false) }
    var viewingLicense by remember { mutableStateOf<Pair<String, String>?>(null) }

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(
            title = if (ru) "О приложении" else "About",
            onBack = onBack,
            actions = {
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(painterResource(R.drawable.settings_more), contentDescription = "Menu")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(if (ru) "Копировать информацию о приложении" else "Copy app info") },
                            onClick = { menuOpen = false; actions.copyAppInfo() },
                        )
                    }
                }
            },
        )
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            NativeSurface(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.vetroff_app_logo), null, Modifier.size(60.dp))
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text("VetrOFF Client", style = MaterialTheme.typography.headlineSmall)
                        Text("${state.versionName} (${state.versionCode})", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("VetroffProxy · NaiveProxy · Sudoku · Hysteria2 · Mieru", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            // Update card
            NativeSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (ru) "Обновления" else "Updates", style = MaterialTheme.typography.titleMedium)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf(
                            ReleaseChannel.STABLE to (if (ru) "Стабильные" else "Stable"),
                            ReleaseChannel.PRERELEASE to (if (ru) "Предварительные" else "Pre-releases"),
                        ).forEachIndexed { idx, (ch, label) ->
                            SegmentedButton(
                                selected = state.releaseChannel == ch,
                                onClick = { actions.setReleaseChannel(ch) },
                                shape = SegmentedButtonDefaults.itemShape(idx, 2),
                                label = { Text(label) },
                            )
                        }
                    }
                    val updateText = when (val res = state.updateResult) {
                        null -> if (state.checkingUpdate) (if (ru) "Проверка…" else "Checking…") else (if (ru) "Проверить обновления" else "Check for updates")
                        is AppUpdates.Result.Available -> (if (ru) "Доступна версия " else "Available: ") + res.release.version
                        AppUpdates.Result.UpToDate -> if (ru) "Установлена последняя версия" else "Up to date"
                        AppUpdates.Result.NoReleases -> if (ru) "Опубликованных релизов нет" else "No releases found"
                        AppUpdates.Result.Failed -> if (ru) "Ошибка проверки" else "Check failed"
                    }
                    NativeButton(
                        onClick = {
                            when (val res = state.updateResult) {
                                is AppUpdates.Result.Available -> actions.openUrl(res.release.page)
                                else -> actions.checkForUpdates()
                            }
                        },
                        enabled = !state.checkingUpdate,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(updateText) }
                }
            }

            NativeSurface(Modifier.fillMaxWidth()) {
                Column {
                    NativeSettingsLink(
                        title = if (ru) "Встроенные ядра (5)" else "Bundled cores (5)",
                        icon = R.drawable.native_flash,
                        summary = state.bundledCores.joinToString(" · ") { it.first }.ifEmpty { "cores.lock.json" },
                        onClick = { coresDialog = true },
                    )
                    HorizontalDivider(Modifier.padding(start = 74.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    NativeSettingsLink(
                        title = if (ru) "Лицензии компонентов" else "Open-source licenses",
                        icon = R.drawable.settings_description,
                        summary = "${state.licenses.size}",
                        onClick = { licensesDialog = true },
                    )
                    HorizontalDivider(Modifier.padding(start = 74.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    AboutExternalLinkRow(
                        title = if (ru) "Исходный код на GitHub" else "Source code on GitHub",
                        summary = "github.com/SawaMEN/VetrOFF-Client",
                        onClick = { actions.openUrl("https://github.com/SawaMEN/VetrOFF-Client") },
                    )
                    HorizontalDivider(Modifier.padding(start = 18.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    AboutExternalLinkRow(
                        title = if (ru) "Релизы и сборки" else "Releases",
                        summary = "github.com/SawaMEN/VetrOFF-Client/releases",
                        onClick = { actions.openUrl("https://github.com/SawaMEN/VetrOFF-Client/releases") },
                    )
                    HorizontalDivider(Modifier.padding(start = 18.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    AboutExternalLinkRow(
                        title = if (ru) "Сообщить о проблеме" else "Report an issue",
                        summary = "github.com/SawaMEN/VetrOFF-Client/issues",
                        onClick = { actions.openUrl("https://github.com/SawaMEN/VetrOFF-Client/issues") },
                    )
                }
            }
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
private fun AboutExternalLinkRow(
    title: String,
    summary: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 62.dp)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(
            painterResource(R.drawable.native_about_open),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
