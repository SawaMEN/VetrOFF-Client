package app.vetroff.client.ui

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.vetroff.client.AppLocale
import app.vetroff.client.AppRouting
import app.vetroff.client.AppRoutingMode
import app.vetroff.client.R
import app.vetroff.client.core.DnsFilterPolicy
import app.vetroff.client.core.RouteExclusions
import app.vetroff.client.core.TrafficFilterPresets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Exact Material 3 port of hiddify-app's NativePrivacyOverviewScreen (Hero card + One-tap Configure/Restore + What is configured + Accordion cards). */
@Composable
internal fun PrivacyOverviewScreen(
    state: VetroffUiState,
    actions: VetroffActions,
    onOpenPerApp: () -> Unit,
    onOpenRegionalApps: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    val scheme = MaterialTheme.colorScheme
    var expanded by rememberSaveable { mutableStateOf(setOf("routing")) }
    var routesDialog by remember { mutableStateOf(false) }
    var customDnsDialog by remember { mutableStateOf(false) }

    fun toggle(key: String) {
        expanded = if (key in expanded) expanded - key else expanded + key
    }

    val protectedActive = state.privacyConfigured || state.lockdown || state.trafficFilters.anyActive ||
        state.appRouting.mode != AppRoutingMode.ALL || state.tunnelSettings.autoRecover

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(if (ru) "Приватность" else "Privacy")
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Hero Status Card + One-Tap Configure & Restore (exact hiddify-app layout)
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerLow),
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Box(
                            Modifier
                                .size(52.dp)
                                .background(
                                    if (protectedActive) scheme.primaryContainer else scheme.surfaceContainerHighest,
                                    RoundedCornerShape(16.dp),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painterResource(if (protectedActive) R.drawable.privacy_shield_filled else R.drawable.privacy_shield),
                                null,
                                Modifier.size(26.dp),
                                tint = if (protectedActive) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                when {
                                    state.lockdown -> if (ru) "Системная защита от утечек активна" else "System leak protection active"
                                    state.privacyConfigured -> if (ru) "Защита приватности настроена" else "Privacy preset configured"
                                    state.alwaysOn -> if (ru) "Постоянный VPN включён" else "Always-on VPN enabled"
                                    else -> if (ru) "Защита и маршрутизация" else "Protection & routing"
                                },
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (ru) "В один клик включите обход локальных приложений, блокировку рекламы/трекеров и автовосстановление VPN."
                                else "One-tap preset enables local app bypass, ad/tracker/malware DNS filters, and VPN auto-recovery.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }

                    NativeButton(
                        onClick = actions::configurePrivacyPreset,
                        enabled = state.editable,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(painterResource(R.drawable.privacy_auto), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (state.privacyConfigured) (if (ru) "Обновить защиту" else "Re-apply privacy preset")
                            else (if (ru) "Настроить защиту" else "Configure privacy"),
                        )
                    }

                    if (state.privacyCanRestore) {
                        NativeOutlinedButton(
                            onClick = actions::restorePrivacyPreset,
                            enabled = state.editable,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(painterResource(R.drawable.privacy_restore), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (ru) "Восстановить предыдущие" else "Restore previous settings")
                        }
                    }
                }
            }

            // "What is configured" summary card (matches hiddify-app NativePrivacyOverviewScreen)
            NativeSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (ru) "Что настроено" else "What is configured",
                        style = MaterialTheme.typography.titleMedium,
                        color = scheme.primary,
                    )
                    PrivacySummaryItem(
                        icon = R.drawable.privacy_apps,
                        title = if (ru) "Маршрутизация приложений" else "App routing",
                        detail = if (state.appRouting.mode == AppRoutingMode.ALL) state.appRouting.mode.title
                        else "${state.appRouting.mode.title} (${state.appRouting.selection.size})",
                        active = state.appRouting.mode != AppRoutingMode.ALL,
                        onClick = onOpenPerApp,
                    )
                    PrivacySummaryItem(
                        icon = R.drawable.privacy_dns,
                        title = if (ru) "DNS-фильтры трафика" else "Traffic DNS filters",
                        detail = if (state.trafficFilters.anyActive) (if (ru) "Активно правил: ${state.trafficFilters.ruleCount()}" else "${state.trafficFilters.ruleCount()} active rules")
                        else (if (ru) "Выключены" else "Off"),
                        active = state.trafficFilters.anyActive,
                        onClick = { if ("filters" !in expanded) toggle("filters") },
                    )
                    PrivacySummaryItem(
                        icon = R.drawable.native_refresh,
                        title = if (ru) "Автовосстановление и IPv6" else "Recovery & IPv6",
                        detail = buildString {
                            append(if (state.tunnelSettings.autoRecover) (if (ru) "Автовосстановление ВКЛ" else "Auto-recover ON") else (if (ru) "Автовосстановление ВЫКЛ" else "Auto-recover OFF"))
                            append(" · ")
                            append(if (state.tunnelSettings.ipv6) "IPv4/IPv6" else "IPv4-only")
                        },
                        active = state.tunnelSettings.autoRecover,
                        onClick = { if ("protection" !in expanded) toggle("protection") },
                    )
                    PrivacySummaryItem(
                        icon = R.drawable.privacy_security,
                        title = if (ru) "Блокировка без VPN (Android)" else "Android VPN lockdown",
                        detail = when {
                            state.lockdown -> if (ru) "Включена в системе" else "Enabled in Android"
                            state.alwaysOn -> if (ru) "Постоянный VPN (без блокировки)" else "Always-on (lockdown off)"
                            else -> if (ru) "Настраивается в системе Android" else "Configure in Android VPN settings"
                        },
                        active = state.lockdown || state.alwaysOn,
                        onClick = actions::openAndroidVpnSettings,
                    )
                }
            }

            // Category 1: App & Regional Routing
            AccordionCard(
                title = if (ru) "Маршрутизация приложений" else "App routing",
                summary = if (state.appRouting.mode == AppRoutingMode.ALL) state.appRouting.mode.title
                else "${state.appRouting.mode.title} · ${state.appRouting.selection.size}",
                icon = R.drawable.privacy_route_outline,
                expanded = "routing" in expanded,
                onToggle = { toggle("routing") },
            ) {
                NativeSettingsLink(
                    title = if (ru) "Выбор приложений" else "Per-app VPN list",
                    icon = R.drawable.settings_layers,
                    summary = "${state.appRouting.mode.title} · ${state.appRouting.selection.size}",
                    onClick = onOpenPerApp,
                )
                HorizontalDivider(Modifier.padding(start = 74.dp), color = scheme.outlineVariant.copy(alpha = 0.4f))
                NativeSettingsLink(
                    title = if (ru) "Региональные приложения" else "Regional app presets",
                    icon = R.drawable.privacy_apps,
                    summary = if (ru) "Обход банков/локальных сервисов · все 5 протоколов" else "One-tap bypass & service presets · all 5 cores",
                    onClick = onOpenRegionalApps,
                )
                HorizontalDivider(Modifier.padding(start = 74.dp), color = scheme.outlineVariant.copy(alpha = 0.4f))
                NativeSettingsLink(
                    title = if (ru) "Экспорт правил приложений" else "Export app rules",
                    icon = R.drawable.native_file,
                    summary = if (ru) "Через VPN: ${state.appRouting.included.size} · Вне VPN: ${state.appRouting.excluded.size}"
                    else "VPN: ${state.appRouting.included.size} · Bypass: ${state.appRouting.excluded.size}",
                    enabled = !state.readingDocument,
                    onClick = actions::exportAppRoutingBackup,
                )
                HorizontalDivider(Modifier.padding(start = 74.dp), color = scheme.outlineVariant.copy(alpha = 0.4f))
                NativeSettingsLink(
                    title = if (ru) "Восстановить правила приложений" else "Restore app rules",
                    icon = R.drawable.privacy_restore,
                    summary = if (ru) "Загрузить из JSON-файла" else "Load from JSON file",
                    enabled = state.editable,
                    onClick = actions::restoreAppRoutingBackup,
                )
            }

            // Category 2: Connection & VPN Protection
            val tunnel = state.tunnelSettings
            AccordionCard(
                title = if (ru) "Защита подключения и VPN" else "Connection & VPN protection",
                summary = if (state.lockdown) (if (ru) "Системная блокировка активна" else "System lockdown active")
                else if (tunnel.autoRecover) (if (ru) "Автовосстановление включено" else "Auto-recovery enabled")
                else (if (ru) "Стандартный режим" else "Standard mode"),
                icon = R.drawable.privacy_security,
                expanded = "protection" in expanded,
                onToggle = { toggle("protection") },
            ) {
                NativeSwitchRow(
                    title = if (ru) "Автовосстановление VPN" else "VPN auto-recovery",
                    summary = if (ru) "Перезапуск туннеля после смены сети или обрыва ядра" else "Restart tunnel on network change or core exit",
                    icon = null,
                    checked = tunnel.autoRecover,
                    enabled = state.editable,
                ) { actions.saveTunnelSettings(tunnel.copy(autoRecover = it)) }
                NativeSwitchRow(
                    title = if (ru) "IPv6 через VPN" else "IPv6 through VPN",
                    summary = if (ru) "Выключите, чтобы заблокировать утечки IPv6 для VPN-приложений" else "Disable to block IPv6 traffic for VPN apps",
                    icon = null,
                    checked = tunnel.ipv6,
                    enabled = state.editable,
                ) { actions.saveTunnelSettings(tunnel.copy(ipv6 = it)) }
                NativeSwitchRow(
                    title = if (ru) "VetroffProxy: только TCP" else "VetroffProxy: TCP-only",
                    summary = if (ru) "Использовать только TCP при блокировке UDP провайдером" else "Force TCP when ISP blocks UDP",
                    icon = null,
                    checked = tunnel.vetroffTcpOnly,
                    enabled = state.editable,
                ) { actions.saveTunnelSettings(tunnel.copy(vetroffTcpOnly = it)) }
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.4f))
                NativeSettingsLink(
                    title = if (ru) "Системный Kill Switch (Android)" else "Android VPN lockdown",
                    icon = R.drawable.privacy_security_filled,
                    summary = if (state.lockdown) (if (ru) "Блокировка трафика без VPN включена" else "Block connections without VPN enabled")
                    else (if (ru) "Открыть системные настройки VPN Android" else "Open Android system VPN settings"),
                    onClick = actions::openAndroidVpnSettings,
                )
            }

            // Category 3: Traffic & DNS Filters
            val filters = state.trafficFilters
            AccordionCard(
                title = if (ru) "Фильтры трафика и DNS" else "Traffic & DNS filters",
                summary = if (filters.anyActive) (if (ru) "Активных правил: ${filters.ruleCount()}" else "Active rules: ${filters.ruleCount()}")
                else (if (ru) "Выключены" else "Off"),
                icon = R.drawable.privacy_dns,
                expanded = "filters" in expanded,
                onToggle = { toggle("filters") },
            ) {
                NativeSwitchRow(
                    title = if (ru) "Реклама и трекеры" else "Ads & trackers",
                    summary = if (ru) "${TrafficFilterPresets.ADS_AND_TRACKERS.size} доменов (Sudoku, Hysteria2, Mieru)"
                    else "${TrafficFilterPresets.ADS_AND_TRACKERS.size} domains (Sudoku, Hysteria2, Mieru)",
                    icon = null,
                    checked = filters.blockAds,
                    enabled = state.editable,
                ) { actions.saveTrafficFilters(filters.copy(blockAds = it)) }
                NativeSwitchRow(
                    title = if (ru) "Телеметрия и аналитика" else "Telemetry & analytics",
                    summary = "${TrafficFilterPresets.TELEMETRY.size} " + (if (ru) "доменов" else "domains"),
                    icon = null,
                    checked = filters.blockTelemetry,
                    enabled = state.editable,
                ) { actions.saveTrafficFilters(filters.copy(blockTelemetry = it)) }
                NativeSwitchRow(
                    title = if (ru) "Вредоносные и майнеры" else "Malware & miners",
                    summary = "${TrafficFilterPresets.MALWARE.size} " + (if (ru) "доменов" else "domains"),
                    icon = null,
                    checked = filters.blockMalware,
                    enabled = state.editable,
                ) { actions.saveTrafficFilters(filters.copy(blockMalware = it)) }
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.4f))
                val customCount = filters.customRules.lineSequence().count { it.isNotBlank() }
                NativeSettingsLink(
                    title = if (ru) "Пользовательские домены" else "Custom domain rules",
                    icon = R.drawable.settings_dns,
                    summary = if (customCount == 0) (if (ru) "Не заданы" else "None") else "$customCount",
                    enabled = state.editable,
                    onClick = { customDnsDialog = true },
                )
            }

            // Category 4: IP Route Exclusions (Android 13+)
            AccordionCard(
                title = if (ru) "IP-исключения (CIDR)" else "IP route exclusions (CIDR)",
                summary = if (Build.VERSION.SDK_INT < 33) (if (ru) "Требуется Android 13+" else "Requires Android 13+")
                else if (state.excludedRoutes.isEmpty()) (if (ru) "Не заданы" else "None")
                else (if (ru) "Подсетей вне VPN: ${state.excludedRoutes.size}" else "${state.excludedRoutes.size} subnets bypassed"),
                icon = R.drawable.privacy_network,
                expanded = "ip" in expanded,
                onToggle = { toggle("ip") },
            ) {
                NativeSettingsLink(
                    title = if (ru) "Редактировать список CIDR" else "Edit CIDR list",
                    icon = R.drawable.privacy_route,
                    summary = if (state.excludedRoutes.isEmpty()) "192.168.1.0/24…" else state.excludedRoutes.take(3).joinToString(", "),
                    enabled = state.editable && Build.VERSION.SDK_INT >= 33,
                    onClick = { routesDialog = true },
                )
            }

            // Honest scope disclaimer matching hiddify-app Privacy footer
            Text(
                if (!state.editable) {
                    if (ru) "Остановите VPN, чтобы изменить правила маршрутизации и фильтры."
                    else "Disconnect VPN to change routing rules and filters."
                } else {
                    if (ru) "Маршрутизация приложений работает на всех 5 ядрах через Android VpnService. Локальная фильтрация UDP DNS применяется для Sudoku, Hysteria2 и Mieru."
                    else "Per-app routing applies natively across all 5 cores via Android VpnService. Local UDP DNS filtering applies to Sudoku, Hysteria2, and Mieru."
                },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }

    if (routesDialog) {
        var text by rememberSaveable { mutableStateOf(state.excludedRoutes.joinToString("\n")) }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { routesDialog = false },
            title = { Text(if (ru) "IP-исключения (CIDR)" else "IP exclusions (CIDR)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (ru) "Одна подсеть CIDR на строку (например 192.168.1.0/24). Максимум 128."
                        else "One CIDR subnet per line (e.g. 192.168.1.0/24). Max 128.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it; err = null },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 4,
                        maxLines = 8,
                        isError = err != null,
                        supportingText = err?.let { m -> { Text(m) } },
                    )
                }
            },
            confirmButton = {
                NativeTextButton(onClick = {
                    val parsed = runCatching { RouteExclusions.parse(text) }
                    if (parsed.isFailure) err = if (ru) "Некорректная или служебная подсеть" else "Invalid or reserved CIDR"
                    else {
                        actions.saveExcludedRoutes(parsed.getOrThrow())
                        routesDialog = false
                    }
                }) { Text(if (ru) "Сохранить" else "Save") }
            },
            dismissButton = { NativeTextButton(onClick = { routesDialog = false }) { Text(if (ru) "Отмена" else "Cancel") } },
        )
    }

    if (customDnsDialog) {
        var text by rememberSaveable { mutableStateOf(state.trafficFilters.customRules) }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { customDnsDialog = false },
            title = { Text(if (ru) "Домены для блокировки (UDP DNS)" else "Blocked domains (UDP DNS)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (ru) "Один домен или *.поддомен на строку. Работает для Sudoku, Hysteria2 и Mieru."
                        else "One domain or *.subdomain per line. Works for Sudoku, Hysteria2, and Mieru.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it; err = null },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("ads.example.com\n*.tracker.org") },
                        minLines = 4,
                        maxLines = 8,
                        isError = err != null,
                        supportingText = err?.let { m -> { Text(m) } },
                    )
                }
            },
            confirmButton = {
                NativeTextButton(onClick = {
                    val validated = runCatching { DnsFilterPolicy.rules(text) }
                    if (validated.isFailure) err = if (ru) "Некорректный домен или превышен лимит" else "Invalid domain or limit exceeded"
                    else {
                        actions.saveTrafficFilters(state.trafficFilters.copy(customRules = validated.getOrThrow()))
                        customDnsDialog = false
                    }
                }) { Text(if (ru) "Сохранить" else "Save") }
            },
            dismissButton = { NativeTextButton(onClick = { customDnsDialog = false }) { Text(if (ru) "Отмена" else "Cancel") } },
        )
    }
}

private data class InstalledAppItem(
    val pkg: String,
    val label: String,
    val system: Boolean,
    val launcher: Boolean,
    val icon: Bitmap?,
)

@Composable
private fun PrivacySummaryItem(
    icon: Int,
    title: String,
    detail: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = if (active) scheme.primary else scheme.onSurfaceVariant,
        )
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
        Icon(
            painterResource(R.drawable.native_chevron),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = scheme.onSurfaceVariant,
        )
    }
}

private fun Drawable.toSmallBitmap(sizePx: Int = 72): Bitmap? = runCatching {
    if (this is BitmapDrawable && bitmap != null) return bitmap
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    setBounds(0, 0, sizePx, sizePx)
    draw(canvas)
    bmp
}.getOrNull()

@Composable
internal fun PerAppScreen(
    state: VetroffUiState,
    actions: VetroffActions,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    var draft by remember(state.appRouting) { mutableStateOf(state.appRouting) }
    var search by rememberSaveable { mutableStateOf("") }
    var hideSystem by rememberSaveable { mutableStateOf(true) }
    var allSystem by rememberSaveable { mutableStateOf(false) }
    var apps by remember { mutableStateOf<List<InstalledAppItem>?>(null) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val launcherPkgs = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .mapTo(mutableSetOf()) { it.activityInfo.packageName }
            pm.getInstalledApplications(0)
                .filter { it.packageName != context.packageName }
                .distinctBy { it.packageName }
                .map { info ->
                    val sys = info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                    val title = runCatching { pm.getApplicationLabel(info).toString() }.getOrDefault(info.packageName)
                    val icon = runCatching { pm.getApplicationIcon(info).toSmallBitmap() }.getOrNull()
                    InstalledAppItem(info.packageName, title, sys, info.packageName in launcherPkgs, icon)
                }.sortedBy { it.label.lowercase() }
        }
    }

    val selecting = draft.mode != AppRoutingMode.ALL
    val visible = remember(apps, draft, search, hideSystem, allSystem) {
        val list = apps.orEmpty()
        if (!selecting) emptyList()
        else list.filter { app ->
            (allSystem || app.launcher || app.pkg in draft.selection) &&
                (!hideSystem || !app.system || app.pkg in draft.selection) &&
                (app.label.contains(search.trim(), true) || app.pkg.contains(search.trim(), true))
        }.sortedBy { it.pkg !in draft.selection }
    }

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(
            title = if (ru) "Приложения" else "Per-app routing",
            onBack = onBack,
            actions = {
                if (selecting && state.editable && draft.selection.isNotEmpty()) {
                    NativeTextButton(onClick = { draft = draft.withSelection(emptySet()) }) {
                        Text(if (ru) "Сбросить" else "Clear")
                    }
                }
            },
        )
        Column(Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val modes = listOf(
                    AppRoutingMode.ALL to (if (ru) "Все" else "All"),
                    AppRoutingMode.EXCLUDE to (if (ru) "Кроме" else "Exclude"),
                    AppRoutingMode.INCLUDE to (if (ru) "Только" else "Include"),
                )
                modes.forEachIndexed { idx, (mode, title) ->
                    SegmentedButton(
                        selected = draft.mode == mode,
                        onClick = { if (state.editable) draft = draft.copy(mode = mode) },
                        shape = SegmentedButtonDefaults.itemShape(idx, modes.size),
                        enabled = state.editable,
                        label = { Text(title, maxLines = 1) },
                    )
                }
            }
            if (selecting) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(if (ru) "Поиск по названию или пакету…" else "Search name or package…") },
                    leadingIcon = { Icon(painterResource(R.drawable.native_search), null, Modifier.size(20.dp)) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = hideSystem,
                        onClick = { hideSystem = !hideSystem; if (hideSystem) allSystem = false },
                        label = { Text(if (ru) "Без системных" else "Hide system") },
                    )
                    FilterChip(
                        selected = allSystem,
                        onClick = { allSystem = !allSystem; if (allSystem) hideSystem = false },
                        label = { Text(if (ru) "Все пакеты" else "All packages") },
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    !selecting -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            if (ru) "VPN применяется ко всем приложениям" else "VPN applies to all apps",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    apps == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(if (ru) "Загрузка списка приложений…" else "Loading installed apps…")
                    }
                    visible.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(if (ru) "Ничего не найдено" else "No apps found", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(visible, key = { it.pkg }) { app ->
                            val checked = app.pkg in draft.selection
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = state.editable) {
                                        val next = if (checked) draft.selection - app.pkg else draft.selection + app.pkg
                                        draft = draft.withSelection(next)
                                    }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (app.icon != null) {
                                    Image(app.icon.asImageBitmap(), null, Modifier.size(36.dp))
                                } else {
                                    NativeIconBadge(R.drawable.privacy_apps)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(app.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(app.pkg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Checkbox(checked = checked, onCheckedChange = null, enabled = state.editable)
                            }
                        }
                    }
                }
            }
            val canSave = state.editable && (draft.mode != AppRoutingMode.INCLUDE || draft.included.isNotEmpty())
            NativeButton(
                onClick = {
                    actions.saveAppRouting(draft, if (ru) "Маршрутизация приложений сохранена" else "App routing saved")
                    onBack()
                },
                enabled = canSave,
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            ) {
                Text(if (ru) "Сохранить (${draft.selection.size})" else "Save (${draft.selection.size})")
            }
        }
    }
}

@Composable
internal fun RegionalAppsScreen(
    state: VetroffUiState,
    actions: VetroffActions,
    onOpenPerApp: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    val catalogue = remember(context) { RegionalCatalogueLoader.load(context) }
    val installed = remember(context) {
        runCatching { context.packageManager.getInstalledApplications(0).mapTo(mutableSetOf()) { it.packageName } }.getOrDefault(emptySet())
    }
    val detectedRu = remember(catalogue, installed) { catalogue.ruBypassPackages.filter { it in installed } }
    val detectedServices = remember(catalogue, installed) {
        catalogue.proxyServices.mapNotNull { svc ->
            val found = svc.packages.filter { it in installed }
            if (found.isEmpty()) null else svc to found
        }
    }

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(if (ru) "Региональные приложения" else "Regional app presets", onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            NativeSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (ru) "Обход российских приложений (банки, госуслуги, маркетплейсы)"
                        else "Bypass Russian VPN-aware apps",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        if (ru) "Найдено на устройстве: ${detectedRu.size} из ${catalogue.ruBypassPackages.size}. Работает нативно через Android VpnService на всех 5 ядрах."
                        else "Detected on device: ${detectedRu.size} of ${catalogue.ruBypassPackages.size}. Works natively across all 5 cores.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    NativeButton(
                        onClick = {
                            val updated = state.appRouting.copy(
                                mode = AppRoutingMode.EXCLUDE,
                                excluded = state.appRouting.excluded + detectedRu,
                            )
                            actions.saveAppRouting(
                                updated,
                                if (ru) "Исключено приложений: ${detectedRu.size}" else "Excluded ${detectedRu.size} apps",
                            )
                        },
                        enabled = state.editable && detectedRu.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (ru) "Исключить найденные (${detectedRu.size})" else "Exclude detected (${detectedRu.size})")
                    }
                }
            }

            if (detectedServices.isNotEmpty()) {
                Text(
                    if (ru) "Сервисы через VPN (режим «Только выбранные»)" else "Services through VPN (Include-only)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 6.dp, start = 4.dp),
                )
                NativeSurface(Modifier.fillMaxWidth()) {
                    Column {
                        detectedServices.forEachIndexed { idx, (svc, pkgs) ->
                            if (idx > 0) HorizontalDivider(Modifier.padding(start = 74.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            val active = state.appRouting.mode == AppRoutingMode.INCLUDE && pkgs.all { it in state.appRouting.included }
                            NativeSwitchRow(
                                title = svc.name,
                                summary = pkgs.joinToString(", "),
                                icon = R.drawable.privacy_apps,
                                checked = active,
                                enabled = state.editable,
                            ) { checked ->
                                val nextIncluded = if (checked) state.appRouting.included + pkgs else state.appRouting.included - pkgs.toSet()
                                val nextMode = if (checked) AppRoutingMode.INCLUDE else if (nextIncluded.isEmpty()) AppRoutingMode.ALL else AppRoutingMode.INCLUDE
                                actions.saveAppRouting(state.appRouting.copy(mode = nextMode, included = nextIncluded))
                            }
                        }
                    }
                }
            }

            NativeSurface(Modifier.fillMaxWidth()) {
                NativeSettingsLink(
                    title = if (ru) "Открыть полный список приложений" else "Open full app list",
                    icon = R.drawable.settings_layers,
                    summary = "${state.appRouting.mode.title} · ${state.appRouting.selection.size}",
                    onClick = onOpenPerApp,
                )
            }
        }
    }
}
