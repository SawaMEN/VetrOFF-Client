package app.vetroff.client.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.vetroff.client.AppLanguage
import app.vetroff.client.AppLocale
import app.vetroff.client.R
import app.vetroff.client.TunnelSettings
import app.vetroff.client.core.ChainConfig
import app.vetroff.client.core.ConnectionStatus
import app.vetroff.client.core.LanProxyConfig
import app.vetroff.client.core.Protocol
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Exact Material 3 port of hiddify-app's NativeSettingsOverviewScreen. */
@Composable
internal fun SettingsOverviewScreen(
    state: VetroffUiState,
    actions: VetroffActions,
    onNavigate: (String) -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    var menuOpen by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var confirmImportClip by remember { mutableStateOf(false) }
    var backupMenu by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(
            title = if (ru) "Настройки" else "Settings",
            actions = {
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(painterResource(R.drawable.settings_more), contentDescription = "Menu")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(if (ru) "Импорт из буфера" else "Import from clipboard") },
                            enabled = state.editable,
                            onClick = { menuOpen = false; confirmImportClip = true },
                        )
                        DropdownMenuItem(
                            text = { Text(if (ru) "Импорт из файла" else "Import from file") },
                            enabled = state.editable,
                            onClick = { menuOpen = false; actions.importSettingsBackup() },
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(if (ru) "Экспорт в буфер (без паролей)" else "Copy anonymous settings") },
                            onClick = { menuOpen = false; actions.exportSettingsToClipboard(false) },
                        )
                        DropdownMenuItem(
                            text = { Text(if (ru) "Экспорт в файл (без паролей)" else "Export anonymous file") },
                            onClick = { menuOpen = false; actions.exportSettingsBackup(false) },
                        )
                        DropdownMenuItem(
                            text = { Text(if (ru) "Экспорт в буфер (полный)" else "Copy full settings") },
                            onClick = { menuOpen = false; actions.exportSettingsToClipboard(true) },
                        )
                        DropdownMenuItem(
                            text = { Text(if (ru) "Экспорт в файл (полный)" else "Export full file") },
                            onClick = { menuOpen = false; actions.exportSettingsBackup(true) },
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(if (ru) "Сбросить настройки" else "Reset settings", color = MaterialTheme.colorScheme.error) },
                            enabled = state.editable,
                            onClick = { menuOpen = false; confirmReset = true },
                        )
                    }
                }
            },
        )
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsCardItem(
                title = if (ru) "Профили" else "Profiles",
                summary = "${state.profiles.entries.size} · ${state.profiles.subscriptions.size} " + (if (ru) "подписок" else "subs"),
                icon = R.drawable.settings_view_list,
            ) { onNavigate(PAGE_PROFILES) }

            SettingsCardItem(
                title = if (ru) "Общие настройки" else "General",
                summary = (if (ru) state.themeMode.labelRu else state.themeMode.labelEn) + " · " +
                    (if (ru) state.accent.labelRu else state.accent.labelEn),
                icon = R.drawable.settings_layers,
            ) { onNavigate(PAGE_GENERAL) }

            if (state.profiles.entries.size >= 2) {
                SettingsCardItem(
                    title = if (ru) "Цепочка прокси" else "Proxy chain",
                    summary = if (state.chain.enabled) (if (ru) "Включена" else "Enabled") else (if (ru) "Одиночный сервер" else "Single hop"),
                    icon = R.drawable.settings_webhook,
                ) { onNavigate(PAGE_CHAIN) }
            }

            SettingsCardItem(
                title = if (ru) "Туннель" else "Tunnel",
                summary = "MTU ${state.tunnelSettings.mtu} · ${if (state.tunnelSettings.ipv6) "IPv4/IPv6" else "IPv4"}",
                icon = R.drawable.native_inbound_tun,
            ) { onNavigate(PAGE_TUNNEL) }

            SettingsCardItem(
                title = "DNS",
                summary = "${state.tunnelSettings.dns4} · ${state.tunnelSettings.dns6}",
                icon = R.drawable.settings_dns,
            ) { onNavigate(PAGE_DNS) }

            SettingsCardItem(
                title = if (ru) "Входящие и раздача Wi-Fi" else "Inbound & Wi-Fi sharing",
                summary = if (state.lanConfig.enabled) (if (ru) "Порт ${state.lanConfig.port}" else "Port ${state.lanConfig.port}")
                else (if (ru) "Выключена" else "Off"),
                icon = R.drawable.settings_input,
            ) { onNavigate(PAGE_INBOUND) }

            SettingsCardItem(
                title = if (ru) "Журнал подключения" else "Logs",
                summary = "${state.logs.size} " + (if (ru) "записей" else "entries"),
                icon = R.drawable.settings_description,
            ) { onNavigate(PAGE_LOGS) }

            SettingsCardItem(
                title = if (ru) "Резервная копия профилей" else "Profiles backup",
                summary = if (ru) "Сохранить или восстановить JSON" else "Export or restore JSON",
                icon = R.drawable.native_file,
                enabled = state.editable,
            ) { backupMenu = true }

            SettingsCardItem(
                title = if (ru) "О приложении" else "About",
                summary = "VetrOFF Client ${state.versionName}",
                icon = R.drawable.settings_info,
            ) { onNavigate(PAGE_ABOUT) }
        }
    }

    if (backupMenu) {
        AlertDialog(
            onDismissRequest = { backupMenu = false },
            title = { Text(if (ru) "Резервная копия профилей" else "Profiles backup") },
            text = {
                Text(
                    if (ru) "Файл содержит ссылки и пароли профилей и подписок. Храните его в защищённом месте."
                    else "Backup file includes profile credentials and subscription URLs. Store safely."
                )
            },
            confirmButton = {
                NativeTextButton(onClick = { backupMenu = false; actions.exportProfilesBackup() }) {
                    Text(if (ru) "Сохранить копию" else "Export")
                }
            },
            dismissButton = {
                NativeTextButton(onClick = { backupMenu = false; actions.restoreProfilesBackup() }) {
                    Text(if (ru) "Восстановить" else "Restore")
                }
            },
        )
    }

    if (confirmImportClip) {
        AlertDialog(
            onDismissRequest = { confirmImportClip = false },
            title = { Text(if (ru) "Импорт настроек из буфера?" else "Import settings from clipboard?") },
            text = {
                Text(
                    if (ru) "Текущие параметры туннеля, DNS, фильтров и оформления будут заменены значениями из буфера обмена. Профили и подписки сохранятся."
                    else "Current tunnel, DNS, filter, and appearance settings will be replaced from the clipboard. Profiles and subscriptions stay intact."
                )
            },
            confirmButton = {
                NativeTextButton(onClick = { confirmImportClip = false; actions.importSettingsFromClipboard() }) {
                    Text(if (ru) "Импортировать" else "Import")
                }
            },
            dismissButton = { NativeTextButton(onClick = { confirmImportClip = false }) { Text(if (ru) "Отмена" else "Cancel") } },
        )
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(if (ru) "Сбросить настройки?" else "Reset settings?") },
            text = {
                Text(
                    if (ru) "Профили и подписки сохранятся. Оформление, туннель, DNS, фильтры и LAN вернутся к стандартным."
                    else "Profiles and subscriptions are preserved. Theme, tunnel, DNS, filters, and LAN settings will reset."
                )
            },
            confirmButton = {
                NativeTextButton(onClick = { confirmReset = false; actions.resetAllSettings() }) {
                    Text(if (ru) "Сбросить" else "Reset")
                }
            },
            dismissButton = { NativeTextButton(onClick = { confirmReset = false }) { Text(if (ru) "Отмена" else "Cancel") } },
        )
    }
}

@Composable
private fun SettingsCardItem(
    title: String,
    summary: String,
    icon: Int,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    NativeSurface(Modifier.fillMaxWidth()) {
        NativeSettingsLink(title = title, icon = icon, summary = summary, enabled = enabled, onClick = onClick)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GeneralSettingsScreen(
    state: VetroffUiState,
    actions: VetroffActions,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    val scheme = MaterialTheme.colorScheme

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(if (ru) "Общие настройки" else "General settings", onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Theme selector
            NativeSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (ru) "Тема оформления" else "Theme", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (mode in ThemeMode.entries) {
                            FilterChip(
                                selected = state.themeMode == mode,
                                onClick = { actions.setThemeMode(mode) },
                                label = { Text(if (ru) mode.labelRu else mode.labelEn) },
                            )
                        }
                    }
                }
            }

            // 9 Accent Color Swatches (matches hiddify-app's NativeAccentColor palette)
            NativeSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (ru) "Акцентный цвет" else "Accent color", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        for (choice in AccentChoice.entries) {
                            val selected = state.accent == choice
                            Box(
                                Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(Color(choice.previewColor))
                                    .border(
                                        width = if (selected) 3.dp else 1.dp,
                                        color = if (selected) scheme.onSurface else scheme.outlineVariant,
                                        shape = CircleShape,
                                    )
                                    .clickable { actions.setAccent(choice) },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) {
                                    Icon(painterResource(R.drawable.native_check), null, Modifier.size(20.dp), tint = Color.Black)
                                }
                            }
                        }
                    }
                    Text(
                        if (ru) state.accent.labelRu else state.accent.labelEn,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }

            // Language selector
            NativeSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (ru) "Язык интерфейса" else "Language", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (lang in AppLanguage.entries) {
                            FilterChip(
                                selected = state.language == lang,
                                onClick = { actions.setLanguage(lang) },
                                label = { Text(if (ru) lang.labelRu else lang.labelEn) },
                            )
                        }
                    }
                }
            }

            // Behavior toggles
            NativeSurface(Modifier.fillMaxWidth()) {
                Column {
                    NativeSwitchRow(
                        title = if (ru) "Тактильный отклик" else "Haptic feedback",
                        summary = if (ru) "Вибрация при подключении и отключении" else "Vibrate on connect and disconnect",
                        icon = R.drawable.native_power,
                        checked = state.haptics,
                        enabled = true,
                        onChange = actions::setHaptics,
                    )
                    HorizontalDivider(Modifier.padding(start = 74.dp), color = scheme.outlineVariant.copy(alpha = 0.4f))
                    NativeSwitchRow(
                        title = if (ru) "Уменьшение движения" else "Reduce motion",
                        summary = if (ru) "Отключить анимации заставки и кнопки" else "Disable splash and motion animations",
                        icon = R.drawable.native_settings,
                        checked = state.reduceMotion,
                        enabled = true,
                        onChange = actions::setReduceMotion,
                    )
                    HorizontalDivider(Modifier.padding(start = 74.dp), color = scheme.outlineVariant.copy(alpha = 0.4f))
                    NativeSwitchRow(
                        title = if (ru) "Динамическое уведомление" else "Dynamic notification",
                        summary = if (ru) "Показывать активный сервер и протокол" else "Show active server and protocol",
                        icon = R.drawable.native_info,
                        checked = state.dynamicNotification,
                        enabled = true,
                        onChange = actions::setDynamicNotification,
                    )
                    HorizontalDivider(Modifier.padding(start = 74.dp), color = scheme.outlineVariant.copy(alpha = 0.4f))
                    NativeSwitchRow(
                        title = if (ru) "Умный выбор сервера" else "Smart server selection",
                        summary = if (ru) "При подключении выбирать самый быстрый проверенный узел" else "Pick the fastest probed server automatically on connect",
                        icon = R.drawable.native_flash,
                        checked = state.smartSelection,
                        enabled = true,
                        onChange = actions::setSmartSelection,
                    )
                    HorizontalDivider(Modifier.padding(start = 74.dp), color = scheme.outlineVariant.copy(alpha = 0.4f))
                    NativeSwitchRow(
                        title = if (ru) "Автообновление подписок" else "Auto-refresh subscriptions",
                        summary = if (ru) "Фоновое обновление по расписанию" else "Background refresh on schedule",
                        icon = R.drawable.native_arrow_down,
                        checked = state.subscriptionsAutoUpdate,
                        enabled = true,
                        onChange = actions::setSubscriptionsAutoUpdate,
                    )
                }
            }

            // System Settings shortcuts (matching hiddify-app GeneralSettingsScreen)
            NativeSurface(Modifier.fillMaxWidth()) {
                Column {
                    NativeSettingsLink(
                        title = if (ru) "Настройки уведомлений" else "Notification settings",
                        icon = R.drawable.native_info,
                        summary = if (ru) "Канал уведомления VPN в Android" else "Android VPN notification channel",
                        onClick = actions::openNotificationSettings,
                    )
                    HorizontalDivider(Modifier.padding(start = 74.dp), color = scheme.outlineVariant.copy(alpha = 0.4f))
                    NativeSettingsLink(
                        title = if (ru) "Оптимизация батареи" else "Battery optimization",
                        icon = R.drawable.privacy_security,
                        summary = if (ru) "Защита фонового VPN-процесса от выгрузки" else "Keep background VPN process running reliably",
                        onClick = actions::openBatterySettings,
                    )
                }
            }
        }
    }
}

@Composable
internal fun TunnelSettingsScreen(
    state: VetroffUiState,
    actions: VetroffActions,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    val settings = state.tunnelSettings
    var mtuSlider by remember(settings.mtu) { mutableFloatStateOf(settings.mtu.toFloat()) }
    val isVetroff = state.profiles.selected?.protocol == Protocol.VETROFF

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(if (ru) "Туннель" else "Tunnel", onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            NativeSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("MTU", style = MaterialTheme.typography.titleMedium)
                        Text("${mtuSlider.roundToInt()}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = mtuSlider,
                        onValueChange = { mtuSlider = it },
                        onValueChangeFinished = {
                            val v = mtuSlider.roundToInt().coerceIn(TunnelSettings.MTU_RANGE)
                            if (v != settings.mtu) actions.saveTunnelSettings(settings.copy(mtu = v))
                        },
                        valueRange = 1280f..1500f,
                        enabled = state.editable,
                    )
                    Text(
                        if (ru) "Диапазон 1280–1500. По умолчанию 1500." else "Range 1280–1500. Default 1500.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            NativeSurface(Modifier.fillMaxWidth()) {
                Column {
                    NativeSwitchRow(
                        title = "IPv6",
                        summary = if (isVetroff) (if (ru) "VetroffProxy всегда двухстековый" else "VetroffProxy is dual-stack")
                        else if (settings.ipv6) (if (ru) "IPv4 + IPv6 через VPN" else "IPv4 + IPv6 via VPN")
                        else (if (ru) "Только IPv4 (блокировка IPv6 для VPN-приложений)" else "IPv4-only (blocks IPv6 for VPN apps)"),
                        icon = R.drawable.native_inbound_tun,
                        checked = settings.ipv6 || isVetroff,
                        enabled = state.editable && !isVetroff,
                    ) { actions.saveTunnelSettings(settings.copy(ipv6 = it)) }

                    HorizontalDivider(Modifier.padding(start = 74.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                    NativeSwitchRow(
                        title = if (ru) "Автовосстановление VPN" else "VPN auto-recovery",
                        summary = if (ru) "До 4 попыток пересоздания туннеля после обрыва ядра или смены сети"
                        else "Up to 4 retries after core failure or network return",
                        icon = R.drawable.native_refresh,
                        checked = settings.autoRecover,
                        enabled = state.editable,
                    ) { actions.saveTunnelSettings(settings.copy(autoRecover = it)) }

                    HorizontalDivider(Modifier.padding(start = 74.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                    NativeSwitchRow(
                        title = if (ru) "VetroffProxy: только TCP" else "VetroffProxy: TCP-only",
                        summary = if (ru) "Отключить UDP-транспорт в VetroffProxy при блокировке UDP"
                        else "Disable UDP transport in VetroffProxy when UDP is blocked",
                        icon = R.drawable.settings_layers,
                        checked = settings.vetroffTcpOnly,
                        enabled = state.editable,
                    ) { actions.saveTunnelSettings(settings.copy(vetroffTcpOnly = it)) }
                }
            }

            if (!state.editable) {
                Text(
                    if (ru) "Остановите VPN, чтобы изменить параметры туннеля." else "Disconnect VPN to edit tunnel settings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DnsSettingsScreen(
    state: VetroffUiState,
    actions: VetroffActions,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    val settings = state.tunnelSettings
    var dns4 by remember(settings.dns4) { mutableStateOf(settings.dns4) }
    var dns6 by remember(settings.dns6) { mutableStateOf(settings.dns6) }
    var err by remember { mutableStateOf<String?>(null) }
    val presets = listOf(
        Triple("Quad9", "9.9.9.9", "2620:fe::fe"),
        Triple("Cloudflare", "1.1.1.1", "2606:4700:4700::1111"),
        Triple("Google", "8.8.8.8", "2001:4860:4860::8888"),
        Triple("AdGuard", "94.140.14.14", "2a10:50c0::ad1:ff"),
    )

    Column(Modifier.fillMaxSize()) {
        NativePageHeader("DNS", onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (state.profiles.selected?.protocol == Protocol.NAIVE) {
                NativeSurface(Modifier.fillMaxWidth()) {
                    Text(
                        if (ru) "NaiveProxy использует встроенный DNS моста (mapdns). Настройки ниже применяются к VetroffProxy, Sudoku, Hysteria2 и Mieru."
                        else "NaiveProxy uses built-in mapdns. Settings below apply to VetroffProxy, Sudoku, Hysteria2, and Mieru.",
                        Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            NativeSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (ru) "Быстрый выбор DNS" else "DNS presets", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((label, v4, v6) in presets) {
                            FilterChip(
                                selected = dns4 == v4 && dns6 == v6,
                                enabled = state.editable,
                                onClick = {
                                    dns4 = v4; dns6 = v6; err = null
                                    actions.saveTunnelSettings(settings.copy(dns4 = v4, dns6 = v6))
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                }
            }
            NativeSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = dns4,
                        onValueChange = { dns4 = it; err = null },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("DNS IPv4") },
                        enabled = state.editable,
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = dns6,
                        onValueChange = { dns6 = it; err = null },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("DNS IPv6") },
                        enabled = state.editable && (settings.ipv6 || state.profiles.selected?.protocol == Protocol.VETROFF),
                        singleLine = true,
                    )
                    err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    NativeButton(
                        onClick = {
                            val c4 = dns4.trim()
                            val c6 = dns6.trim()
                            if (!TunnelSettings.validDns(c4, false)) err = if (ru) "Некорректный IPv4" else "Invalid IPv4"
                            else if (!TunnelSettings.validDns(c6, true)) err = if (ru) "Некорректный IPv6" else "Invalid IPv6"
                            else {
                                actions.saveTunnelSettings(settings.copy(dns4 = c4, dns6 = c6))
                                actions.toast(if (ru) "DNS сохранён" else "DNS saved")
                            }
                        },
                        enabled = state.editable,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (ru) "Сохранить DNS" else "Save DNS") }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InboundScreen(
    state: VetroffUiState,
    actions: VetroffActions,
    onOpenWifiGuide: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    val lan = state.lanConfig
    var portDialog by remember { mutableStateOf(false) }
    var authDialog by remember { mutableStateOf(false) }
    var qrUrl by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(if (ru) "Входящие и раздача Wi-Fi" else "Inbound & Wi-Fi sharing", onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            NativeSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val running = state.lanActive && state.status == ConnectionStatus.READY
                    Text(
                        when {
                            running -> if (ru) "Раздача активна · порт ${lan.port}" else "Sharing active · port ${lan.port}"
                            lan.enabled -> if (ru) "Включено · запустится вместе с VPN" else "Enabled · starts with VPN"
                            else -> if (ru) "Раздача выключена" else "LAN sharing off"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = if (running) Color(0xFF4CAF50) else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        "IP: ${state.detectedLanIp ?: (if (ru) "не обнаружен" else "not detected")} · ${if (ru) "Порт" else "Port"}: ${lan.port}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        if (ru) "Смешанный сервер SOCKS5 + HTTP/HTTPS CONNECT. Работает для NaiveProxy, Sudoku, Hysteria2 и Mieru."
                        else "Mixed SOCKS5 + HTTP/HTTPS CONNECT proxy. Works for NaiveProxy, Sudoku, Hysteria2, and Mieru.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            NativeSurface(Modifier.fillMaxWidth()) {
                Column {
                    NativeSwitchRow(
                        title = if (ru) "Раздача VPN по Wi-Fi / LAN" else "Share VPN over Wi-Fi / LAN",
                        summary = if (ru) "Принимать подключения из локальной сети" else "Accept local network proxy connections",
                        icon = R.drawable.native_quick_share,
                        checked = lan.enabled,
                        enabled = state.editable,
                    ) { enabled ->
                        val next = if (enabled && lan.password.isBlank()) {
                            lan.copy(enabled = true, password = java.util.UUID.randomUUID().toString().substring(0, 12))
                        } else lan.copy(enabled = enabled)
                        actions.saveLanConfig(next)
                    }
                    HorizontalDivider(Modifier.padding(start = 74.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    NativeSettingsLink(
                        title = if (ru) "Порт прокси" else "Proxy port",
                        icon = R.drawable.native_inbound_port,
                        summary = "${lan.port}",
                        enabled = state.editable,
                        onClick = { portDialog = true },
                    )
                    HorizontalDivider(Modifier.padding(start = 74.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    NativeSettingsLink(
                        title = if (ru) "Логин и пароль" else "Credentials",
                        icon = R.drawable.native_shield,
                        summary = if (lan.password.isBlank()) (if (ru) "Без пароля" else "No password") else "${lan.username} · ••••••",
                        enabled = state.editable,
                        onClick = { authDialog = true },
                    )
                }
            }

            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val ip = state.detectedLanIp
                val reachable = !LanProxyConfig.isLocalOnly(ip)
                NativeElevatedButton(onClick = { actions.copySensitive("HTTP Proxy", lan.httpUrl(ip!!)) }, enabled = reachable) {
                    Text(if (ru) "Копировать HTTP" else "Copy HTTP")
                }
                NativeElevatedButton(onClick = { actions.copySensitive("SOCKS5 Proxy", lan.socksUrl(ip!!)) }, enabled = reachable) {
                    Text(if (ru) "Копировать SOCKS5" else "Copy SOCKS5")
                }
                NativeElevatedButton(onClick = { qrUrl = lan.socksUrl(ip!!) }, enabled = reachable) {
                    Text("QR")
                }
                NativeOutlinedButton(onClick = actions::refreshLanIp) {
                    Icon(painterResource(R.drawable.native_refresh), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (ru) "Обновить IP" else "Refresh IP")
                }
            }

            NativeSurface(Modifier.fillMaxWidth()) {
                NativeSettingsLink(
                    title = if (ru) "Инструкция для второго устройства" else "Second device setup guide",
                    icon = R.drawable.native_wifi_signal,
                    summary = "Android · Windows · Linux · macOS · iOS / iPadOS",
                    onClick = onOpenWifiGuide,
                )
            }
        }
    }

    if (portDialog) {
        var input by remember { mutableStateOf(lan.port.toString()) }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { portDialog = false },
            title = { Text(if (ru) "Порт LAN-прокси" else "LAN proxy port") },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { if (it.length <= 5 && it.all(Char::isDigit)) { input = it; err = null } },
                    label = { Text("1024–65535") },
                    singleLine = true,
                    isError = err != null,
                    supportingText = err?.let { m -> { Text(m) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            },
            confirmButton = {
                NativeTextButton(onClick = {
                    val p = input.toIntOrNull()
                    if (p == null || p !in LanProxyConfig.PORT_RANGE) err = "1024–65535"
                    else { actions.saveLanConfig(lan.copy(port = p)); portDialog = false }
                }) { Text(if (ru) "Сохранить" else "Save") }
            },
            dismissButton = { NativeTextButton(onClick = { portDialog = false }) { Text(if (ru) "Отмена" else "Cancel") } },
        )
    }

    if (authDialog) {
        var user by remember { mutableStateOf(lan.username) }
        var pass by remember { mutableStateOf(lan.password) }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { authDialog = false },
            title = { Text(if (ru) "Аутентификация прокси" else "Proxy credentials") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(user, { user = it; err = null }, label = { Text(if (ru) "Логин" else "Username") }, singleLine = true)
                    OutlinedTextField(pass, { pass = it; err = null }, label = { Text(if (ru) "Пароль" else "Password") }, singleLine = true)
                    NativeTextButton(onClick = { pass = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12) }) {
                        Text(if (ru) "Сгенерировать случайный пароль" else "Generate random password")
                    }
                    err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                NativeTextButton(onClick = {
                    val candidate = runCatching { lan.copy(username = user.trim().ifEmpty { LanProxyConfig.DEFAULT_USER }, password = pass).validated() }
                    if (candidate.isFailure) err = if (ru) "Недопустимые символы" else "Invalid characters"
                    else { actions.saveLanConfig(candidate.getOrThrow()); authDialog = false }
                }) { Text(if (ru) "Сохранить" else "Save") }
            },
            dismissButton = { NativeTextButton(onClick = { authDialog = false }) { Text(if (ru) "Отмена" else "Cancel") } },
        )
    }

    qrUrl?.let { link -> QrCodeDialog("LAN Proxy", link) { qrUrl = null } }
}

/** Exact HorizontalPager port of hiddify-app's NativeWifiSharingGuideScreen. */
@Composable
internal fun WifiGuideScreen(
    state: VetroffUiState,
    actions: VetroffActions,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    val platforms = listOf("Android", "Windows", "Linux", "macOS", "iOS / iPadOS")
    val helpUrls = listOf(
        "https://support.google.com/android/answer/9059108",
        "https://support.microsoft.com/en-us/windows/experience/connectivity-networking/use-a-proxy-server-in-windows",
        "https://help.gnome.org/users/gnome-help/stable/net-proxy.html.en",
        "https://support.apple.com/guide/mac-help/mchlp2591/mac",
        "https://support.apple.com/guide/iphone/iphw5gjwl8k2/ios",
    )
    val pager = rememberPagerState { platforms.size }
    val scope = rememberCoroutineScope()
    val host = state.detectedLanIp ?: if (ru) "192.168.43.1 (IP телефона)" else "192.168.43.1 (phone IP)"
    val port = state.lanConfig.port

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(if (ru) "Подключение к Wi-Fi" else "Wi-Fi sharing guide", onBack)
        PrimaryScrollableTabRow(
            selectedTabIndex = pager.currentPage,
            containerColor = Color.Transparent,
            edgePadding = 16.dp,
        ) {
            platforms.forEachIndexed { i, title ->
                Tab(
                    selected = pager.currentPage == i,
                    onClick = { scope.launch { pager.animateScrollToPage(i) } },
                    text = { Text(title) },
                )
            }
        }
        HorizontalPager(pager, Modifier.weight(1f)) { platform ->
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                NativeSurface(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (ru) "Данные прокси" else "Proxy connection details", style = MaterialTheme.typography.titleMedium)
                        SelectionContainer {
                            Text(
                                "IP: $host\n" +
                                    (if (ru) "Порт: $port\nЛогин: ${state.lanConfig.username}\nПароль: ${state.lanConfig.password.ifBlank { "не задан" }}"
                                    else "Port: $port\nUser: ${state.lanConfig.username}\nPassword: ${state.lanConfig.password.ifBlank { "none" }}"),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        NativeTextButton(onClick = actions::refreshLanIp) {
                            Icon(painterResource(R.drawable.native_refresh), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (ru) "Обновить IP" else "Refresh IP")
                        }
                    }
                }

                val steps = when (platform) {
                    0 -> if (ru) listOf(
                        "Включите точку доступа на этом телефоне (или общую Wi-Fi сеть) и запустите VPN с включённой раздачей LAN.",
                        "На втором Android откройте Настройки → Wi-Fi → нажмите на сеть → Изменить → Расширенные → Прокси: Вручную.",
                        "Введите сервер $host и порт $port, затем сохраните.",
                    ) else listOf(
                        "Enable Hotspot on this phone (or join shared Wi-Fi) and connect VPN with LAN sharing enabled.",
                        "On the second Android open Settings → Wi-Fi → tap network → Edit → Advanced → Proxy: Manual.",
                        "Enter host $host and port $port, then save.",
                    )
                    1 -> if (ru) listOf(
                        "Подключите Windows к точке доступа телефона или общей Wi-Fi сети.",
                        "Откройте Параметры → Сеть и Интернет → Прокси-сервер → Настройка вручную.",
                        "Укажите адрес $host и порт $port и нажмите Сохранить.",
                    ) else listOf(
                        "Connect Windows to this phone's hotspot or shared Wi-Fi.",
                        "Open Settings → Network & Internet → Proxy → Manual proxy setup.",
                        "Enter $host and port $port and click Save.",
                    )
                    2 -> if (ru) listOf(
                        "Подключите Linux к Wi-Fi телефона.",
                        "Откройте Настройки → Сеть → Сетевой прокси → Вручную.",
                        "Укажите HTTP/HTTPS или SOCKS узел $host и порт $port.",
                    ) else listOf(
                        "Connect Linux to the phone's Wi-Fi.",
                        "Open Settings → Network → Network Proxy → Manual.",
                        "Set HTTP/HTTPS or SOCKS host $host and port $port.",
                    )
                    3 -> if (ru) listOf(
                        "Подключите Mac к точке доступа или общей Wi-Fi сети.",
                        "Откройте Системные настройки → Wi-Fi → Подробнее… → Прокси.",
                        "Включите HTTP/HTTPS или SOCKS-прокси: сервер $host, порт $port.",
                    ) else listOf(
                        "Connect Mac to hotspot or shared Wi-Fi.",
                        "Open System Settings → Wi-Fi → Details… → Proxies.",
                        "Enable HTTP/HTTPS or SOCKS Proxy with server $host and port $port.",
                    )
                    else -> if (ru) listOf(
                        "Подключите iPhone/iPad к точке доступа или общей Wi-Fi сети.",
                        "Откройте Настройки → Wi-Fi → (i) → Настройка прокси → Вручную.",
                        "Введите сервер $host и порт $port (при пароле включите «Аутентификация»).",
                    ) else listOf(
                        "Connect iPhone/iPad to hotspot or shared Wi-Fi.",
                        "Open Settings → Wi-Fi → (i) → Configure Proxy → Manual.",
                        "Enter server $host and port $port (enable Authentication if password is set).",
                    )
                }

                steps.forEachIndexed { idx, step ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                        Box(
                            Modifier.size(28.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("${idx + 1}", color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.labelMedium)
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(step, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    }
                }

                // Illustrated schematic card matching NativeWifiSharingGuideScreen
                Surface(
                    modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                ) {
                    Column {
                        Row(
                            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(painterResource(R.drawable.native_settings), null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                            Spacer(Modifier.width(10.dp))
                            Text(platforms[platform], color = MaterialTheme.colorScheme.onSecondaryContainer, fontWeight = FontWeight.Bold)
                        }
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Host" to host, "Port" to port.toString()).forEach { (k, v) ->
                                Text(k, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Surface(
                                    Modifier.fillMaxWidth(),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Text(v, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                }

                NativeTextButton(onClick = { actions.openUrl(helpUrls[platform]) }) {
                    Icon(painterResource(R.drawable.privacy_open), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (ru) "Официальная справка ОС" else "Official OS help")
                }
            }
        }
    }
}

@Composable
internal fun ChainScreen(
    state: VetroffUiState,
    actions: VetroffActions,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    val primary = state.profiles.selected
    val exitCandidates = remember(state.profiles.entries, primary) {
        state.profiles.entries.filter { !it.removedFromSubscription && primary != null && ChainConfig.canChain(primary, it) }
    }
    val activeExit = state.profiles.entries.firstOrNull { it.id == state.chain.exitProfileId }
        ?.takeIf { primary != null && ChainConfig.canChain(primary, it) }
    var pickExitDialog by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(if (ru) "Цепочка прокси" else "Proxy chain", onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            NativeSurface(Modifier.fillMaxWidth()) {
                NativeSwitchRow(
                    title = if (ru) "Включить двухзвенную цепочку" else "Enable two-hop proxy chain",
                    summary = if (state.chain.enabled && primary != null && activeExit != null) "${primary.name} → ${activeExit.name}"
                    else (if (ru) "Трафик идёт через входной и выходной серверы" else "Route traffic through entry + exit servers"),
                    icon = R.drawable.settings_webhook,
                    checked = state.chain.enabled,
                    enabled = state.editable,
                ) { actions.saveChain(state.chain.copy(enabled = it)) }
            }

            NativeSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (ru) "1. Входной сервер (выбранный профиль)" else "1. Entry hop (selected profile)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(primary?.name ?: "—", style = MaterialTheme.typography.titleMedium)
                    val entryOk = primary != null && ChainConfig.canBeEntry(primary.protocol)
                    Text(
                        when {
                            primary == null -> ""
                            entryOk -> "${primary.protocol.label} · " + (if (ru) "совместим как вход" else "valid entry hop")
                            else -> "${primary.protocol.label} · " + (if (ru) "прямой TUN AAR (без цепочки)" else "direct TUN AAR (single-hop only)")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (entryOk) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                    )
                }
            }

            NativeSurface(Modifier.fillMaxWidth()) {
                NativeSettingsLink(
                    title = if (ru) "2. Выходной сервер (конечный IP)" else "2. Exit hop (final IP)",
                    icon = R.drawable.native_flash,
                    summary = activeExit?.let { "${it.name} · ${it.protocol.label}" }
                        ?: if (exitCandidates.isEmpty()) (if (ru) "Добавьте профиль Sudoku или Mieru (TCP)" else "Add a Sudoku or Mieru TCP profile")
                        else (if (ru) "Выбрать (${exitCandidates.size} доступно)" else "Tap to choose (${exitCandidates.size} available)"),
                    enabled = state.editable && exitCandidates.isNotEmpty(),
                    onClick = { pickExitDialog = true },
                )
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (ru) "Совместимость 5 официальных ядер" else "5-core compatibility matrix", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    val notes = if (ru) listOf(
                        "Hysteria2 — Вход (SOCKS5). Выход недоступен (QUIC/UDP).",
                        "NaiveProxy — Вход (SOCKS5). Выход недоступен (фиксированный порт URL).",
                        "Sudoku — Вход и Выход (TCP + AEAD/ECDH через локальный мост).",
                        "Mieru — Вход и Выход (для выхода нужен один TCP-сервер).",
                        "VetroffProxy — прямой TUN AAR, работает только в одиночном режиме.",
                    ) else listOf(
                        "Hysteria2 — Entry (SOCKS5). Exit unsupported (QUIC/UDP).",
                        "NaiveProxy — Entry (SOCKS5). Exit unsupported (fixed URL port).",
                        "Sudoku — Entry & Exit (TCP + AEAD/ECDH via loopback relay).",
                        "Mieru — Entry & Exit (single TCP server required for exit).",
                        "VetroffProxy — direct TUN AAR (single-hop only).",
                    )
                    notes.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }

    if (pickExitDialog) {
        AlertDialog(
            onDismissRequest = { pickExitDialog = false },
            title = { Text(if (ru) "Выберите выходной сервер" else "Select exit server") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (candidate in exitCandidates) {
                        val selected = candidate.id == state.chain.exitProfileId
                        Surface(
                            onClick = {
                                actions.saveChain(state.chain.copy(enabled = true, exitProfileId = candidate.id))
                                pickExitDialog = false
                            },
                            shape = MaterialTheme.shapes.medium,
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(candidate.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                    Text(candidate.protocol.label, style = MaterialTheme.typography.bodySmall)
                                }
                                if (selected) Icon(painterResource(R.drawable.native_check), null)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { NativeTextButton(onClick = { pickExitDialog = false }) { Text(if (ru) "Закрыть" else "Close") } },
        )
    }
}
