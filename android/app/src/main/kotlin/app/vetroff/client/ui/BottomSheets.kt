package app.vetroff.client.ui

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.vetroff.client.AppLocale
import app.vetroff.client.ProfileQr
import app.vetroff.client.R
import app.vetroff.client.core.ConnectionStatus
import app.vetroff.client.core.LanProxyConfig
import app.vetroff.client.core.Profile
import app.vetroff.client.core.ProfileForm
import app.vetroff.client.core.ProfileTransfer
import app.vetroff.client.core.Protocol
import app.vetroff.client.core.ServerOrder
import app.vetroff.client.core.ServerProbeResult
import app.vetroff.client.core.ServerRegionDetector
import app.vetroff.client.core.SubscriptionImport
import app.vetroff.client.core.listServers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Exact Material 3 port of hiddify-app's NativeAddProfileSheet (4 tiles + manual subscription/profile form). */
@Composable
internal fun AddProfileSheet(
    state: VetroffUiState,
    actions: VetroffActions,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    var manual by rememberSaveable { mutableStateOf(false) }
    var isSubscription by rememberSaveable { mutableStateOf(true) }
    var name by rememberSaveable { mutableStateOf("") }
    var raw by rememberSaveable { mutableStateOf("") }
    var selectedProto by rememberSaveable { mutableStateOf(Protocol.VETROFF.name) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val busy = state.readingDocument

    NativeModalSheet(onDismissRequest = onDismiss, sheetMaxWidth = 460.dp) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 20.dp),
        ) {
            if (busy) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 40.dp, vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(if (ru) "Загрузка…" else "Loading…", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(16.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            } else if (!manual) {
                Text(
                    if (ru) "Добавить профиль" else "Add profile",
                    Modifier.padding(horizontal = 20.dp),
                    style = MaterialTheme.typography.titleLarge,
                )
                Spacer(Modifier.height(14.dp))
                BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    val tileSize = ((maxWidth - 36.dp) / 4).coerceAtLeast(68.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        AddSourceTile(
                            label = if (ru) "Буфер" else "Clipboard",
                            icon = R.drawable.native_clipboard,
                            height = tileSize,
                            modifier = Modifier.weight(1f),
                        ) {
                            onDismiss()
                            actions.importFromClipboard()
                        }
                        AddSourceTile(
                            label = if (ru) "Файл" else "File",
                            icon = R.drawable.native_file,
                            height = tileSize,
                            modifier = Modifier.weight(1f),
                        ) {
                            onDismiss()
                            actions.importFromFile()
                        }
                        AddSourceTile(
                            label = "QR-код",
                            icon = R.drawable.native_qr,
                            height = tileSize,
                            modifier = Modifier.weight(1f),
                        ) {
                            onDismiss()
                            actions.launchQrScanner()
                        }
                        AddSourceTile(
                            label = if (ru) "Вручную" else "Manual",
                            icon = R.drawable.native_add,
                            height = tileSize,
                            modifier = Modifier.weight(1f),
                        ) {
                            manual = true
                            errorText = null
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    if (ru) "Поддерживаются: vetroff://, naive+https://, naive+quic://, sudoku://, hysteria2://, hy2://, Mieru JSON и HTTPS-подписки."
                    else "Supported: vetroff://, naive+https://, naive+quic://, sudoku://, hysteria2://, hy2://, Mieru JSON & HTTPS subscriptions.",
                    Modifier.padding(horizontal = 20.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (ru) "Добавить вручную" else "Manual entry",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    NativeTextButton(onClick = { manual = false; errorText = null }) {
                        Text(if (ru) "Назад" else "Back")
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = isSubscription,
                        onClick = { isSubscription = true; errorText = null },
                        label = { Text(if (ru) "HTTPS-подписка" else "HTTPS Subscription") },
                    )
                    FilterChip(
                        selected = !isSubscription,
                        onClick = { isSubscription = false; errorText = null },
                        label = { Text(if (ru) "Один профиль" else "Single Profile") },
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    label = { Text(if (ru) "Название" else "Name") },
                    singleLine = true,
                )
                if (!isSubscription) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (proto in Protocol.entries) {
                            FilterChip(
                                selected = selectedProto == proto.name,
                                onClick = { selectedProto = proto.name; errorText = null },
                                label = { Text(proto.label) },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = raw,
                    onValueChange = { raw = it; errorText = null },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    label = {
                        Text(
                            if (isSubscription) (if (ru) "HTTPS-ссылка подписки" else "HTTPS subscription URL")
                            else (if (ru) "Ссылка или JSON Mieru" else "Link or Mieru JSON")
                        )
                    },
                    maxLines = if (isSubscription) 2 else 6,
                    isError = errorText != null,
                    supportingText = errorText?.let { msg -> { Text(msg) } },
                )
                Spacer(Modifier.height(16.dp))
                NativeButton(
                    onClick = {
                        val trimmed = raw.trim()
                        if (isSubscription) {
                            if (trimmed.length > 65536 || !SubscriptionImport.acceptsUrl(trimmed)) {
                                errorText = if (ru) "Введите корректную HTTPS-ссылку" else "Enter a valid HTTPS URL"
                            } else {
                                onDismiss()
                                actions.addSubscription(name.trim().ifEmpty { if (ru) "Подписка" else "Subscription" }, trimmed)
                            }
                        } else {
                            val proto = Protocol.entries.firstOrNull { it.name == selectedProto } ?: Protocol.VETROFF
                            val link = if (proto == Protocol.MIERU && trimmed.startsWith("mierus://")) {
                                app.vetroff.client.core.MieruLink.toJson(trimmed)
                            } else trimmed
                            if (link == null || !proto.accepts(link)) {
                                errorText = if (ru) "Некорректная конфигурация ${proto.label}" else "Invalid ${proto.label} config"
                            } else {
                                onDismiss()
                                actions.saveManualProfile(null, name.trim().ifEmpty { proto.label }, proto, link)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                ) {
                    Text(if (isSubscription) (if (ru) "Загрузить подписку" else "Load subscription") else (if (ru) "Сохранить профиль" else "Save profile"))
                }
            }
        }
    }
}

@Composable
private fun AddSourceTile(label: String, icon: Int, height: Dp, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = height),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(
            Modifier.padding(horizontal = 6.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(painterResource(icon), null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 2, textAlign = TextAlign.Center)
        }
    }
}

/** Quick Profiles switcher modal sheet right from Home. */
@Composable
internal fun ProfilesSheet(
    state: VetroffUiState,
    actions: VetroffActions,
    onOpenDetails: (Profile) -> Unit,
    onOpenAdd: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    var search by rememberSaveable { mutableStateOf("") }
    val groups = remember(state.profiles, search) { state.profiles.profileGroups(search) }

    NativeModalSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (ru) "Профили" else "Profiles", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                if (state.profiles.subscriptions.isNotEmpty()) {
                    IconButton(onClick = actions::refreshAllSubscriptions, enabled = state.canRefreshSubscriptions) {
                        Icon(painterResource(R.drawable.native_refresh), contentDescription = "Refresh all")
                    }
                }
                IconButton(onClick = { onDismiss(); onOpenAdd() }, enabled = state.editable) {
                    Icon(painterResource(R.drawable.home_add), contentDescription = "Add")
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(if (ru) "Поиск профилей или подписок…" else "Search profiles…") },
                leadingIcon = { Icon(painterResource(R.drawable.native_search), null, Modifier.size(20.dp)) },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
            )
            Spacer(Modifier.height(12.dp))
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (groups.isEmpty()) {
                    Text(
                        if (ru) "Профили не найдены" else "No profiles found",
                        Modifier.padding(vertical = 24.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                for (group in groups) {
                    val sub = group.subscription
                    Text(
                        sub?.let { "${it.name} (${group.serverCount})" } ?: (if (ru) "Локальные профили" else "Local profiles"),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                    )
                    group.profiles.firstOrNull { !it.removedFromSubscription }?.let { anchor ->
                        AutomaticServerRow(state, anchor, ru) {
                            onDismiss()
                            actions.selectProfile(anchor, automatic = true)
                        }
                    }
                    for (profile in group.profiles) {
                        val selected = state.isSelected(profile)
                        val region = ServerRegionDetector.detect(profile.name)
                        Surface(
                            onClick = {
                                onDismiss()
                                actions.selectProfile(profile)
                            },
                            shape = MaterialTheme.shapes.medium,
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            else MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            ),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (region != null) {
                                    Text(region.flag, style = MaterialTheme.typography.titleMedium)
                                    Spacer(Modifier.width(10.dp))
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(profile.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(profile.protocol.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (selected) {
                                    Icon(painterResource(R.drawable.native_check), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(4.dp))
                                }
                                IconButton(onClick = { onDismiss(); onOpenDetails(profile) }) {
                                    Icon(painterResource(R.drawable.native_info), contentDescription = "Details", Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AutomaticServerRow(state: VetroffUiState, anchor: Profile, ru: Boolean, onClick: () -> Unit) {
    val selected = state.isAutomaticGroup(anchor)
    val scheme = MaterialTheme.colorScheme
    val active = state.activeOrSelectedProfile?.takeIf { selected && state.status == ConnectionStatus.READY }
    val group = state.profiles.subscriptions.firstOrNull { it.id == anchor.subscription }?.name
        ?: if (ru) "Локальные профили" else "Local profiles"
    Surface(
        onClick = onClick,
        enabled = !state.busy,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) scheme.primaryContainer.copy(alpha = 0.55f) else scheme.surfaceContainer,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp,
            if (selected) scheme.primary else scheme.outlineVariant.copy(alpha = 0.4f)),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NativeIconBadge(R.drawable.privacy_auto)
            Column(Modifier.weight(1f)) {
                Text(if (ru) "Автовыбор" else "Automatic", fontWeight = FontWeight.SemiBold)
                Text(active?.name ?: group, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val latency = active?.let { state.probeResults[it] as? ServerProbeResult.Success }
            if (latency != null) {
                Text(if (ru) "${latency.millis} мс" else "${latency.millis} ms", style = MaterialTheme.typography.labelMedium)
            }
            if (selected) Icon(painterResource(R.drawable.native_check), if (ru) "Выбрано" else "Selected", tint = scheme.primary)
        }
    }
}

/** Automatic and fixed connections are mutually exclusive choices. */
@Composable
internal fun ServersSheet(
    state: VetroffUiState,
    actions: VetroffActions,
    onOpenDetails: (Profile) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    var search by rememberSaveable { mutableStateOf("") }
    var protoFilter by rememberSaveable { mutableStateOf<String?>(null) }
    val activeFilter = protoFilter?.let { name -> Protocol.entries.firstOrNull { it.name == name } }
    val visible = remember(state.profiles.entries, search, state.serverOrder, state.probeResults, activeFilter) {
        listServers(state.profiles.entries, search, state.serverOrder, state.probeResults, activeFilter)
    }
    DisposableEffect(actions, visible) {
        actions.setVisibleServers(visible)
        onDispose { actions.setVisibleServers(emptyList()) }
    }

    NativeModalSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (ru) "Серверы" else "Servers", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = {
                    val next = ServerOrder.entries[(state.serverOrder.ordinal + 1) % ServerOrder.entries.size]
                    actions.setServerOrder(next)
                }) {
                    Icon(painterResource(R.drawable.native_outbound_sort), contentDescription = "Sort")
                }
            }
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(if (ru) "Поиск по имени, протоколу или региону (DE, NL…)" else "Search name, protocol, region…") },
                leadingIcon = { Icon(painterResource(R.drawable.native_search), null, Modifier.size(20.dp)) },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = protoFilter == null,
                    onClick = { protoFilter = null },
                    label = { Text(if (ru) "Все (${state.profiles.entries.size})" else "All (${state.profiles.entries.size})") },
                )
                for (proto in Protocol.entries) {
                    val count = state.profiles.entries.count { it.protocol == proto }
                    if (count > 0) {
                        FilterChip(
                            selected = protoFilter == proto.name,
                            onClick = { protoFilter = proto.name },
                            label = { Text("${proto.label} ($count)") },
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    if (state.testingBatch) (if (ru) "Проверка: ${state.probeCompleted}/${state.probeTotal}" else "Testing: ${state.probeCompleted}/${state.probeTotal}")
                    else (if (ru) "Показано: ${visible.size}" else "Shown: ${visible.size}"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                NativeTextButton(
                    onClick = { if (state.testingBatch) actions.cancelProbes() else actions.testServers(visible) },
                    enabled = state.testingBatch || visible.isNotEmpty(),
                ) {
                    Text(if (state.testingBatch) (if (ru) "Стоп" else "Stop") else (if (ru) "Проверить все" else "Test all"))
                }
                NativeTextButton(
                    onClick = { actions.chooseFastestServer(visible) },
                    enabled = !state.choosingFastest && !state.busy && visible.any { !it.removedFromSubscription },
                ) {
                    Text(if (ru) "Самый быстрый" else "Fastest")
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(Modifier.height(8.dp))
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.activeOrSelectedProfile?.let { anchor ->
                    AutomaticServerRow(state, anchor, ru) {
                        onDismiss()
                        actions.selectProfile(anchor, automatic = true)
                    }
                }
                for (profile in visible) {
                    val selected = state.isSelected(profile)
                    val probe = state.probeResults[profile]
                    val region = ServerRegionDetector.detect(profile.name)
                    val scheme = MaterialTheme.colorScheme
                    Surface(
                        onClick = {
                            onDismiss()
                            actions.selectProfile(profile)
                        },
                        shape = MaterialTheme.shapes.medium,
                        color = if (selected) scheme.primaryContainer.copy(alpha = 0.55f) else scheme.surfaceContainer,
                        border = BorderStroke(
                            if (selected) 1.5.dp else 1.dp,
                            if (selected) scheme.primary else scheme.outlineVariant.copy(alpha = 0.4f),
                        ),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = scheme.primary.copy(alpha = 0.12f),
                                modifier = Modifier.size(38.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        region?.flag?.takeIf { it.isNotEmpty() } ?: profile.protocol.label.take(2).uppercase(),
                                        style = if (region != null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelMedium,
                                        color = scheme.primary,
                                    )
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(profile.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    profile.protocol.label + (region?.let { " · ${it.code}" } ?: "") +
                                        if (state.automatic && profile.id == state.activeProfileId) (if (ru) " · Активен" else " · Active") else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                            if (selected) Icon(painterResource(R.drawable.native_check), if (ru) "Выбрано" else "Selected",
                                Modifier.size(20.dp), tint = scheme.primary)
                            when (probe) {
                                is ServerProbeResult.Success -> {
                                    val tone = when {
                                        probe.millis < 150 -> Color(0xFF4CAF50)
                                        probe.millis < 400 -> Color(0xFFF2B84B)
                                        else -> scheme.error
                                    }
                                    Surface(shape = RoundedCornerShape(10.dp), color = tone.copy(alpha = 0.15f)) {
                                        Text(if (ru) "${probe.millis} мс" else "${probe.millis} ms", Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = tone)
                                    }
                                }
                                ServerProbeResult.Running -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                ServerProbeResult.Failed -> Text(if (ru) "Сбой" else "Fail", style = MaterialTheme.typography.labelSmall, color = scheme.error)
                                null -> Unit
                            }
                            IconButton(onClick = { actions.testServer(profile) }, enabled = probe != ServerProbeResult.Running) {
                                Icon(painterResource(R.drawable.native_flash), contentDescription = "Ping", Modifier.size(20.dp), tint = scheme.primary)
                            }
                            IconButton(onClick = { onDismiss(); onOpenDetails(profile) }) {
                                Icon(painterResource(R.drawable.native_info), contentDescription = "Info", Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Exact Material 3 port of hiddify-app's NativeQuickSettingsSheet. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickSettingsSheet(
    state: VetroffUiState,
    actions: VetroffActions,
    onNavigate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    val scheme = MaterialTheme.colorScheme
    var qrUrl by remember { mutableStateOf<String?>(null) }

    NativeModalSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(if (ru) "Быстрые настройки" else "Quick settings", style = MaterialTheme.typography.titleLarge)

            // State-dependent VPN action buttons
            val active = state.activeOrSelectedProfile
            if (state.status == ConnectionStatus.READY && active != null && !state.alwaysOn) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NativeButton(
                        onClick = { onDismiss(); actions.reconnectActive() },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(painterResource(R.drawable.native_refresh), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (ru) "Переподключить" else "Reconnect")
                    }
                    NativeOutlinedButton(
                        onClick = { onDismiss(); onNavigate(PAGE_DIAGNOSTICS) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(painterResource(R.drawable.home_health), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (ru) "Проверка" else "Check")
                    }
                }
            }

            // LAN / Wi-Fi Sharing Card (matches NativeQuickSettingsSheet)
            NativeSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(painterResource(R.drawable.native_quick_share), null, Modifier.size(24.dp), tint = scheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text(if (ru) "Раздача по Wi-Fi / LAN" else "Share over Wi-Fi / LAN", style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (state.lanConfig.enabled) "SOCKS5 / HTTP · :${state.lanConfig.port}"
                                else (if (ru) "Выключена" else "Disabled"),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = state.lanConfig.enabled,
                            enabled = state.editable,
                            onCheckedChange = { enabled ->
                                val next = if (enabled && state.lanConfig.password.isBlank()) {
                                    state.lanConfig.copy(enabled = true, password = java.util.UUID.randomUUID().toString().substring(0, 12))
                                } else state.lanConfig.copy(enabled = enabled)
                                actions.saveLanConfig(next)
                            },
                        )
                    }
                    if (state.lanConfig.enabled) {
                        val ip = state.detectedLanIp
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            NativeElevatedButton(
                                onClick = {
                                    if (LanProxyConfig.isLocalOnly(ip)) actions.toast(if (ru) "Подключитесь к Wi-Fi или точке доступа" else "Connect to Wi-Fi or hotspot")
                                    else actions.copySensitive("LAN", state.lanConfig.socksUrl(ip!!))
                                },
                            ) {
                                Icon(painterResource(R.drawable.native_quick_link), null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (ru) "Копировать" else "Copy link")
                            }
                            NativeElevatedButton(
                                onClick = {
                                    if (LanProxyConfig.isLocalOnly(ip)) actions.toast(if (ru) "Подключитесь к Wi-Fi или точке доступа" else "Connect to Wi-Fi or hotspot")
                                    else qrUrl = state.lanConfig.socksUrl(ip!!)
                                },
                            ) {
                                Icon(painterResource(R.drawable.native_quick_qr_code), null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("QR")
                            }
                            NativeOutlinedButton(onClick = { onDismiss(); onNavigate(PAGE_INBOUND) }) {
                                Text(if (ru) "Настроить" else "Configure")
                            }
                        }
                    }
                }
            }

            // Quick shortcuts list
            NativeSurface(Modifier.fillMaxWidth()) {
                Column {
                    NativeSettingsLink(
                        title = if (ru) "Цепочка прокси" else "Proxy chain",
                        icon = R.drawable.settings_webhook,
                        summary = if (state.chain.enabled) (if (ru) "Включена" else "Enabled") else (if (ru) "Одиночный сервер" else "Single hop"),
                        onClick = { onDismiss(); onNavigate(PAGE_CHAIN) },
                    )
                    HorizontalDivider(Modifier.padding(start = 74.dp), color = scheme.outlineVariant.copy(alpha = 0.45f))
                    NativeSettingsLink(
                        title = if (ru) "Туннель и MTU" else "Tunnel & MTU",
                        icon = R.drawable.settings_layers,
                        summary = "MTU ${state.tunnelSettings.mtu} · ${if (state.tunnelSettings.ipv6) "IPv4/IPv6" else "IPv4"}",
                        onClick = { onDismiss(); onNavigate(PAGE_TUNNEL) },
                    )
                    HorizontalDivider(Modifier.padding(start = 74.dp), color = scheme.outlineVariant.copy(alpha = 0.45f))
                    NativeSettingsLink(
                        title = "DNS",
                        icon = R.drawable.settings_dns,
                        summary = state.tunnelSettings.dns4,
                        onClick = { onDismiss(); onNavigate(PAGE_DNS) },
                    )
                    HorizontalDivider(Modifier.padding(start = 74.dp), color = scheme.outlineVariant.copy(alpha = 0.45f))
                    NativeSettingsLink(
                        title = if (ru) "Журнал подключения" else "Logs",
                        icon = R.drawable.settings_description,
                        summary = "${state.logs.size}",
                        onClick = { onDismiss(); onNavigate(PAGE_LOGS) },
                    )
                }
            }
        }
    }
    qrUrl?.let { link ->
        QrCodeDialog(title = "LAN Proxy", data = link, onDismiss = { qrUrl = null })
    }
}

@Composable
internal fun ShareConfigSheet(
    target: ShareTarget,
    actions: VetroffActions,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    var showQr by remember { mutableStateOf(false) }
    val qrFits = target.data.toByteArray(Charsets.UTF_8).size <= 2953

    NativeModalSheet(onDismissRequest = onDismiss, sheetMaxWidth = 460.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(target.title, style = MaterialTheme.typography.titleLarge)
            Text(
                if (ru) "Конфигурация может содержать пароли и токены." else "Configuration may contain credentials.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            NativeButton(
                onClick = { actions.copySensitive(target.title, target.data); onDismiss() },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(painterResource(R.drawable.native_clipboard), null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (ru) "Скопировать" else "Copy")
            }
            NativeOutlinedButton(
                onClick = { actions.shareText(target.title, target.data); onDismiss() },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(painterResource(R.drawable.native_quick_share), null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (ru) "Отправить" else "Share")
            }
            NativeOutlinedButton(
                onClick = { showQr = true },
                enabled = qrFits,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(painterResource(R.drawable.native_qr), null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (ru) "Показать QR-код" else "Show QR code")
            }
            NativeOutlinedButton(
                onClick = { actions.exportConfigurationToFile(target); onDismiss() },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(painterResource(R.drawable.native_file), null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (ru) "Сохранить в файл" else "Save to file")
            }
        }
    }
    if (showQr) {
        QrCodeDialog(title = target.title, data = target.data, onDismiss = { showQr = false })
    }
}

@Composable
internal fun QrCodeDialog(title: String, data: String, onDismiss: () -> Unit) {
    var bitmap by remember(data) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(data) { mutableStateOf(false) }
    LaunchedEffect(data) {
        bitmap = withContext(Dispatchers.Default) { runCatching { ProfileQr.encode(data) }.getOrNull() }
        failed = bitmap == null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                bitmap?.let {
                    Image(it.asImageBitmap(), contentDescription = "QR", modifier = Modifier.size(230.dp))
                } ?: if (failed) Text("QR error", color = MaterialTheme.colorScheme.error)
                else CircularProgressIndicator()
            }
        },
        confirmButton = { NativeTextButton(onClick = onDismiss) { Text("OK") } },
    )
}

@Composable
internal fun ImportPreviewDialog(
    preview: ImportPreviewState,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    val counts = preview.additions.groupingBy { it.protocol }.eachCount()
    val summary = buildString {
        append(if (ru) "Новых профилей: ${preview.additions.size}" else "New profiles: ${preview.additions.size}")
        Protocol.entries.forEach { p -> counts[p]?.let { append("\n• ${p.label}: $it") } }
        append(if (ru) "\nДубликатов: ${preview.duplicates}" else "\nDuplicates: ${preview.duplicates}")
        if (preview.unrecognized > 0) append(if (ru) "\nПропущено: ${preview.unrecognized}" else "\nSkipped: ${preview.unrecognized}")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (ru) "Предпросмотр импорта" else "Import preview") },
        text = { Text(summary) },
        confirmButton = {
            if (preview.additions.isNotEmpty()) {
                NativeTextButton(onClick = onConfirm) { Text(if (ru) "Импортировать" else "Import") }
            }
        },
        dismissButton = {
            NativeTextButton(onClick = onDismiss) { Text(if (ru) "Отмена" else "Cancel") }
        },
    )
}

@Composable
internal fun ProfileEditorDialog(
    profile: Profile?,
    onSave: (String, Protocol, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    var name by rememberSaveable { mutableStateOf(profile?.name.orEmpty()) }
    var protoName by rememberSaveable { mutableStateOf((profile?.protocol ?: Protocol.VETROFF).name) }
    val proto = Protocol.entries.firstOrNull { it.name == protoName } ?: Protocol.VETROFF
    var raw by rememberSaveable { mutableStateOf(profile?.link.orEmpty()) }
    var structured by rememberSaveable {
        mutableStateOf(
            proto in setOf(Protocol.HYSTERIA, Protocol.NAIVE) &&
                (profile == null || ProfileForm.parseHysteria(profile.link) != null || ProfileForm.parseNaive(profile.link) != null)
        )
    }
    val hyInit = remember(profile) { profile?.takeIf { it.protocol == Protocol.HYSTERIA }?.let { ProfileForm.parseHysteria(it.link) } }
    var hyHost by rememberSaveable { mutableStateOf(hyInit?.host.orEmpty()) }
    var hyPort by rememberSaveable { mutableStateOf(hyInit?.port?.toString() ?: "443") }
    var hyAuth by rememberSaveable { mutableStateOf(hyInit?.auth.orEmpty()) }
    var hySni by rememberSaveable { mutableStateOf(hyInit?.sni.orEmpty()) }
    var hyObfs by rememberSaveable { mutableStateOf(hyInit?.obfs.orEmpty()) }
    var hyObfsPass by rememberSaveable { mutableStateOf(hyInit?.obfsPassword.orEmpty()) }
    var hyPin by rememberSaveable { mutableStateOf(hyInit?.pinSha256.orEmpty()) }
    var hyInsecure by rememberSaveable { mutableStateOf(hyInit?.insecure == true) }

    val naiveInit = remember(profile) { profile?.takeIf { it.protocol == Protocol.NAIVE }?.let { ProfileForm.parseNaive(it.link) } }
    var naiveQuic by rememberSaveable { mutableStateOf(naiveInit?.scheme == "naive+quic") }
    var naiveHost by rememberSaveable { mutableStateOf(naiveInit?.host.orEmpty()) }
    var naivePort by rememberSaveable { mutableStateOf(naiveInit?.port?.toString() ?: "443") }
    var naiveUser by rememberSaveable { mutableStateOf(naiveInit?.username.orEmpty()) }
    var naiveSni by rememberSaveable { mutableStateOf(naiveInit?.sni.orEmpty()) }
    var naivePass by rememberSaveable { mutableStateOf(naiveInit?.password.orEmpty()) }
    var err by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (profile == null) (if (ru) "Новый профиль" else "New profile") else (if (ru) "Редактировать профиль" else "Edit profile")) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(if (ru) "Название" else "Name") }, singleLine = true)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (p in Protocol.entries) {
                        FilterChip(selected = proto == p, onClick = { protoName = p.name; err = null }, label = { Text(p.label) })
                    }
                }
                if (proto == Protocol.HYSTERIA || proto == Protocol.NAIVE) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = structured, onCheckedChange = { structured = it })
                        Text(if (ru) "Конструктор по полям" else "Structured fields", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (proto == Protocol.HYSTERIA && structured) {
                    OutlinedTextField(hyHost, { hyHost = it }, Modifier.fillMaxWidth(), label = { Text("Host / IP") }, singleLine = true)
                    OutlinedTextField(hyPort, { hyPort = it }, Modifier.fillMaxWidth(), label = { Text("Port") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(hyAuth, { hyAuth = it }, Modifier.fillMaxWidth(), label = { Text("Auth password") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    OutlinedTextField(hySni, { hySni = it }, Modifier.fillMaxWidth(), label = { Text("SNI") }, singleLine = true)
                    OutlinedTextField(hyObfs, { hyObfs = it }, Modifier.fillMaxWidth(), label = { Text("Obfs (salamander)") }, singleLine = true)
                    OutlinedTextField(hyObfsPass, { hyObfsPass = it }, Modifier.fillMaxWidth(), label = { Text("Obfs password") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    OutlinedTextField(hyPin, { hyPin = it }, Modifier.fillMaxWidth(), label = { Text("pinSHA256") }, singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = hyInsecure, onCheckedChange = { hyInsecure = it })
                        Text("insecure", style = MaterialTheme.typography.bodyMedium)
                    }
                } else if (proto == Protocol.NAIVE && structured) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !naiveQuic, onClick = { naiveQuic = false }, label = { Text("HTTPS") })
                        FilterChip(selected = naiveQuic, onClick = { naiveQuic = true }, label = { Text("QUIC") })
                    }
                    OutlinedTextField(naiveHost, { naiveHost = it }, Modifier.fillMaxWidth(), label = { Text("Host") }, singleLine = true)
                    OutlinedTextField(naivePort, { naivePort = it }, Modifier.fillMaxWidth(), label = { Text("Port") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(naiveSni, { naiveSni = it }, Modifier.fillMaxWidth(), label = { Text("SNI") }, singleLine = true)
                    OutlinedTextField(naiveUser, { naiveUser = it }, Modifier.fillMaxWidth(), label = { Text("Username") }, singleLine = true)
                    OutlinedTextField(naivePass, { naivePass = it }, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                } else {
                    OutlinedTextField(
                        raw, { raw = it; err = null }, Modifier.fillMaxWidth(),
                        label = { Text(if (proto == Protocol.MIERU) "Mieru JSON / mierus://" else "${proto.label} URI") },
                        maxLines = 8,
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = if (proto == Protocol.MIERU) FontFamily.Monospace else FontFamily.Default,
                        ),
                    )
                    if (proto == Protocol.MIERU) {
                        NativeTextButton(onClick = {
                            ProfileForm.formatMieruJson(raw.trim())?.let { raw = it } ?: run { err = "Invalid JSON" }
                        }) { Text(if (ru) "Форматировать JSON" else "Format JSON") }
                    }
                }
                err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            NativeTextButton(onClick = {
                val title = name.trim().ifEmpty { proto.label }
                val built = when {
                    proto == Protocol.HYSTERIA && structured -> {
                        val port = hyPort.trim().toIntOrNull()
                        if (hyHost.isBlank() || port == null || port !in 1..65535) null
                        else runCatching {
                            ProfileForm.buildHysteria(
                                ProfileForm.HysteriaFields(hyHost.trim(), port, hyAuth, hySni.trim(), hyObfs.trim(), hyObfsPass, hyPin.trim(), hyInsecure),
                                title,
                            )
                        }.getOrNull()
                    }
                    proto == Protocol.NAIVE && structured -> {
                        val port = naivePort.trim().toIntOrNull()
                        if (naiveHost.isBlank() || port == null || port !in 1..65535) null
                        else runCatching {
                            ProfileForm.buildNaive(
                                ProfileForm.NaiveFields(if (naiveQuic) "naive+quic" else "naive+https", naiveHost.trim(), port, naiveUser, naivePass, naiveSni.trim()),
                                title,
                            )
                        }.getOrNull()
                    }
                    proto == Protocol.MIERU && raw.trim().startsWith("mierus://") ->
                        app.vetroff.client.core.MieruLink.toJson(raw.trim())
                    else -> raw.trim()
                }
                if (built == null || !proto.accepts(built)) {
                    err = if (ru) "Проверьте корректность параметров ${proto.label}" else "Invalid ${proto.label} settings"
                } else {
                    onSave(title, proto, built)
                    onDismiss()
                }
            }) { Text(if (ru) "Сохранить" else "Save") }
        },
        dismissButton = { NativeTextButton(onClick = onDismiss) { Text(if (ru) "Отмена" else "Cancel") } },
    )
}
