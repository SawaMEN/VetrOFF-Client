package app.vetroff.client.ui

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.vetroff.client.AppLocale
import app.vetroff.client.core.AppPath
import app.vetroff.client.core.AppRouting
import app.vetroff.client.core.AppRoutingMode
import app.vetroff.client.R
import app.vetroff.client.core.DnsFilterPolicy
import app.vetroff.client.core.RouteExclusions
import app.vetroff.client.PrivacySetup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun PrivacyOverviewScreen(
    state: VetroffUiState,
    actions: VetroffActions,
    expanded: Set<String>,
    scrollState: ScrollState,
    editApps: (AppRoutingMode) -> Unit,
    onToggle: (String) -> Unit,
    navigate: (String) -> Unit,
) {
    val ru = AppLocale.isRussian(LocalContext.current)
    val scheme = MaterialTheme.colorScheme
    val settings = state.tunnelSettings
    val routing = state.appRouting
    val filters = state.trafficFilters
    val configured = PrivacySetup.current(settings, state.lanConfig.enabled) == PrivacySetup.recommended
    val changeRules = !state.busy
    val onOpenPerApp = { editApps(routing.mode) }
    val onOpenRegionalApps = { navigate(PAGE_REGIONAL_APPS) }
    var restoreDialog by rememberSaveable { mutableStateOf(false) }
    var routesDialog by rememberSaveable { mutableStateOf(false) }
    var customDnsDialog by rememberSaveable { mutableStateOf(false) }
    val count = routing.selection.size
    val routeTitle = when (routing.mode) {
        AppRoutingMode.ALL -> if (ru) "Все приложения через VPN" else "All apps via VPN"
        AppRoutingMode.EXCLUDE -> if (ru) "В обход VPN · $count" else "Bypassing VPN · $count"
        AppRoutingMode.INCLUDE -> if (ru) "Только выбранные · $count" else "Selected apps only · $count"
    }
    val dns = settings.dns4 + if (settings.ipv6) "  ·  ${settings.dns6}" else ""
    val recover = settings.autoRecover || settings.autoBalance

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(if (ru) "Скрытие VPN" else "VPN privacy")
        Column(Modifier.weight(1f).verticalScroll(scrollState).padding(horizontal = 16.dp)
            .padding(top = 12.dp, bottom = 28.dp)) {
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Box(Modifier.size(52.dp).background(
                        if (configured) scheme.primaryContainer else scheme.surfaceContainerHighest,
                        RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                        Icon(painterResource(if (configured) R.drawable.privacy_shield_filled else R.drawable.privacy_shield),
                            null, Modifier.size(24.dp), tint = if (configured) scheme.onPrimaryContainer else scheme.onSurfaceVariant)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(if (configured) (if (ru) "Автонастройка применена" else "Quick setup applied")
                            else if (ru) "Настройка в одно нажатие" else "One-tap setup",
                            style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(6.dp))
                        Text(when {
                            configured && ru -> "MTU 1400, DNS Cloudflare и автовосстановление. Раздача VPN выключена."
                            configured -> "MTU 1400, Cloudflare DNS and automatic recovery. VPN sharing is off."
                            ru -> "Установит MTU 1400 и DNS Cloudflare, включит автовосстановление и отключит раздачу VPN. Списки приложений и исключения сохранятся."
                            else -> "Set MTU to 1400, use Cloudflare DNS, enable recovery and stop VPN sharing. App lists and exclusions stay unchanged."
                        }, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            NativeButton({ actions.updatePrivacy(false) }, Modifier.fillMaxWidth().heightIn(min = 52.dp),
                enabled = state.canConfigure && !configured) {
                Icon(painterResource(R.drawable.privacy_auto), null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (configured) (if (ru) "Автонастройка применена" else "Quick setup applied")
                    else if (ru) "Настроить автоматически" else "Set up automatically")
            }
            if (state.privacyBackup != null) {
                Spacer(Modifier.height(10.dp))
                NativeOutlinedButton({ restoreDialog = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    enabled = state.canConfigure) {
                    Icon(painterResource(R.drawable.privacy_restore), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (ru) "Вернуть всё как было" else "Restore previous settings")
                }
            }
            if (!state.canConfigure && !state.privacyPending) {
                Text(if (ru) "Для автонастройки и отката отключите VPN. Правила ниже можно изменить сейчас."
                    else "Disconnect to use quick setup or restore. You can edit the rules below now.",
                    Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            PrivacyPending(state, actions, ru)

            Spacer(Modifier.height(24.dp))
            Text(if (ru) "Что настроено" else "Current settings", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            Card(Modifier.fillMaxWidth()) {
                PrivacyFeature(R.drawable.privacy_apps, if (ru) "Маршрутизация приложений" else "App routing",
                    routeTitle, onOpenPerApp)
                PrivacyFeature(R.drawable.privacy_dns, if (ru) "DNS по умолчанию" else "Default DNS",
                    dns, { navigate(PAGE_DNS) }, divider = true)
                if (state.excludedRoutes.isNotEmpty()) {
                    PrivacyFeature(R.drawable.privacy_route, if (ru) "Исключения IP" else "IP exclusions",
                        if (ru) "Подсетей в обход VPN · ${state.excludedRoutes.size}" else "Bypassed subnets · ${state.excludedRoutes.size}",
                        if (Build.VERSION.SDK_INT >= 33 && changeRules) ({ routesDialog = true }) else null, divider = true)
                }
                if (filters.anyActive) {
                    val rules = remember(filters) { filters.ruleCount() }
                    PrivacyFeature(R.drawable.settings_layers, if (ru) "DNS-фильтры" else "DNS filters",
                        if (ru) "Сохранено правил · $rules" else "Saved rules · $rules", divider = true)
                }
                if (state.alwaysOn || state.lockdown) {
                    PrivacyFeature(R.drawable.privacy_security, "Android",
                        if (state.lockdown) (if (ru) "Блокировка без VPN" else "Block without VPN")
                        else (if (ru) "Постоянный VPN" else "Always-on VPN"), actions::openAndroidVpnSettings, divider = true)
                }
                if (state.lanConfig.enabled) PrivacyFeature(R.drawable.native_wifi_signal,
                    if (ru) "Раздача VPN" else "VPN sharing", "LAN · ${state.lanConfig.port}",
                    { navigate(PAGE_INBOUND) }, divider = true)
            }
            Spacer(Modifier.height(16.dp))
            Card(Modifier.fillMaxWidth()) {
                NativeSwitchRow(if (ru) "Только TCP" else "TCP only",
                    if (ru) "VetroffProxy передаст DNS через TCP. Другой UDP отключится." else "VetroffProxy forwards DNS over TCP and disables other UDP traffic.",
                    R.drawable.privacy_security_filled, settings.vetroffTcpOnly, changeRules) {
                    actions.saveTunnelSettings(settings.copy(vetroffTcpOnly = it))
                }
            }
            Text(if (ru) "Дополнительные настройки" else "Advanced settings",
                Modifier.padding(start = 4.dp, top = 14.dp, bottom = 12.dp), style = MaterialTheme.typography.titleMedium)
            AccordionCard(
                title = if (ru) "Маршрутизация" else "Routing",
                summary = if (ru) "Приложения, региональные списки и исключения IP" else "Apps, regional lists and IP exclusions",
                icon = R.drawable.privacy_route_outline,
                expanded = "routing" in expanded, onToggle = { onToggle("routing") },
            ) {
                RoutingChoices(routing, ru, changeRules, editApps) { actions.saveAppRouting(it) }
                HorizontalDivider()
                PrivacyFeature(R.drawable.privacy_apps, if (ru) "Региональные приложения" else "Regional apps",
                    if (ru) "Российские приложения в обход VPN и сервисы через VPN" else "Russian apps and VPN services", onOpenRegionalApps)
                PrivacyFeature(R.drawable.privacy_network, if (ru) "IP-исключения (CIDR)" else "IP exclusions (CIDR)",
                    if (Build.VERSION.SDK_INT < 33) (if (ru) "Требуется Android 13+" else "Requires Android 13+")
                    else (if (ru) "Подсетей вне VPN · ${state.excludedRoutes.size}" else "Bypassed subnets · ${state.excludedRoutes.size}"),
                    if (changeRules && Build.VERSION.SDK_INT >= 33) ({ routesDialog = true }) else null)
                PrivacyFeature(R.drawable.native_file, if (ru) "Экспорт правил приложений" else "Export app rules",
                    if (ru) "Через VPN · ${routing.included.size}    В обход · ${routing.excluded.size}"
                    else "VPN · ${routing.included.size}    Bypass · ${routing.excluded.size}",
                    if (!state.readingDocument) actions::exportAppRoutingBackup else null)
                PrivacyFeature(R.drawable.privacy_restore, if (ru) "Восстановить правила" else "Restore app rules",
                    if (ru) "Из файла JSON" else "From JSON", if (changeRules && !state.readingDocument) actions::restoreAppRoutingBackup else null)
            }
            Spacer(Modifier.height(10.dp))
            AccordionCard(if (ru) "Режим подключения" else "Connection mode",
                if (ru) "Туннель, транспорт и защита Android" else "Tunnel, transport and Android protection",
                R.drawable.privacy_security, "connection" in expanded, { onToggle("connection") }) {
                PrivacyFeature(R.drawable.native_inbound_tun, if (ru) "Параметры туннеля" else "Tunnel settings",
                    "MTU ${settings.mtu} · " + (if (settings.ipv6) "IPv4 + IPv6" else "IPv4"), { navigate(PAGE_TUNNEL) })
                if (settings.autoBalance) {
                    PrivacyFeature(R.drawable.privacy_network, if (ru) "Автовосстановление" else "Auto recovery",
                        if (ru) "Включено вместе с автовыбором сервера" else "Enabled with automatic selection")
                } else NativeSwitchRow(if (ru) "Автовосстановление" else "Auto recovery",
                    if (ru) "Повторить подключение после обрыва" else "Reconnect after an interruption",
                    R.drawable.privacy_network, recover, changeRules) {
                    actions.saveTunnelSettings(settings.copy(autoRecover = it))
                }
                PrivacyFeature(R.drawable.privacy_security_filled, if (ru) "Блокировка без VPN" else "Block without VPN",
                    if (ru) "Системные настройки Android" else "Android VPN settings", actions::openAndroidVpnSettings)
            }
            Spacer(Modifier.height(10.dp))
            AccordionCard("DNS", if (ru) "Адреса серверов и фильтры доменов" else "Resolvers and domain filters",
                R.drawable.privacy_dns, "dns" in expanded, { onToggle("dns") }) {
                PrivacyFeature(R.drawable.settings_dns, if (ru) "Серверы DNS" else "DNS servers", dns, { navigate(PAGE_DNS) })
                Text(if (ru) "DNS-фильтры доступны для Sudoku, Hysteria2 и Mieru." else "DNS filtering supports Sudoku, Hysteria2 and Mieru.",
                    Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                NativeSwitchRow(if (ru) "Реклама и трекеры" else "Ads and trackers", null,
                    null, filters.blockAds, changeRules) { actions.saveTrafficFilters(filters.copy(blockAds = it)) }
                NativeSwitchRow(if (ru) "Телеметрия и аналитика" else "Telemetry and analytics", null,
                    null, filters.blockTelemetry, changeRules) { actions.saveTrafficFilters(filters.copy(blockTelemetry = it)) }
                NativeSwitchRow(if (ru) "Вредоносные сайты и майнеры" else "Malware and miners", null,
                    null, filters.blockMalware, changeRules) { actions.saveTrafficFilters(filters.copy(blockMalware = it)) }
                PrivacyFeature(R.drawable.settings_layers, if (ru) "Свои домены" else "Custom domains",
                    if (ru) "Изменить список блокировки" else "Edit block list",
                    if (changeRules) ({ customDnsDialog = true }) else null)
            }
            Spacer(Modifier.height(10.dp))
            AccordionCard(if (ru) "Прокси и управление" else "Proxy and controls",
                if (ru) "Доступ по Wi-Fi и локальной сети" else "Wi-Fi and LAN access",
                R.drawable.privacy_ethernet, "interfaces" in expanded, { onToggle("interfaces") }) {
                PrivacyFeature(R.drawable.native_wifi_signal, if (ru) "Раздача VPN по Wi-Fi" else "Share VPN via Wi-Fi",
                    if (state.lanConfig.enabled) "LAN · ${state.lanConfig.port}" else (if (ru) "Выключена" else "Off"),
                    { navigate(PAGE_INBOUND) })
            }
            Text(if (ru) "Настройки не гарантируют, что приложения и сайты не обнаружат VPN. Параметры конкретного профиля имеют приоритет над общими."
                else "Apps and websites may still detect the VPN. Profile settings take priority over global defaults.",
                Modifier.padding(start = 4.dp, end = 4.dp, top = 24.dp), style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant)
        }
    }

    if (restoreDialog && state.privacyBackup != null) {
        val saved = state.privacyBackup
        AlertDialog(onDismissRequest = { restoreDialog = false },
            title = { Text(if (ru) "Вернуть прежние настройки?" else "Restore previous settings?") },
            text = {
                val lan = if (saved.sharing) (if (ru) "Раздача VPN снова включится." else "VPN sharing will turn back on.")
                    else (if (ru) "Раздача VPN будет выключена." else "VPN sharing will be off.")
                Text("MTU ${saved.mtu} · DNS ${saved.dns4}, ${saved.dns6}\n$lan")
            },
            confirmButton = {
                NativeTextButton({ restoreDialog = false; actions.updatePrivacy(true) }, enabled = state.canConfigure) {
                    Text(if (ru) "Восстановить" else "Restore")
                }
            },
            dismissButton = { NativeTextButton({ restoreDialog = false }) { Text(if (ru) "Отмена" else "Cancel") } })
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
                }, enabled = changeRules) { Text(if (ru) "Сохранить" else "Save") }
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
                }, enabled = changeRules) { Text(if (ru) "Сохранить" else "Save") }
            },
            dismissButton = { NativeTextButton(onClick = { customDnsDialog = false }) { Text(if (ru) "Отмена" else "Cancel") } },
        )
    }
}

@Composable
private fun RoutingChoices(
    routing: AppRouting,
    ru: Boolean,
    enabled: Boolean,
    edit: (AppRoutingMode) -> Unit,
    save: (AppRouting) -> Unit,
) {
    Column(Modifier.fillMaxWidth().selectableGroup().padding(vertical = 8.dp)) {
        Text(if (ru) "Режим маршрутизации" else "Routing mode", Modifier.padding(horizontal = 16.dp),
            style = MaterialTheme.typography.titleMedium)
        for (mode in listOf(AppRoutingMode.EXCLUDE, AppRoutingMode.INCLUDE, AppRoutingMode.ALL)) {
            val (name, hint) = when (mode) {
                AppRoutingMode.EXCLUDE -> if (ru) "Выбранные в обход VPN" to "Остальные приложения идут через VPN"
                    else "Bypass selected apps" to "All other apps use VPN"
                AppRoutingMode.INCLUDE -> if (ru) "Только выбранные через VPN" to "Остальные приложения идут напрямую"
                    else "VPN for selected apps only" to "All other apps connect directly"
                AppRoutingMode.ALL -> if (ru) "Все приложения" to "Списки приложений сохранятся"
                    else "All apps" to "Your saved app lists are kept"
            }
            val selected = mode == routing.mode
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).selectable(selected, enabled = enabled, role = Role.RadioButton) {
                    val next = routing.copy(mode = mode)
                    if (mode != AppRoutingMode.ALL && next.selection.isEmpty()) edit(mode)
                    else if (!selected) save(next)
                }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected, onClick = null, enabled = enabled)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(name, style = MaterialTheme.typography.bodyLarge)
                        Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (mode != AppRoutingMode.ALL) IconButton(onClick = { edit(mode) }) {
                    Icon(painterResource(R.drawable.native_settings), if (ru) "Настроить · $name" else "Edit · $name")
                }
            }
        }
    }
}

@Composable
private fun PrivacyFeature(icon: Int, title: String, detail: String, open: (() -> Unit)? = null, divider: Boolean = false) {
    if (divider) HorizontalDivider(Modifier.padding(start = 56.dp))
    Row(Modifier.fillMaxWidth().then(if (open == null) Modifier else Modifier.clickable(role = Role.Button, onClick = open))
        .padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.Top) {
        Icon(painterResource(icon), null, Modifier.padding(top = 2.dp).size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(3.dp))
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (open != null) {
            Spacer(Modifier.width(8.dp))
            Icon(painterResource(R.drawable.native_chevron), null, Modifier.size(24.dp))
        }
    }
}

@Composable
internal fun PrivacyPending(state: VetroffUiState, actions: VetroffActions, ru: Boolean) {
    if (state.lockdown) {
        Text(if (ru) "В Android включена блокировка без VPN. Приложения в обход VPN могут остаться без сети."
            else "Android blocks connections without VPN. Apps outside the VPN may lose network access.",
            Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium)
    }
    if (!state.privacyPending) return
    Text(if (ru) "Изменения сохранены и вступят в силу при следующем подключении."
        else "Changes saved. They will apply on the next connection.",
        Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.primary)
    if (!state.alwaysOn) NativeButton(actions::reconnectActive, Modifier.fillMaxWidth(), enabled = !state.busy) {
        Text(if (ru) "Переподключиться" else "Reconnect")
    }
}

private fun appPathLabel(path: AppPath, ru: Boolean) = when (path) {
    AppPath.VPN -> if (ru) "через VPN" else "via VPN"
    AppPath.DIRECT -> if (ru) "в обход VPN" else "outside VPN"
    AppPath.BLOCKED -> if (ru) "без сети из-за блокировки Android" else "blocked by Android lockdown"
}

private fun VetroffUiState.appRouteLabel(uid: Int, savedVpn: Boolean, ru: Boolean): String {
    val current = session?.let { route?.apps?.path(uid, lockdown) }
    val saved = if (savedVpn) AppPath.VPN else if (lockdown) AppPath.BLOCKED else AppPath.DIRECT
    if (current == null) return (if (ru) "Правило · " else "Rule · ") + appPathLabel(saved, ru)
    val label = (if (ru) "Сейчас · " else "Now · ") + appPathLabel(current, ru)
    if (current == saved) return label
    return label + (if (ru) "\nПосле подключения · " else "\nOn next connection · ") + appPathLabel(saved, ru)
}

private data class InstalledAppItem(
    val pkg: String,
    val uid: Int,
    val label: String,
    val system: Boolean,
    val launcher: Boolean,
    val icon: Bitmap?,
)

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
    initialMode: AppRoutingMode,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    var draft by remember(state.appRouting, initialMode) { mutableStateOf(state.appRouting.copy(mode = initialMode)) }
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
                    InstalledAppItem(info.packageName, info.uid, title, sys, info.packageName in launcherPkgs, icon)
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
                if (selecting && !state.busy && draft.selection.isNotEmpty()) {
                    NativeTextButton(onClick = { draft = draft.withSelection(emptySet()) }) {
                        Text(if (ru) "Сбросить" else "Clear")
                    }
                }
            },
        )
        Column(Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PrivacyPending(state, actions, ru)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val modes = listOf(
                    AppRoutingMode.ALL to (if (ru) "Все" else "All"),
                    AppRoutingMode.EXCLUDE to (if (ru) "Кроме" else "Exclude"),
                    AppRoutingMode.INCLUDE to (if (ru) "Только" else "Include"),
                )
                modes.forEachIndexed { idx, (mode, title) ->
                    SegmentedButton(
                        selected = draft.mode == mode,
                        onClick = { if (!state.busy) draft = draft.copy(mode = mode) },
                        shape = SegmentedButtonDefaults.itemShape(idx, modes.size),
                        enabled = !state.busy,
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
                                    .clickable(enabled = !state.busy) {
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
                                Checkbox(checked = checked, onCheckedChange = null, enabled = !state.busy)
                            }
                        }
                    }
                }
            }
            val canSave = !state.busy && (draft.mode != AppRoutingMode.INCLUDE || draft.included.isNotEmpty())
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
    val routing = state.appRouting
    var installed by remember { mutableStateOf<Map<String, ApplicationInfo>?>(null) }
    LaunchedEffect(context) {
        installed = withContext(Dispatchers.IO) {
            try {
                context.packageManager.getInstalledApplications(0).associateBy { it.packageName }
            } catch (_: SecurityException) {
                emptyMap()
            }
        }
    }
    val apps = installed.orEmpty()
    val detectedRu = remember(catalogue, apps) {
        catalogue.ruBypassPackages.mapNotNull { apps[it] }.map { info ->
            info to runCatching { info.loadLabel(context.packageManager).toString() }.getOrDefault(info.packageName)
        }.sortedBy { it.second.lowercase() }
    }
    val detectedServices = remember(catalogue, apps) {
        catalogue.proxyServices.mapNotNull { svc ->
            val found = svc.packages.filterTo(linkedSetOf()) { it in apps }
            if (found.isEmpty()) null else svc to found
        }
    }
    var replaceList by remember(routing) { mutableStateOf<AppRouting?>(null) }
    var emptyListWarning by remember(routing) { mutableStateOf(false) }

    fun assign(packages: Set<String>, viaVpn: Boolean) {
        val updated = routing.assign(packages, viaVpn)
        when {
            updated == null -> emptyListWarning = true
            updated == routing -> return
            routing.mode == AppRoutingMode.ALL && !packages.containsAll(routing.excluded) -> replaceList = updated
            else -> actions.saveAppRouting(updated)
        }
    }

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(if (ru) "Региональные приложения" else "Regional apps", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
            .padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) content@{
            PrivacyPending(state, actions, ru)
            NativeSurface(Modifier.fillMaxWidth()) {
                NativeSettingsLink(
                    title = if (ru) "Все приложения и режим" else "All apps and routing mode",
                    icon = R.drawable.settings_layers,
                    summary = when (routing.mode) {
                        AppRoutingMode.ALL -> if (ru) "Все через VPN" else "All via VPN"
                        AppRoutingMode.EXCLUDE -> if (ru) "В обход VPN · ${routing.excluded.size}" else "Bypassing VPN · ${routing.excluded.size}"
                        AppRoutingMode.INCLUDE -> if (ru) "Только выбранные · ${routing.included.size}" else "Selected only · ${routing.included.size}"
                    },
                    onClick = onOpenPerApp,
                )
            }
            Text(if (ru) "Правило действует на приложение целиком. Сайт в браузере использует правило браузера."
                else "Each rule covers the whole app. Websites in a browser use the browser’s rule.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (installed == null) {
                Text(if (ru) "Загрузка приложений…" else "Loading apps…")
                return@content
            }
            if (detectedRu.isEmpty() && detectedServices.isEmpty()) {
                Text(if (ru) "Приложения из каталога не найдены" else "No matching apps found")
            }
            if (detectedRu.isNotEmpty()) {
                Text(if (ru) "В обход VPN" else "Bypass VPN", style = MaterialTheme.typography.titleMedium)
                Text(if (ru) "Включите нужные приложения. Они будут использовать IP вашей сети."
                    else "Turn on the apps that should use your network’s IP address.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                NativeSurface(Modifier.fillMaxWidth()) {
                    Column {
                        detectedRu.forEachIndexed { index, (info, label) ->
                            if (index != 0) HorizontalDivider()
                            val vpn = routing.usesVpn(info.packageName)
                            NativeSwitchRow(label, state.appRouteLabel(info.uid, vpn, ru), null,
                                checked = !vpn, enabled = !state.busy && (!state.lockdown || !vpn)) { direct ->
                                assign(setOf(info.packageName), !direct)
                            }
                        }
                    }
                }
                val remaining = detectedRu.count { routing.usesVpn(it.first.packageName) }
                if (remaining > 0) NativeOutlinedButton(
                    onClick = { assign(detectedRu.map { it.first.packageName }.toSet(), false) },
                    enabled = !state.busy && !state.lockdown, modifier = Modifier.fillMaxWidth(),
                ) { Text(if (ru) "Исключить все найденные (${detectedRu.size})" else "Bypass all detected (${detectedRu.size})") }
            }
            if (detectedServices.isNotEmpty()) {
                Text(if (ru) "Через VPN" else "Use VPN", style = MaterialTheme.typography.titleMedium)
                NativeSurface(Modifier.fillMaxWidth()) {
                    Column {
                        detectedServices.forEachIndexed { idx, (svc, pkgs) ->
                            if (idx > 0) HorizontalDivider()
                            val active = pkgs.all(routing::usesVpn)
                            val summary = pkgs.joinToString("\n") { pkg ->
                                val label = state.appRouteLabel(apps.getValue(pkg).uid, routing.usesVpn(pkg), ru)
                                if (pkgs.size == 1) label else "$pkg · $label"
                            }
                            NativeSwitchRow(svc.name, summary, null, checked = active,
                                enabled = !state.busy && (!state.lockdown || !active)) { viaVpn ->
                                assign(pkgs, viaVpn)
                            }
                        }
                    }
                }
            }
        }
    }
    if (emptyListWarning) AlertDialog(
        onDismissRequest = { emptyListWarning = false },
        title = { Text(if (ru) "Выберите ещё одно приложение" else "Select another app") },
        text = { Text(if (ru) "В режиме «Только выбранные» хотя бы одно приложение должно остаться в VPN. Список не изменён."
            else "At least one app must stay on the selected-only VPN list. No changes were made.") },
        confirmButton = { NativeTextButton({ emptyListWarning = false }) { Text("OK") } },
    )
    replaceList?.let { pending ->
        AlertDialog(
            onDismissRequest = { replaceList = null },
            title = { Text(if (ru) "Заменить сохранённые исключения?" else "Replace saved exceptions?") },
            text = { Text(if (ru) "Сейчас все приложения идут через VPN. Старый список обхода (${routing.excluded.size}) заменится выбранными приложениями (${pending.excluded.size}). Остальные останутся в VPN."
                else "All apps currently use VPN. Replace the previous bypass list (${routing.excluded.size}) with this selection (${pending.excluded.size})? Other apps will stay on VPN.") },
            confirmButton = {
                NativeTextButton({ replaceList = null; actions.saveAppRouting(pending) }, enabled = !state.busy && !state.lockdown) {
                    Text(if (ru) "Заменить" else "Replace")
                }
            },
            dismissButton = { NativeTextButton({ replaceList = null }) { Text(if (ru) "Отмена" else "Cancel") } },
        )
    }
}
