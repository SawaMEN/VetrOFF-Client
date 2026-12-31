package app.vetroff.client.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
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
import app.vetroff.client.core.ChainConfig
import app.vetroff.client.core.ConnectionStatus
import app.vetroff.client.core.LanProxyConfig
import app.vetroff.client.core.Profile
import app.vetroff.client.core.ProfileForm
import app.vetroff.client.core.ProfileTransfer
import app.vetroff.client.core.Protocol
import app.vetroff.client.core.ProtocolOptions
import app.vetroff.client.core.ServerOrder
import app.vetroff.client.core.ServerProbeResult
import app.vetroff.client.core.ServerRegionDetector
import app.vetroff.client.core.Subscription
import app.vetroff.client.core.SubscriptionImport
import app.vetroff.client.core.SubscriptionInterval
import app.vetroff.client.core.listServers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.util.concurrent.TimeUnit

/** Exact 1:1 port of hiddify-app's NativeAddProfileSheet (4 surfaceContainerHighest tiles + Help chip + manual form). */
@Composable
internal fun AddProfileSheet(
    state: VetroffUiState,
    actions: VetroffActions,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    var manual by rememberSaveable { mutableStateOf(false) }
    var helpOpen by remember { mutableStateOf(false) }
    var isSubscription by rememberSaveable { mutableStateOf(true) }
    var name by rememberSaveable { mutableStateOf("") }
    var raw by rememberSaveable { mutableStateOf("") }
    var autoRefresh by rememberSaveable { mutableStateOf(true) }
    var intervalName by rememberSaveable { mutableStateOf(SubscriptionInterval.SIX_HOURS.name) }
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
                Spacer(Modifier.height(8.dp))
                BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    val tileSize = ((maxWidth - 36.dp) / 4).coerceAtLeast(68.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        AddSourceTile(
                            label = if (ru) "Из буфера" else "Clipboard",
                            icon = R.drawable.native_clipboard,
                            height = tileSize,
                            modifier = Modifier.weight(1f),
                        ) {
                            onDismiss()
                            actions.importFromClipboard()
                        }
                        AddSourceTile(
                            label = if (ru) "Из файла" else "File",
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
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    AssistChip(
                        onClick = { helpOpen = !helpOpen },
                        label = { Text(if (ru) "Справка" else "Help") },
                        leadingIcon = { Icon(painterResource(R.drawable.native_info), null, Modifier.size(18.dp)) },
                    )
                }
                if (helpOpen) {
                    Text(
                        if (ru) "Поддерживаются: vetroff://, naive+https://, naive+quic://, sudoku://, hysteria2://, hy2://, Mieru JSON / mierus:// и HTTPS-подписки."
                        else "Supported: vetroff://, naive+https://, naive+quic://, sudoku://, hysteria2://, hy2://, Mieru JSON / mierus:// and HTTPS subscriptions.",
                        Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    NativeTextButton(onClick = { manual = false; errorText = null }) {
                        Text(if (ru) "Назад" else "Back")
                    }
                }
                Spacer(Modifier.height(12.dp))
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
                if (isSubscription) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(if (ru) "Автообновление" else "Auto-update", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                if (ru) "Обновлять серверы и трафик в фоне" else "Refresh servers and usage in background",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = autoRefresh, onCheckedChange = { autoRefresh = it })
                    }
                    if (autoRefresh) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (iv in SubscriptionInterval.entries) {
                                FilterChip(
                                    selected = intervalName == iv.name,
                                    onClick = { intervalName = iv.name },
                                    label = { Text("${iv.hours}${if (ru) "ч" else "h"}") },
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                NativeButton(
                    onClick = {
                        val trimmed = raw.trim()
                        if (isSubscription) {
                            if (trimmed.length > 65536 || !SubscriptionImport.acceptsUrl(trimmed)) {
                                errorText = if (ru) "Введите корректную HTTPS-ссылку" else "Enter a valid HTTPS URL"
                            } else {
                                onDismiss()
                                actions.addSubscription(
                                    name.trim().ifEmpty { if (ru) "Подписка" else "Subscription" },
                                    trimmed,
                                    autoRefresh,
                                    SubscriptionInterval.entries.firstOrNull { it.name == intervalName } ?: SubscriptionInterval.SIX_HOURS,
                                )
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
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurface,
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

/** Exact port of hiddify-app's NativeProfileTile card (3-dot menu LEFT, active tint 0.45f, refresh RIGHT). */
@Composable
internal fun ProfileTileCard(
    profile: Profile,
    selected: Boolean,
    isActiveAuto: Boolean,
    editable: Boolean,
    ru: Boolean,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var menuOpen by remember { mutableStateOf(false) }
    val tileColor = if (selected) lerp(scheme.surfaceContainerLow, scheme.primaryContainer, 0.45f) else scheme.surfaceContainerLow
    val borderColor = if (selected) scheme.primary.copy(alpha = 0.45f) else scheme.outlineVariant.copy(alpha = 0.45f)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = tileColor,
        contentColor = scheme.onSurface,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 2.dp,
    ) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(painterResource(R.drawable.native_more), contentDescription = if (ru) "Меню" else "Menu")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(if (ru) "Редактировать" else "Edit") },
                        onClick = { menuOpen = false; onEdit() },
                    )
                    DropdownMenuItem(
                        text = { Text(if (ru) "Поделиться" else "Share") },
                        onClick = { menuOpen = false; onShare() },
                    )
                    if (editable) {
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(if (ru) "Удалить" else "Delete", color = scheme.error) },
                            onClick = { menuOpen = false; onDelete() },
                        )
                    }
                }
            }
            Column(
                Modifier
                    .weight(1f)
                    .clickable(role = Role.Button, onClick = onSelect)
                    .padding(horizontal = 10.dp, vertical = 12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val region = remember(profile.name) { ServerRegionDetector.detect(profile.name) }
                    if (region != null) {
                        NativeOutboundCountryBadge(region.code, 26.dp, profile.name)
                    }
                    Text(
                        profile.name,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (selected) {
                        Icon(painterResource(R.drawable.native_check), null, Modifier.size(20.dp), tint = scheme.primary)
                    }
                }
                val suffix = if (isActiveAuto) (if (ru) " · Активен (авто)" else " · Active (auto)") else ""
                Text(
                    profile.protocol.label + suffix,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) scheme.primary else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Exact port of hiddify-app's subscription header with quota progress bar and refresh spinner. */
@Composable
internal fun SubscriptionHeaderCard(
    subscription: Subscription,
    serverCount: Int,
    refreshing: Boolean,
    ru: Boolean,
    onRefresh: () -> Unit,
    onOpenMenu: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = scheme.surfaceContainer,
        contentColor = scheme.onSurface,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .clickable(role = Role.Button, onClick = onOpenMenu)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        subscription.name,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "$serverCount",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                    )
                }
                val usage = subscription.usage
                val totalBytes = usage?.totalBytes
                if (usage != null && totalBytes != null && totalBytes > 0L) {
                    val consumed = ((usage.uploadBytes ?: 0L) + (usage.downloadBytes ?: 0L)).coerceAtLeast(0L)
                    val ratio = (consumed.toDouble() / totalBytes.toDouble()).coerceIn(0.0, 1.0).toFloat()
                    val fmt = remember { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 } }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { ratio },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(16.dp)),
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            "${fmt.format(consumed / 1_073_741_824.0)} / ${fmt.format(totalBytes / 1_073_741_824.0)} GB",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                        val expSec = usage.expiresAtSeconds
                        if (expSec != null && expSec > 0L) {
                            val daysLeft = TimeUnit.SECONDS.toDays(expSec - System.currentTimeMillis() / 1000L)
                            val expText = when {
                                daysLeft < 0 -> if (ru) "Истекла" else "Expired"
                                daysLeft > 365 -> "∞"
                                else -> if (ru) "Осталось $daysLeft дн." else "$daysLeft days left"
                            }
                            Text(
                                expText,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (daysLeft < 0) scheme.error else scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            IconButton(onClick = onRefresh, enabled = !refreshing) {
                NativeRefreshMotionIcon(if (refreshing) RefreshPhase.UPDATING else null)
            }
        }
    }
}

/** Exact port of hiddify-app's ProfileSortDialog (RadioButtons + rotating arrow). */
@Composable
internal fun ProfileSortDialog(
    sortByName: Boolean,
    ascending: Boolean,
    ru: Boolean,
    onApply: (byName: Boolean, ascending: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val arrowAngle by animateFloatAsState(
        if (ascending) 0f else 180f,
        animationSpec = tween(if (LocalVetroffMotionEnabled.current) 200 else 0),
        label = "sortArrow",
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (ru) "Сортировка" else "Sort") },
        text = {
            Column {
                listOf(
                    false to (if (ru) "По умолчанию" else "Default"),
                    true to (if (ru) "По названию" else "By name"),
                ).forEach { (byName, label) ->
                    val selected = sortByName == byName
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = selected, role = Role.RadioButton) {
                                onApply(byName, if (selected) !ascending else true)
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        if (selected) {
                            Icon(
                                painterResource(R.drawable.native_arrow_up),
                                contentDescription = null,
                                modifier = Modifier.size(20.dp).rotate(arrowAngle),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { NativeTextButton(onClick = onDismiss) { Text("OK") } },
    )
}

/** Exact 1:1 port of hiddify-app's NativeProfilesSheet + AutomaticServerRow. */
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
    var sortByName by rememberSaveable { mutableStateOf(false) }
    var ascending by rememberSaveable { mutableStateOf(true) }
    var sortOpen by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<Profile?>(null) }

    val groups = remember(state.profiles, sortByName, ascending) {
        val rawGroups = state.profiles.profileGroups("")
        if (!sortByName) {
            if (ascending) rawGroups else rawGroups.map { it.copy(profiles = it.profiles.reversed()) }
        } else {
            rawGroups.map { g ->
                val sorted = g.profiles.sortedBy { it.name.lowercase() }
                g.copy(profiles = if (ascending) sorted else sorted.reversed())
            }
        }
    }

    NativeModalSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NativeButton(onClick = { sortOpen = true }) {
                    Icon(painterResource(R.drawable.native_sort), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (ru) "Сортировка" else "Sort")
                }
                if (state.profiles.subscriptions.isNotEmpty()) {
                    NativeButton(
                        onClick = actions::refreshAllSubscriptions,
                        enabled = state.canRefreshSubscriptions,
                    ) {
                        Icon(painterResource(R.drawable.native_refresh), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (ru) "Обновить все" else "Update all")
                    }
                }
                IconButton(onClick = { onDismiss(); onOpenAdd() }, enabled = state.editable) {
                    Icon(painterResource(R.drawable.home_add), contentDescription = if (ru) "Добавить" else "Add")
                }
            }
            Spacer(Modifier.height(14.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (groups.isEmpty()) {
                    Text(
                        if (ru) "Профили не найдены" else "No profiles found",
                        Modifier.padding(vertical = 24.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                for (group in groups) {
                    val sub = group.subscription
                    if (sub != null) {
                        SubscriptionHeaderCard(
                            subscription = sub,
                            serverCount = group.serverCount,
                            refreshing = sub.id in state.refreshingSubscriptions,
                            ru = ru,
                            onRefresh = { actions.refreshSubscription(sub) },
                            onOpenMenu = { actions.refreshSubscription(sub) },
                        )
                    } else {
                        Text(
                            if (ru) "Локальные профили" else "Local profiles",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    group.profiles.firstOrNull { !it.removedFromSubscription }?.let { anchor ->
                        AutomaticServerRow(state, anchor, ru) {
                            onDismiss()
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
                            onSelect = {
                                onDismiss()
                                actions.selectProfile(profile)
                            },
                            onEdit = {
                                onDismiss()
                                onOpenDetails(profile)
                            },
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
}

@Composable
internal fun AutomaticServerRow(state: VetroffUiState, anchor: Profile, ru: Boolean, onClick: () -> Unit) {
    val selected = state.isAutomaticGroup(anchor)
    val scheme = MaterialTheme.colorScheme
    val active = state.activeOrSelectedProfile?.takeIf { selected && state.status == ConnectionStatus.READY }
    val group = state.profiles.subscriptions.firstOrNull { it.id == anchor.subscription }?.name
        ?: if (ru) "Локальные профили" else "Local profiles"
    val tileColor = if (selected) lerp(scheme.surfaceContainerLow, scheme.primaryContainer, 0.45f) else scheme.surfaceContainerLow
    Surface(
        onClick = onClick,
        enabled = !state.busy,
        shape = MaterialTheme.shapes.large,
        color = tileColor,
        contentColor = scheme.onSurface,
        border = BorderStroke(
            if (selected) 1.5.dp else 1.dp,
            if (selected) scheme.primary else scheme.outlineVariant.copy(alpha = 0.45f),
        ),
        shadowElevation = 2.dp,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            NativeIconBadge(R.drawable.privacy_auto)
            Column(Modifier.weight(1f)) {
                Text(
                    if (ru) "Автовыбор" else "Automatic",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (selected) scheme.primary else scheme.onSurface,
                )
                Text(
                    active?.name ?: group,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val latency = active?.let { state.probeResults[it] as? ServerProbeResult.Success }
            if (latency != null) {
                Text(
                    if (ru) "${latency.millis} мс" else "${latency.millis} ms",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.primary,
                )
            }
            if (selected) Icon(painterResource(R.drawable.native_check), if (ru) "Выбрано" else "Selected", tint = scheme.primary)
        }
    }
}

/** Exact 1:1 port of hiddify-app's NativeOutboundsSheet (900dp responsive grid + FAB) with VetrOFF AutoBalance. */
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
    var sortOpen by remember { mutableStateOf(false) }
    var infoProfile by remember { mutableStateOf<Profile?>(null) }
    var signalStyle by rememberSaveable { mutableStateOf(false) }
    var protoFilter by rememberSaveable { mutableStateOf<String?>(null) }
    val activeFilter = protoFilter?.let { name -> Protocol.entries.firstOrNull { it.name == name } }
    val visible = remember(state.profiles.entries, search, state.serverOrder, state.probeResults, activeFilter) {
        listServers(state.profiles.entries, search, state.serverOrder, state.probeResults, activeFilter)
    }
    DisposableEffect(actions, visible) {
        actions.setVisibleServers(visible)
        onDispose { actions.setVisibleServers(emptyList()) }
    }

    NativeModalSheet(onDismissRequest = onDismiss, sheetMaxWidth = 900.dp) {
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(painterResource(R.drawable.native_back_arrow), contentDescription = if (ru) "Назад" else "Back")
                    }
                    Text(
                        if (ru) "Прокси" else "Proxies",
                        Modifier.weight(1f).padding(start = 4.dp),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    NativeTextButton(
                        onClick = { actions.chooseFastestServer(visible) },
                        enabled = !state.choosingFastest && !state.busy && visible.any { !it.removedFromSubscription },
                    ) {
                        Text(if (ru) "Самый быстрый" else "Fastest")
                    }
                    Box {
                        IconButton(onClick = { sortOpen = true }) {
                            Icon(painterResource(R.drawable.native_outbound_sort), contentDescription = if (ru) "Сортировка" else "Sort")
                        }
                        DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                            ServerOrder.entries.forEach { order ->
                                val title = when (order) {
                                    ServerOrder.DEFAULT -> if (ru) "По умолчанию" else "Default"
                                    ServerOrder.NAME -> if (ru) "По названию" else "Name"
                                    ServerOrder.LATENCY -> if (ru) "По задержке" else "Latency"
                                }
                                DropdownMenuItem(
                                    text = { Text(title) },
                                    trailingIcon = if (state.serverOrder == order) {
                                        { Icon(painterResource(R.drawable.native_check), null, Modifier.size(18.dp)) }
                                    } else null,
                                    onClick = { actions.setServerOrder(order); sortOpen = false },
                                )
                            }
                        }
                    }
                }
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(if (ru) "Поиск по имени, протоколу или стране…" else "Search name, protocol, country…") },
                        leadingIcon = { Icon(painterResource(R.drawable.native_search), null, Modifier.size(20.dp)) },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                    )
                    if (state.profiles.entries.map { it.protocol }.distinct().size > 1) {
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
                    }
                    if (state.testingBatch) {
                        Text(
                            if (ru) "Проверка задержки: ${state.probeCompleted} / ${state.probeTotal}"
                            else "Testing latency: ${state.probeCompleted} / ${state.probeTotal}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                BoxWithConstraints(
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 84.dp),
                ) {
                    val columns = if (maxWidth < 600.dp) 1 else (maxWidth.value / 268f).toInt().coerceIn(2, 3)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        state.activeOrSelectedProfile?.let { anchor ->
                            AutomaticServerRow(state, anchor, ru) {
                                onDismiss()
                                actions.selectProfile(anchor, automatic = true)
                            }
                        }
                        visible.chunked(columns).forEach { rowItems ->
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                rowItems.forEach { profile ->
                                    Box(Modifier.weight(1f)) {
                                        ProxyGridTile(
                                            profile = profile,
                                            selected = state.isSelected(profile),
                                            isActiveAuto = state.automatic && profile.id == state.activeProfileId,
                                            probe = state.probeResults[profile],
                                            signalStyle = signalStyle,
                                            ru = ru,
                                            onSelect = {
                                                onDismiss()
                                                actions.selectProfile(profile)
                                            },
                                            onTest = { actions.testServer(profile) },
                                            onToggleSignalStyle = { signalStyle = !signalStyle },
                                            onInspect = { infoProfile = profile },
                                        )
                                    }
                                }
                                repeat(columns - rowItems.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            FloatingActionButton(
                onClick = { if (state.testingBatch) actions.cancelProbes() else actions.testServers(visible) },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = 20.dp),
            ) {
                Icon(
                    painterResource(if (state.testingBatch) R.drawable.native_close else R.drawable.native_flash),
                    contentDescription = if (state.testingBatch) (if (ru) "Стоп" else "Stop") else (if (ru) "Проверить все" else "Test all"),
                )
            }
        }
    }

    infoProfile?.let { profile ->
        ServerInfoDialog(
            profile = profile,
            selected = state.isSelected(profile),
            probe = state.probeResults[profile],
            ru = ru,
            onOpenDetails = { onDismiss(); onOpenDetails(profile) },
            onDismiss = { infoProfile = null },
        )
    }
}

/** Exact port of hiddify-app's ProxyTile inside NativeOutboundsSheet (minHeight 80dp, inner primaryContainer). */
@Composable
private fun ProxyGridTile(
    profile: Profile,
    selected: Boolean,
    isActiveAuto: Boolean,
    probe: ServerProbeResult?,
    signalStyle: Boolean,
    ru: Boolean,
    onSelect: () -> Unit,
    onTest: () -> Unit,
    onToggleSignalStyle: () -> Unit,
    onInspect: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val region = remember(profile.name) { ServerRegionDetector.detect(profile.name) }
    NativeSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
    ) {
        Surface(
            onClick = onSelect,
            modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp),
            shape = MaterialTheme.shapes.medium,
            color = if (selected) scheme.primaryContainer.copy(alpha = 0.6f) else Color.Transparent,
            border = if (selected) BorderStroke(1.5.dp, scheme.primary) else null,
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onInspect),
                    contentAlignment = Alignment.Center,
                ) {
                    NativeOutboundCountryBadge(region?.code.orEmpty(), 38.dp, profile.name)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        profile.name,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected) scheme.primary else scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        profile.protocol.label + (region?.let { " · ${it.code}" } ?: "") +
                            if (isActiveAuto) (if (ru) " · Активен" else " · Active") else "",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                NativeProxyStatusIndicator(
                    probe = probe,
                    signalStyle = signalStyle,
                    enabled = probe != ServerProbeResult.Running,
                    ru = ru,
                    onTest = onTest,
                    onToggleStyle = onToggleSignalStyle,
                )
            }
        }
    }
}

/** Exact 1:1 port of hiddify-app's NativeQuickSettingsSheet (LAN password + Copy/QR + Chain stages). */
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
    var passwordDraft by remember(state.lanConfig.password) { mutableStateOf(state.lanConfig.password) }
    var exitMenuOpen by remember { mutableStateOf(false) }

    val active = state.activeOrSelectedProfile
    val exitCandidates = remember(state.profiles.entries, active) {
        state.profiles.entries.filter { !it.removedFromSubscription && active != null && ChainConfig.canChain(active, it) }
    }
    val activeExit = state.profiles.entries.firstOrNull { it.id == state.chain.exitProfileId }
        ?.takeIf { active != null && ChainConfig.canChain(active, it) }

    NativeModalSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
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
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(painterResource(R.drawable.native_quick_share), null, Modifier.size(24.dp), tint = scheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text(if (ru) "Раздача VPN по Wi-Fi" else "Share VPN via Wi-Fi", style = MaterialTheme.typography.titleMedium)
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
                                val nextPass = if (enabled && passwordDraft.isBlank()) {
                                    java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                                } else passwordDraft
                                passwordDraft = nextPass
                                actions.saveLanConfig(state.lanConfig.copy(enabled = enabled, password = nextPass))
                            },
                        )
                    }
                    OutlinedTextField(
                        value = passwordDraft,
                        onValueChange = {
                            passwordDraft = it
                            if (state.editable) {
                                runCatching { state.lanConfig.copy(password = it).validated() }
                                    .onSuccess(actions::saveLanConfig)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = state.editable,
                        singleLine = true,
                        label = { Text(if (ru) "Пароль прокси" else "Proxy password") },
                        trailingIcon = {
                            IconButton(
                                enabled = state.editable,
                                onClick = {
                                    val generated = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                                    passwordDraft = generated
                                    actions.saveLanConfig(state.lanConfig.copy(password = generated))
                                },
                            ) {
                                Icon(painterResource(R.drawable.native_refresh), contentDescription = if (ru) "Сгенерировать" else "Generate")
                            }
                        },
                    )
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
                                Text(if (ru) "Копировать ссылку" else "Copy link")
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
                        }
                    }
                }
            }

            // Chain Section (exact hiddify-app clickable header + Exit Hop pill + Main Profile stage)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .clickable { onDismiss(); onNavigate(PAGE_CHAIN) }
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    NativeChainMotionIcon(extraSecurity = true, active = state.chain.enabled && state.status == ConnectionStatus.READY)
                    Text(
                        if (ru) "Цепочка подключения" else "Connection chain",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Icon(painterResource(R.drawable.native_chevron), null, tint = scheme.onSurfaceVariant)
                }

                // Exit Hop Stage Card
                NativeSurface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (ru) "Конечный IP-адрес" else "Final IP address",
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                        )
                        Box {
                            Surface(
                                onClick = { if (state.editable && exitCandidates.isNotEmpty()) exitMenuOpen = true },
                                enabled = state.editable,
                                shape = RoundedCornerShape(14.dp),
                                color = scheme.surfaceContainerHigh,
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        when {
                                            !state.chain.enabled -> if (ru) "Выкл. (одиночный сервер)" else "Off (single hop)"
                                            activeExit != null -> "${activeExit.name} · ${activeExit.protocol.label}"
                                            exitCandidates.isEmpty() -> if (ru) "Нет совместимого выхода" else "No compatible exit"
                                            else -> if (ru) "Выбрать выходной сервер" else "Select exit server"
                                        },
                                        Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Icon(painterResource(R.drawable.native_drop_down), null)
                                }
                            }
                            DropdownMenu(expanded = exitMenuOpen, onDismissRequest = { exitMenuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text(if (ru) "Выкл. (одиночный сервер)" else "Off (single hop)") },
                                    onClick = {
                                        exitMenuOpen = false
                                        actions.saveChain(state.chain.copy(enabled = false))
                                    },
                                )
                                exitCandidates.forEach { candidate ->
                                    DropdownMenuItem(
                                        text = { Text("${candidate.name} · ${candidate.protocol.label}") },
                                        trailingIcon = if (state.chain.enabled && candidate.id == state.chain.exitProfileId) {
                                            { Icon(painterResource(R.drawable.native_check), null, Modifier.size(18.dp)) }
                                        } else null,
                                        onClick = {
                                            exitMenuOpen = false
                                            actions.saveChain(state.chain.copy(enabled = true, exitProfileId = candidate.id))
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                // Main Profile Stage Card
                NativeSurface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            if (ru) "Основной профиль" else "Main profile",
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                        )
                        Text(
                            active?.name ?: (if (ru) "Не выбран" else "None selected"),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        active?.let {
                            Text(it.protocol.label, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }
                    }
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
            profile == null ||
                ProfileForm.parseVetroff(profile.link) != null ||
                ProfileForm.parseHysteria(profile.link) != null ||
                ProfileForm.parseNaive(profile.link) != null ||
                ProfileForm.parseSudoku(profile.link) != null ||
                ProfileForm.parseMieru(profile.link) != null
        )
    }
    val vtInit = remember(profile) { profile?.takeIf { it.protocol == Protocol.VETROFF }?.let { ProfileForm.parseVetroff(it.link) } }
    var vtServers by rememberSaveable { mutableStateOf(vtInit?.servers?.joinToString("\n").orEmpty()) }
    var vtUser by rememberSaveable { mutableStateOf(vtInit?.username.orEmpty()) }
    var vtPass by rememberSaveable { mutableStateOf(vtInit?.password.orEmpty()) }
    var vtTransport by rememberSaveable { mutableStateOf(vtInit?.transport ?: "h2-connect") }
    var vtTls by rememberSaveable { mutableStateOf(vtInit?.tlsBackend ?: "auto") }
    var vtBrowser by rememberSaveable { mutableStateOf(vtInit?.browserProfile.orEmpty()) }
    var vtSni by rememberSaveable { mutableStateOf(vtInit?.sni.orEmpty()) }
    var vtPin by rememberSaveable { mutableStateOf(vtInit?.pinSha256.orEmpty()) }
    var vtBalance by rememberSaveable { mutableStateOf(vtInit?.balance ?: "failover") }
    var vtPipeline by rememberSaveable { mutableStateOf(vtInit?.pipeline ?: "auto") }
    var vtBond by rememberSaveable { mutableStateOf(vtInit?.bond == true) }
    var vtBondUdp by rememberSaveable { mutableStateOf(vtInit?.bondUdp == true) }
    var vtDiscover by rememberSaveable { mutableStateOf(vtInit?.discover == true) }
    var vtH3Fallback by rememberSaveable { mutableStateOf(vtInit?.h3Fallback == "h2") }
    var vtPadding by rememberSaveable { mutableStateOf(vtInit?.padding == true) }
    var vtAdaptivePadding by rememberSaveable { mutableStateOf(vtInit?.adaptivePadding == true) }
    var vtAdaptiveFrag by rememberSaveable { mutableStateOf(vtInit?.adaptiveFragmentation == true) }
    var vtTrafficShaping by rememberSaveable { mutableStateOf(vtInit?.trafficShaping == true) }

    val hyInit = remember(profile) { profile?.takeIf { it.protocol == Protocol.HYSTERIA }?.let { ProfileForm.parseHysteria(it.link) } }
    var hyHost by rememberSaveable { mutableStateOf(hyInit?.host.orEmpty()) }
    var hyPort by rememberSaveable { mutableStateOf(hyInit?.port?.toString() ?: "443") }
    var hyMport by rememberSaveable { mutableStateOf(hyInit?.mport.orEmpty()) }
    var hyAuth by rememberSaveable { mutableStateOf(hyInit?.auth.orEmpty()) }
    var hySni by rememberSaveable { mutableStateOf(hyInit?.sni.orEmpty()) }
    var hyObfs by rememberSaveable { mutableStateOf(hyInit?.obfs.orEmpty()) }
    var hyObfsPass by rememberSaveable { mutableStateOf(hyInit?.obfsPassword.orEmpty()) }
    var hyPin by rememberSaveable { mutableStateOf(hyInit?.pinSha256.orEmpty()) }
    var hyEch by rememberSaveable { mutableStateOf(hyInit?.ech.orEmpty()) }
    var hyInsecure by rememberSaveable { mutableStateOf(hyInit?.insecure == true) }

    val naiveInit = remember(profile) { profile?.takeIf { it.protocol == Protocol.NAIVE }?.let { ProfileForm.parseNaive(it.link) } }
    var naiveQuic by rememberSaveable { mutableStateOf(naiveInit?.scheme == "naive+quic") }
    var naiveHost by rememberSaveable { mutableStateOf(naiveInit?.host.orEmpty()) }
    var naivePort by rememberSaveable { mutableStateOf(naiveInit?.port?.toString() ?: "443") }
    var naiveUser by rememberSaveable { mutableStateOf(naiveInit?.username.orEmpty()) }
    var naiveSni by rememberSaveable { mutableStateOf(naiveInit?.sni.orEmpty()) }
    var naivePass by rememberSaveable { mutableStateOf(naiveInit?.password.orEmpty()) }

    val sudokuInit = remember(profile) { profile?.takeIf { it.protocol == Protocol.SUDOKU }?.let { ProfileForm.parseSudoku(it.link) } }
    var suHost by rememberSaveable { mutableStateOf(sudokuInit?.host.orEmpty()) }
    var suPort by rememberSaveable { mutableStateOf(sudokuInit?.port?.toString() ?: "8080") }
    var suKey by rememberSaveable { mutableStateOf(sudokuInit?.key.orEmpty()) }
    var suAead by rememberSaveable { mutableStateOf(sudokuInit?.aead ?: "chacha20-poly1305") }
    var suAscii by rememberSaveable { mutableStateOf(sudokuInit?.ascii ?: "entropy") }
    var suPacked by rememberSaveable { mutableStateOf(sudokuInit?.packedDownlink == true) }
    var suDisableMask by rememberSaveable { mutableStateOf(sudokuInit?.disableHttpMask == true) }
    var suMaskMode by rememberSaveable { mutableStateOf(sudokuInit?.httpMaskMode ?: "ws") }
    var suMaskTls by rememberSaveable { mutableStateOf(sudokuInit?.httpMaskTls == true) }
    var suMaskHost by rememberSaveable { mutableStateOf(sudokuInit?.httpMaskHost.orEmpty()) }
    var suMaskMux by rememberSaveable { mutableStateOf(sudokuInit?.httpMaskMux.orEmpty()) }
    var suMaskPath by rememberSaveable { mutableStateOf(sudokuInit?.httpMaskPath.orEmpty()) }
    var suCustomTable by rememberSaveable { mutableStateOf(sudokuInit?.customTable.orEmpty()) }
    var suCustomTables by rememberSaveable { mutableStateOf(sudokuInit?.customTables?.joinToString(", ").orEmpty()) }

    val mieruInit = remember(profile) { profile?.takeIf { it.protocol == Protocol.MIERU }?.let { ProfileForm.parseMieru(it.link) } }
    var miHost by rememberSaveable { mutableStateOf(mieruInit?.host.orEmpty()) }
    var miIsDomain by rememberSaveable { mutableStateOf(mieruInit?.isDomain == true) }
    var miPort by rememberSaveable { mutableStateOf(mieruInit?.portRange?.ifBlank { null } ?: mieruInit?.port?.toString() ?: "2012") }
    var miTransport by rememberSaveable { mutableStateOf(mieruInit?.transport ?: "TCP") }
    var miUser by rememberSaveable { mutableStateOf(mieruInit?.username.orEmpty()) }
    var miPass by rememberSaveable { mutableStateOf(mieruInit?.password.orEmpty()) }
    var miMtu by rememberSaveable { mutableStateOf(mieruInit?.mtu?.toString() ?: "1400") }
    var miMux by rememberSaveable { mutableStateOf(mieruInit?.multiplexing ?: "MULTIPLEXING_LOW") }
    var miHandshake by rememberSaveable { mutableStateOf(mieruInit?.handshakeMode ?: "HANDSHAKE_STANDARD") }
    var miTcpFrag by rememberSaveable { mutableStateOf(mieruInit?.tcpFragment == true) }
    var miTcpFragTarget by rememberSaveable { mutableStateOf(mieruInit?.tcpFragmentTarget.orEmpty()) }
    var miLowEntropy by rememberSaveable { mutableStateOf(mieruInit?.lowEntropyMode.orEmpty()) }
    var miNonceType by rememberSaveable { mutableStateOf(mieruInit?.nonceType.orEmpty()) }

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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = structured, onCheckedChange = { structured = it })
                    Text(if (ru) "Конструктор по полям" else "Structured fields", style = MaterialTheme.typography.bodyMedium)
                }
                if (proto == Protocol.VETROFF && structured) {
                    OutlinedTextField(
                        vtServers, { vtServers = it }, Modifier.fillMaxWidth(),
                        label = { Text(if (ru) "Серверы https://host:port (по строке)" else "Servers https://host:port (one per line)") },
                        maxLines = 4,
                    )
                    OutlinedTextField(vtUser, { vtUser = it }, Modifier.fillMaxWidth(), label = { Text("Username") }, singleLine = true)
                    OutlinedTextField(vtPass, { vtPass = it }, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    Text(if (ru) "Транспорт (VetroffProxy)" else "Transport (VetroffProxy)", style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (t in ProtocolOptions.VETROFF_TRANSPORTS) {
                            FilterChip(selected = vtTransport == t, onClick = { vtTransport = t }, label = { Text(t) })
                        }
                    }
                    Text("TLS backend", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (b in ProtocolOptions.VETROFF_TLS_BACKENDS) {
                            FilterChip(selected = vtTls == b, onClick = { vtTls = b }, label = { Text(b) })
                        }
                    }
                    Text(if (ru) "Профиль браузера (NSS v2)" else "Browser profile (NSS v2)", style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (bp in ProtocolOptions.VETROFF_BROWSER_PROFILES) {
                            FilterChip(selected = vtBrowser == bp, onClick = { vtBrowser = bp }, label = { Text(bp.ifBlank { "off" }) })
                        }
                    }
                    OutlinedTextField(vtSni, { vtSni = it }, Modifier.fillMaxWidth(), label = { Text("SNI") }, singleLine = true)
                    OutlinedTextField(vtPin, { vtPin = it }, Modifier.fillMaxWidth(), label = { Text("SPKI Pin (pin_sha256)") }, singleLine = true)
                    val isVat = vtTransport == "vat"
                    if (!isVat) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = vtBond, onCheckedChange = { vtBond = it })
                            Text("Bond", style = MaterialTheme.typography.bodyMedium)
                        }
                        if (vtBond) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = vtBondUdp, onCheckedChange = { vtBondUdp = it })
                                Text("Bond UDP", style = MaterialTheme.typography.bodyMedium)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = vtDiscover, onCheckedChange = { vtDiscover = it })
                                Text("Discover", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        if (vtTransport == "h3-connect" || vtTransport == "h3-post") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = vtH3Fallback, onCheckedChange = { vtH3Fallback = it })
                                Text("H3 → H2 fallback", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = vtPadding, onCheckedChange = { vtPadding = it })
                            Text("Padding", style = MaterialTheme.typography.bodyMedium)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = vtAdaptivePadding, onCheckedChange = { vtAdaptivePadding = it })
                            Text("Adaptive Padding", style = MaterialTheme.typography.bodyMedium)
                        }
                        if (vtAdaptivePadding) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = vtAdaptiveFrag, onCheckedChange = { vtAdaptiveFrag = it })
                                Text("Adaptive Fragmentation", style = MaterialTheme.typography.bodyMedium)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = vtTrafficShaping, onCheckedChange = { vtTrafficShaping = it })
                                Text("Traffic Shaping", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = vtDiscover, onCheckedChange = { vtDiscover = it })
                            Text("VAT Discover", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Text("Balance", style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (b in ProtocolOptions.VETROFF_BALANCES) {
                            FilterChip(selected = vtBalance == b, onClick = { vtBalance = b }, label = { Text(b) })
                        }
                    }
                    Text("Pipeline", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (pl in ProtocolOptions.VETROFF_PIPELINES) {
                            FilterChip(selected = vtPipeline == pl, onClick = { vtPipeline = pl }, label = { Text(pl) })
                        }
                    }
                } else if (proto == Protocol.HYSTERIA && structured) {
                    OutlinedTextField(hyHost, { hyHost = it }, Modifier.fillMaxWidth(), label = { Text("Host / IP") }, singleLine = true)
                    OutlinedTextField(hyPort, { hyPort = it }, Modifier.fillMaxWidth(), label = { Text("Port") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(hyMport, { hyMport = it }, Modifier.fillMaxWidth(), label = { Text("Port hopping (mport, e.g. 20000-50000)") }, singleLine = true)
                    OutlinedTextField(hyAuth, { hyAuth = it }, Modifier.fillMaxWidth(), label = { Text("Auth password") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    OutlinedTextField(hySni, { hySni = it }, Modifier.fillMaxWidth(), label = { Text("SNI") }, singleLine = true)
                    Text("Obfs (Hysteria2 v2.14)", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (o in ProtocolOptions.HYSTERIA_OBFS) {
                            FilterChip(selected = hyObfs == o, onClick = { hyObfs = o }, label = { Text(o.ifBlank { "off" }) })
                        }
                    }
                    if (hyObfs.isNotBlank()) {
                        OutlinedTextField(hyObfsPass, { hyObfsPass = it }, Modifier.fillMaxWidth(), label = { Text("Obfs password") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    }
                    OutlinedTextField(hyPin, { hyPin = it }, Modifier.fillMaxWidth(), label = { Text("pinSHA256") }, singleLine = true)
                    OutlinedTextField(hyEch, { hyEch = it }, Modifier.fillMaxWidth(), label = { Text("ECH (base64 config list)") }, singleLine = true)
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
                } else if (proto == Protocol.SUDOKU && structured) {
                    OutlinedTextField(suHost, { suHost = it }, Modifier.fillMaxWidth(), label = { Text("Host / IP") }, singleLine = true)
                    OutlinedTextField(suPort, { suPort = it }, Modifier.fillMaxWidth(), label = { Text("Port") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(suKey, { suKey = it }, Modifier.fillMaxWidth(), label = { Text("Key") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    Text("AEAD", style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (m in ProtocolOptions.SUDOKU_AEAD) {
                            FilterChip(selected = suAead == m, onClick = { suAead = m }, label = { Text(m) })
                        }
                    }
                    Text("ASCII", style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (m in ProtocolOptions.SUDOKU_ASCII) {
                            FilterChip(selected = suAscii == m, onClick = { suAscii = m }, label = { Text(m) })
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = suPacked, onCheckedChange = { suPacked = it })
                        Text(if (ru) "Packed downlink (экономия трафика)" else "Packed downlink", style = MaterialTheme.typography.bodyMedium)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = !suDisableMask, onCheckedChange = { suDisableMask = !it })
                        Text("HTTPMask", style = MaterialTheme.typography.bodyMedium)
                    }
                    if (!suDisableMask) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (m in ProtocolOptions.SUDOKU_HTTPMASK_MODES) {
                                FilterChip(selected = suMaskMode == m, onClick = { suMaskMode = m }, label = { Text(m) })
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = suMaskTls, onCheckedChange = { suMaskTls = it })
                            Text("HTTPMask TLS (HTTPS)", style = MaterialTheme.typography.bodyMedium)
                        }
                        Text("Mux", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (m in ProtocolOptions.SUDOKU_HTTPMASK_MUX) {
                                FilterChip(selected = suMaskMux == m, onClick = { suMaskMux = m }, label = { Text(m.ifBlank { "off" }) })
                            }
                        }
                        OutlinedTextField(suMaskHost, { suMaskHost = it }, Modifier.fillMaxWidth(), label = { Text("HTTPMask Host / SNI") }, singleLine = true)
                        OutlinedTextField(suMaskPath, { suMaskPath = it }, Modifier.fillMaxWidth(), label = { Text("HTTPMask Path root") }, singleLine = true)
                    }
                    OutlinedTextField(suCustomTable, { suCustomTable = it }, Modifier.fillMaxWidth(), label = { Text("Custom table (t, optional)") }, singleLine = true)
                    OutlinedTextField(suCustomTables, { suCustomTables = it }, Modifier.fillMaxWidth(), label = { Text("Custom tables rotation (ts, comma-separated)") }, singleLine = true)
                } else if (proto == Protocol.MIERU && structured) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !miIsDomain, onClick = { miIsDomain = false }, label = { Text("IP") })
                        FilterChip(selected = miIsDomain, onClick = { miIsDomain = true }, label = { Text("Domain") })
                        FilterChip(selected = miTransport == "TCP", onClick = { miTransport = "TCP" }, label = { Text("TCP") })
                        FilterChip(selected = miTransport == "UDP", onClick = { miTransport = "UDP" }, label = { Text("UDP") })
                    }
                    OutlinedTextField(miHost, { miHost = it }, Modifier.fillMaxWidth(), label = { Text(if (miIsDomain) "Domain" else "IP address") }, singleLine = true)
                    OutlinedTextField(miPort, { miPort = it }, Modifier.fillMaxWidth(), label = { Text(if (ru) "Порт или диапазон (2012-2022)" else "Port or range (2012-2022)") }, singleLine = true)
                    OutlinedTextField(miUser, { miUser = it }, Modifier.fillMaxWidth(), label = { Text("Username") }, singleLine = true)
                    OutlinedTextField(miPass, { miPass = it }, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    OutlinedTextField(miMtu, { miMtu = it }, Modifier.fillMaxWidth(), label = { Text("MTU (1280–1400)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Text("Multiplexing", style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (lvl in ProtocolOptions.MIERU_MULTIPLEXING) {
                            FilterChip(selected = miMux == lvl, onClick = { miMux = lvl }, label = { Text(lvl.removePrefix("MULTIPLEXING_")) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = miHandshake == "HANDSHAKE_STANDARD", onClick = { miHandshake = "HANDSHAKE_STANDARD" }, label = { Text("Standard") })
                        FilterChip(selected = miHandshake == "HANDSHAKE_NO_WAIT", onClick = { miHandshake = "HANDSHAKE_NO_WAIT" }, label = { Text("0-RTT") })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = miTcpFrag, onCheckedChange = { miTcpFrag = it })
                        Text("TCP Fragment (Mieru 3.41)", style = MaterialTheme.typography.bodyMedium)
                    }
                    if (miTcpFrag) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = miTcpFragTarget.isBlank(), onClick = { miTcpFragTarget = "" }, label = { Text("Auto") })
                            FilterChip(selected = miTcpFragTarget == "TCP_FRAGMENT_TARGET_SESSION", onClick = { miTcpFragTarget = "TCP_FRAGMENT_TARGET_SESSION" }, label = { Text("Session") })
                            FilterChip(selected = miTcpFragTarget == "TCP_FRAGMENT_TARGET_FIRST_WRITE", onClick = { miTcpFragTarget = "TCP_FRAGMENT_TARGET_FIRST_WRITE" }, label = { Text("FirstWrite") })
                        }
                    }
                    Text("Low Entropy", style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = miLowEntropy.isBlank(), onClick = { miLowEntropy = "" }, label = { Text("Auto") })
                        for (m in ProtocolOptions.MIERU_LOW_ENTROPY_MODES) {
                            FilterChip(selected = miLowEntropy == m, onClick = { miLowEntropy = m }, label = { Text(m.removePrefix("LOW_ENTROPY_MODE_")) })
                        }
                    }
                    Text("Nonce", style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = miNonceType.isBlank(), onClick = { miNonceType = "" }, label = { Text("Auto") })
                        for (n in ProtocolOptions.MIERU_NONCE_TYPES) {
                            FilterChip(selected = miNonceType == n, onClick = { miNonceType = n }, label = { Text(n.removePrefix("NONCE_TYPE_")) })
                        }
                    }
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
                    proto == Protocol.VETROFF && structured -> {
                        val list = vtServers.lines().map { it.trim() }.filter { it.isNotEmpty() }
                        if (list.isEmpty() || vtUser.isBlank() || vtPass.isBlank()) null
                        else runCatching {
                            ProfileForm.buildVetroff(
                                ProfileForm.VetroffFields(
                                    servers = list,
                                    username = vtUser,
                                    password = vtPass,
                                    transport = vtTransport,
                                    tlsBackend = vtTls,
                                    sni = vtSni.trim(),
                                    pinSha256 = vtPin.trim(),
                                    balance = vtBalance,
                                    pipeline = vtPipeline,
                                    bond = vtBond || vtTransport == "vat",
                                    bondUdp = vtBondUdp,
                                    discover = vtDiscover,
                                    h3Fallback = if (vtH3Fallback) "h2" else "",
                                    padding = vtPadding,
                                    adaptivePadding = vtAdaptivePadding,
                                    adaptiveFragmentation = vtAdaptiveFrag,
                                    trafficShaping = vtTrafficShaping,
                                    protocolPolicy = vtInit?.protocolPolicy.orEmpty(),
                                    xhttpPath = vtInit?.xhttpPath.orEmpty(),
                                    xhttpHost = vtInit?.xhttpHost.orEmpty(),
                                    timingJitter = vtInit?.timingJitter.orEmpty(),
                                    browserProfile = vtBrowser,
                                    version = if (vtBrowser.isNotBlank() || !vtInit?.realityJson.isNullOrBlank()) 2 else 1,
                                    security = vtInit?.security.orEmpty(),
                                    realityJson = vtInit?.realityJson.orEmpty(),
                                    probeKey = vtInit?.probeKey.orEmpty(),
                                    connectTimeout = vtInit?.connectTimeout.orEmpty(),
                                    attemptTimeout = vtInit?.attemptTimeout.orEmpty(),
                                )
                            )
                        }.getOrNull()
                    }
                    proto == Protocol.HYSTERIA && structured -> {
                        val port = hyPort.trim().toIntOrNull()
                        if (hyHost.isBlank() || port == null || port !in 1..65535) null
                        else runCatching {
                            ProfileForm.buildHysteria(
                                ProfileForm.HysteriaFields(hyHost.trim(), port, hyAuth, hySni.trim(), hyObfs.trim(), hyObfsPass, hyPin.trim(), hyEch.trim(), hyInsecure, hyMport.trim()),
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
                    proto == Protocol.SUDOKU && structured -> {
                        val port = suPort.trim().toIntOrNull()
                        if (suHost.isBlank() || suKey.isBlank() || port == null || port !in 1..65535) null
                        else runCatching {
                            ProfileForm.buildSudoku(
                                ProfileForm.SudokuFields(
                                    host = suHost.trim(),
                                    port = port,
                                    key = suKey.trim(),
                                    aead = suAead,
                                    ascii = suAscii,
                                    packedDownlink = suPacked,
                                    disableHttpMask = suDisableMask,
                                    httpMaskMode = suMaskMode,
                                    httpMaskTls = suMaskTls,
                                    httpMaskHost = suMaskHost.trim(),
                                    httpMaskMux = suMaskMux,
                                    httpMaskPath = suMaskPath.trim(),
                                    customTable = suCustomTable.trim(),
                                    customTables = suCustomTables.split(',').map { it.trim() }.filter { it.isNotEmpty() },
                                ),
                                title,
                            )
                        }.getOrNull()
                    }
                    proto == Protocol.MIERU && structured -> {
                        val portStr = miPort.trim()
                        val singlePort = portStr.toIntOrNull()
                        val isRange = '-' in portStr && singlePort == null
                        val mtu = miMtu.trim().toIntOrNull() ?: 1400
                        if (miHost.isBlank() || miUser.isBlank() || miPass.isBlank() || (!isRange && (singlePort == null || singlePort !in 1..65535))) null
                        else runCatching {
                            ProfileForm.buildMieru(
                                ProfileForm.MieruFields(
                                    profileName = mieruInit?.profileName ?: "default",
                                    host = miHost.trim(),
                                    isDomain = miIsDomain,
                                    port = singlePort ?: 2012,
                                    portRange = if (isRange) portStr else "",
                                    transport = miTransport,
                                    username = miUser,
                                    password = miPass,
                                    mtu = mtu.coerceIn(1280, 1400),
                                    multiplexing = miMux,
                                    handshakeMode = miHandshake,
                                    tcpFragment = miTcpFrag,
                                    tcpFragmentTarget = if (miTcpFrag) miTcpFragTarget else "",
                                    lowEntropyMode = miLowEntropy,
                                    nonceType = miNonceType,
                                )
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
