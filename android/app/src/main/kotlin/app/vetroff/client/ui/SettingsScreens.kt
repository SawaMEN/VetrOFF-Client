package app.vetroff.client.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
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

private enum class SettingsSubmenu { ROOT, IMPORT, EXPORT }

/** Exact 1:1 Material 3 port of hiddify-app's NativeSettingsOverviewScreen. */
@Composable
internal fun SettingsOverviewScreen(
    state: VetroffUiState,
    actions: VetroffActions,
    onNavigate: (String) -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    var menuOpen by remember { mutableStateOf(false) }
    var submenu by remember { mutableStateOf(SettingsSubmenu.ROOT) }
    var confirmReset by remember { mutableStateOf(false) }
    var confirmImportClip by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(
            title = if (ru) "Настройки" else "Settings",
            actions = {
                Box {
                    IconButton(onClick = { submenu = SettingsSubmenu.ROOT; menuOpen = true }) {
                        Icon(painterResource(R.drawable.settings_more), contentDescription = if (ru) "Меню" else "Menu")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        when (submenu) {
                            SettingsSubmenu.ROOT -> {
                                DropdownMenuItem(
                                    text = { Text(if (ru) "Импорт настроек" else "Import settings") },
                                    trailingIcon = { Icon(painterResource(R.drawable.native_chevron), null, Modifier.size(18.dp)) },
                                    enabled = state.editable,
                                    onClick = { submenu = SettingsSubmenu.IMPORT },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (ru) "Экспорт настроек" else "Export settings") },
                                    trailingIcon = { Icon(painterResource(R.drawable.native_chevron), null, Modifier.size(18.dp)) },
                                    onClick = { submenu = SettingsSubmenu.EXPORT },
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text(if (ru) "Сбросить настройки" else "Reset settings", color = MaterialTheme.colorScheme.error) },
                                    enabled = state.editable,
                                    onClick = { menuOpen = false; confirmReset = true },
                                )
                            }
                            SettingsSubmenu.IMPORT -> {
                                DropdownMenuItem(
                                    leadingIcon = { Icon(painterResource(R.drawable.native_back_arrow), null, Modifier.size(18.dp)) },
                                    text = { Text(if (ru) "Назад" else "Back") },
                                    onClick = { submenu = SettingsSubmenu.ROOT },
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text(if (ru) "Из буфера обмена" else "From clipboard") },
                                    enabled = state.editable,
                                    onClick = { menuOpen = false; confirmImportClip = true },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (ru) "Из файла" else "From file") },
                                    enabled = state.editable,
                                    onClick = { menuOpen = false; actions.importSettingsBackup() },
                                )
                            }
                            SettingsSubmenu.EXPORT -> {
                                DropdownMenuItem(
                                    leadingIcon = { Icon(painterResource(R.drawable.native_back_arrow), null, Modifier.size(18.dp)) },
                                    text = { Text(if (ru) "Назад" else "Back") },
                                    onClick = { submenu = SettingsSubmenu.ROOT },
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text(if (ru) "В буфер (без паролей)" else "Copy anonymous") },
                                    onClick = { menuOpen = false; actions.exportSettingsToClipboard(false) },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (ru) "В файл (без паролей)" else "Export anonymous file") },
                                    onClick = { menuOpen = false; actions.exportSettingsBackup(false) },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (ru) "В буфер (полные)" else "Copy full") },
                                    onClick = { menuOpen = false; actions.exportSettingsToClipboard(true) },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (ru) "В файл (полные)" else "Export full file") },
                                    onClick = { menuOpen = false; actions.exportSettingsBackup(true) },
                                )
                            }
                        }
                    }
                }
            },
        )
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SettingsCardItem(
                    title = if (ru) "Профили" else "Profiles",
                    icon = R.drawable.settings_view_list,
                ) { onNavigate(PAGE_PROFILES) }

                SettingsCardItem(
                    title = if (ru) "Общие" else "General",
                    icon = R.drawable.settings_layers,
                ) { onNavigate(PAGE_GENERAL) }

                if (state.profiles.entries.size >= 2) {
                    SettingsCardItem(
                        title = if (ru) "Цепочка подключения" else "Connection chain",
                        summary = if (state.chain.enabled) (if (ru) "Включена" else "Enabled") else (if (ru) "Выкл." else "Off"),
                        icon = R.drawable.settings_webhook,
                    ) { onNavigate(PAGE_CHAIN) }
                }

                SettingsCardItem(
                    title = if (ru) "Туннель" else "Tunnel",
                    icon = R.drawable.native_route,
                ) { onNavigate(PAGE_TUNNEL) }

                SettingsCardItem(
                    title = "DNS",
                    icon = R.drawable.settings_dns,
                ) { onNavigate(PAGE_DNS) }

                SettingsCardItem(
                    title = if (ru) "Входящие и раздача Wi-Fi" else "Inbound & Wi-Fi sharing",
                    icon = R.drawable.settings_input,
                ) { onNavigate(PAGE_INBOUND) }

                SettingsCardItem(
                    title = if (ru) "Диагностика сети" else "Network diagnostics",
                    icon = R.drawable.home_health,
                ) { onNavigate(PAGE_DIAGNOSTICS) }

                SettingsCardItem(
                    title = if (ru) "Журнал" else "Logs",
                    icon = R.drawable.settings_description,
                ) { onNavigate(PAGE_LOGS) }

                SettingsCardItem(
                    title = if (ru) "О приложении" else "About",
                    icon = R.drawable.settings_info,
                ) { onNavigate(PAGE_ABOUT) }
            }
        }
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
    icon: Int,
    summary: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    NativeSurface(Modifier.fillMaxWidth()) {
        NativeSettingsLink(title = title, icon = icon, summary = summary, enabled = enabled, onClick = onClick)
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    summary: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.38f)
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = if (summary == null) 56.dp else 68.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (!summary.isNullOrBlank()) {
                Text(summary, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled, modifier = Modifier.width(60.dp))
    }
}

/** Exact 1:1 port of hiddify-app's NativeSettingsScreen (APP category) using M3 Cards + RadioButton picker dialogs. */
@Composable
internal fun GeneralSettingsScreen(
    state: VetroffUiState,
    actions: VetroffActions,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    var languagePickerOpen by rememberSaveable { mutableStateOf(false) }
    var themePickerOpen by rememberSaveable { mutableStateOf(false) }
    var accentPickerOpen by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(if (ru) "Общие" else "General", onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Card(Modifier.fillMaxWidth()) {
                NativePreferenceValueRow(
                    title = if (ru) "Язык" else "Language",
                    value = if (ru) state.language.labelRu else state.language.labelEn,
                    icon = R.drawable.native_route,
                ) { languagePickerOpen = true }
                HorizontalDivider(Modifier.padding(start = 56.dp))
                NativePreferenceValueRow(
                    title = if (ru) "Тема" else "Theme",
                    value = if (ru) state.themeMode.labelRu else state.themeMode.labelEn,
                    icon = R.drawable.settings_layers,
                ) { themePickerOpen = true }
                HorizontalDivider(Modifier.padding(start = 56.dp))
                NativePreferenceValueRow(
                    title = if (ru) "Акцентный цвет" else "Accent color",
                    value = if (ru) state.accent.labelRu else state.accent.labelEn,
                    icon = R.drawable.home_tune,
                ) { accentPickerOpen = true }
                HorizontalDivider(Modifier.padding(start = 56.dp))
                NativePreferenceValueRow(
                    title = if (ru) "Уведомления VPN" else "VPN notifications",
                    value = if (state.notificationsEnabled) {
                        if (ru) "Включены · Настройки Android" else "Enabled · Android settings"
                    } else {
                        if (ru) "Выключены · Разрешить в Android" else "Off · Allow in Android"
                    },
                    icon = R.drawable.native_shield,
                ) { actions.openNotificationSettings() }
                HorizontalDivider(Modifier.padding(start = 56.dp))
                NativePreferenceValueRow(
                    title = if (ru) "Оптимизация батареи" else "Battery optimization",
                    value = if (ru) "Настройки Android" else "Android settings",
                    icon = R.drawable.privacy_security,
                ) { actions.openBatterySettings() }
            }

            Card(Modifier.fillMaxWidth()) {
                SettingSwitchRow(
                    title = if (ru) "Тактильный отклик" else "Haptic feedback",
                    summary = if (ru) "Вибрация при подключении и отключении" else "Vibrate on connect and disconnect",
                    checked = state.haptics,
                    onChange = actions::setHaptics,
                )
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                SettingSwitchRow(
                    title = if (ru) "Уменьшение движения" else "Reduce motion",
                    summary = if (ru) "Отключить анимации заставки и кнопки" else "Disable splash and motion animations",
                    checked = state.reduceMotion,
                    onChange = actions::setReduceMotion,
                )
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                SettingSwitchRow(
                    title = if (ru) "Динамическое уведомление" else "Dynamic notification",
                    summary = if (ru) "Показывать активный сервер и протокол" else "Show active server and protocol",
                    checked = state.dynamicNotification,
                    onChange = actions::setDynamicNotification,
                )
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                SettingSwitchRow(
                    title = if (ru) "Автообновление подписок" else "Auto-refresh subscriptions",
                    summary = if (ru) "Фоновое обновление по расписанию" else "Background refresh on schedule",
                    checked = state.subscriptionsAutoUpdate,
                    onChange = actions::setSubscriptionsAutoUpdate,
                )
            }

            Card(Modifier.fillMaxWidth()) {
                NativePreferenceValueRow(
                    title = if (ru) "Экспорт профилей и подписок" else "Export profiles & subscriptions",
                    value = if (ru) "Сохранить резервную копию JSON" else "Save JSON backup",
                    icon = R.drawable.native_file,
                    enabled = state.editable,
                ) { actions.exportProfilesBackup() }
                HorizontalDivider(Modifier.padding(start = 56.dp))
                NativePreferenceValueRow(
                    title = if (ru) "Восстановить профили из копии" else "Restore profiles from backup",
                    value = if (ru) "Загрузить файл JSON" else "Load JSON file",
                    icon = R.drawable.privacy_restore,
                    enabled = state.editable,
                ) { actions.restoreProfilesBackup() }
            }
        }
    }

    if (languagePickerOpen) {
        AlertDialog(
            onDismissRequest = { languagePickerOpen = false },
            title = { Text(if (ru) "Язык" else "Language") },
            text = {
                Column {
                    AppLanguage.entries.forEach { lang ->
                        val selected = lang == state.language
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .selectable(selected = selected, role = Role.RadioButton) {
                                    actions.setLanguage(lang)
                                    languagePickerOpen = false
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Text(if (ru) lang.labelRu else lang.labelEn, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { NativeTextButton(onClick = { languagePickerOpen = false }) { Text(if (ru) "Отмена" else "Cancel") } },
        )
    }

    if (themePickerOpen) {
        AlertDialog(
            onDismissRequest = { themePickerOpen = false },
            title = { Text(if (ru) "Тема" else "Theme") },
            text = {
                Column {
                    ThemeMode.entries.forEach { mode ->
                        val selected = mode == state.themeMode
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .selectable(selected = selected, role = Role.RadioButton) {
                                    actions.setThemeMode(mode)
                                    themePickerOpen = false
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Text(if (ru) mode.labelRu else mode.labelEn, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { NativeTextButton(onClick = { themePickerOpen = false }) { Text(if (ru) "Отмена" else "Cancel") } },
        )
    }

    if (accentPickerOpen) {
        AlertDialog(
            onDismissRequest = { accentPickerOpen = false },
            title = { Text(if (ru) "Акцентный цвет" else "Accent color") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AccentChoice.entries.forEach { color ->
                        val selected = color == state.accent
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .selectable(selected = selected, role = Role.RadioButton) {
                                    actions.setAccent(color)
                                    accentPickerOpen = false
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Box(
                                Modifier
                                    .size(18.dp)
                                    .background(Color(color.previewColor), CircleShape),
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(if (ru) color.labelRu else color.labelEn, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { NativeTextButton(onClick = { accentPickerOpen = false }) { Text(if (ru) "Отмена" else "Cancel") } },
        )
    }
}

/** Exact 1:1 port of hiddify-app's NativeTunnelOptionsScreen (Card + IPv6 RadioDialog + MTU Preset Dialog). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TunnelSettingsScreen(
    state: VetroffUiState,
    actions: VetroffActions,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    val settings = state.tunnelSettings
    val isVetroff = state.activeOrSelectedProfile?.protocol == Protocol.VETROFF
    var ipv6Dialog by rememberSaveable { mutableStateOf(false) }
    var mtuDialog by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(if (ru) "Туннель" else "Tunnel", onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Card(Modifier.fillMaxWidth()) {
                NativePreferenceValueRow(
                    title = "IPv6",
                    value = when {
                        isVetroff -> if (ru) "IPv4 + IPv6 (VetroffProxy)" else "IPv4 + IPv6 (VetroffProxy)"
                        settings.ipv6 -> if (ru) "Предпочитать IPv4 + IPv6" else "Dual-stack (IPv4 + IPv6)"
                        else -> if (ru) "Только IPv4" else "IPv4 only"
                    },
                    icon = R.drawable.native_route,
                    enabled = !state.busy && !isVetroff,
                ) { ipv6Dialog = true }
                HorizontalDivider(Modifier.padding(start = 56.dp))
                NativePreferenceValueRow(
                    title = "MTU",
                    value = "${settings.mtu}",
                    icon = R.drawable.native_inbound_tun,
                    enabled = !state.busy,
                ) { mtuDialog = true }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                SettingSwitchRow(
                    title = if (ru) "Автовосстановление VPN" else "VPN auto-recovery",
                    summary = if (settings.autoBalance) {
                        if (ru) "Включено вместе с автовыбором сервера" else "Enabled with automatic server selection"
                    } else if (ru) "До 4 попыток пересоздания туннеля после обрыва" else "Up to 4 retries after interruption",
                    checked = settings.autoRecover || settings.autoBalance,
                    enabled = !state.busy && !settings.autoBalance,
                ) { actions.saveTunnelSettings(settings.copy(autoRecover = it)) }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                SettingSwitchRow(
                    title = if (ru) "VetroffProxy: только TCP" else "VetroffProxy: TCP-only",
                    summary = if (ru) "Отключить UDP внутри туннеля. HTTP/3 по-прежнему использует UDP."
                    else "Disable UDP inside the tunnel. HTTP/3 still uses UDP.",
                    checked = settings.vetroffTcpOnly,
                    enabled = !state.busy,
                ) { actions.saveTunnelSettings(settings.copy(vetroffTcpOnly = it)) }
            }

            VetroffCongestionSettings(state, actions, ru)
            PrivacyPending(state, actions, ru)
        }
    }

    if (ipv6Dialog) {
        AlertDialog(
            onDismissRequest = { ipv6Dialog = false },
            title = { Text("IPv6") },
            text = {
                Column {
                    listOf(
                        false to (if (ru) "Только IPv4 (блокировка IPv6 для VPN-приложений)" else "IPv4 only (block IPv6 for VPN apps)"),
                        true to (if (ru) "IPv4 + IPv6 через VPN" else "IPv4 + IPv6 via VPN"),
                    ).forEach { (enabled, label) ->
                        val selected = settings.ipv6 == enabled
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .selectable(selected = selected, role = Role.RadioButton) {
                                    actions.saveTunnelSettings(settings.copy(ipv6 = enabled))
                                    ipv6Dialog = false
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { NativeTextButton(onClick = { ipv6Dialog = false }) { Text(if (ru) "Отмена" else "Cancel") } },
        )
    }

    if (mtuDialog) {
        var input by remember { mutableStateOf(settings.mtu.toString()) }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { mtuDialog = false },
            title = { Text("MTU") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) { input = it; err = null } },
                        label = { Text("1280–1500") },
                        singleLine = true,
                        isError = err != null,
                        supportingText = err?.let { m -> { Text(m) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1280, 1400, 1420, 1500).forEach { preset ->
                            FilterChip(
                                selected = input == preset.toString(),
                                onClick = { input = preset.toString(); err = null },
                                label = { Text("$preset") },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                NativeTextButton(onClick = {
                    val v = input.toIntOrNull()
                    if (v == null || v !in TunnelSettings.MTU_RANGE) err = "1280–1500"
                    else { actions.saveTunnelSettings(settings.copy(mtu = v)); mtuDialog = false }
                }) { Text("OK") }
            },
            dismissButton = {
                Row {
                    NativeTextButton(onClick = {
                        actions.saveTunnelSettings(settings.copy(mtu = TunnelSettings.DEFAULT.mtu))
                        mtuDialog = false
                    }) { Text(if (ru) "Сброс" else "Reset") }
                    NativeTextButton(onClick = { mtuDialog = false }) { Text(if (ru) "Отмена" else "Cancel") }
                }
            },
        )
    }
}

/** Exact 1:1 port of hiddify-app's NativeDnsOptionsScreen (edge-to-edge NativePreferenceTiles + preset dialogs). */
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
    var editV4 by rememberSaveable { mutableStateOf(false) }
    var editV6 by rememberSaveable { mutableStateOf(false) }
    val ipv6Enabled = settings.ipv6 || state.profiles.selected?.protocol == Protocol.VETROFF

    Column(Modifier.fillMaxSize()) {
        NativePageHeader("DNS", onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp),
        ) {
            if (state.privacyPending) {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    PrivacyPending(state, actions, ru)
                }
            }
            if (state.profiles.selected?.protocol == Protocol.NAIVE) {
                Text(
                    if (ru) "NaiveProxy использует встроенный DNS моста (mapdns). Настройки ниже применяются к VetroffProxy, Sudoku, Hysteria2 и Mieru."
                    else "NaiveProxy uses built-in mapdns. Settings below apply to VetroffProxy, Sudoku, Hysteria2, and Mieru.",
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            NativePreferenceTile(
                title = if (ru) "DNS IPv4 (удалённый)" else "Remote DNS (IPv4)",
                summary = settings.dns4,
                icon = R.drawable.native_dns_vpn_lock,
                enabled = !state.busy,
                onClick = { editV4 = true },
            )
            HorizontalDivider(Modifier.padding(start = 56.dp))
            NativePreferenceTile(
                title = if (ru) "DNS IPv6 (удалённый)" else "Remote DNS (IPv6)",
                summary = settings.dns6,
                icon = R.drawable.native_dns_sync_alt,
                enabled = !state.busy && ipv6Enabled,
                onClick = { editV6 = true },
            )
        }
    }

    if (editV4) {
        DnsInputDialog(
            title = "DNS IPv4",
            initial = settings.dns4,
            defaultValue = TunnelSettings.DEFAULT.dns4,
            presets = listOf("Quad9" to "9.9.9.9", "Cloudflare" to "1.1.1.1", "Google" to "8.8.8.8", "AdGuard" to "94.140.14.14"),
            isV6 = false,
            ru = ru,
            onSave = { value ->
                actions.saveTunnelSettings(settings.copy(dns4 = value))
                editV4 = false
            },
            onDismiss = { editV4 = false },
        )
    }

    if (editV6) {
        DnsInputDialog(
            title = "DNS IPv6",
            initial = settings.dns6,
            defaultValue = TunnelSettings.DEFAULT.dns6,
            presets = listOf(
                "Quad9" to "2620:fe::fe",
                "Cloudflare" to "2606:4700:4700::1111",
                "Google" to "2001:4860:4860::8888",
                "AdGuard" to "2a10:50c0::ad1:ff",
            ),
            isV6 = true,
            ru = ru,
            onSave = { value ->
                actions.saveTunnelSettings(settings.copy(dns6 = value))
                editV6 = false
            },
            onDismiss = { editV6 = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DnsInputDialog(
    title: String,
    initial: String,
    defaultValue: String,
    presets: List<Pair<String, String>>,
    isV6: Boolean,
    ru: Boolean,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember { mutableStateOf(initial) }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it; err = null },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = err != null,
                    supportingText = err?.let { m -> { Text(m) } },
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    presets.forEach { (label, addr) ->
                        FilterChip(
                            selected = input.trim() == addr,
                            onClick = { input = addr; err = null },
                            label = { Text(label) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            NativeTextButton(onClick = {
                val cleaned = input.trim()
                if (!TunnelSettings.validDns(cleaned, isV6)) {
                    err = if (ru) "Некорректный IP-адрес" else "Invalid IP address"
                } else onSave(cleaned)
            }) { Text("OK") }
        },
        dismissButton = {
            Row {
                NativeTextButton(onClick = { onSave(defaultValue) }) { Text(if (ru) "Сброс" else "Reset") }
                NativeTextButton(onClick = onDismiss) { Text(if (ru) "Отмена" else "Cancel") }
            }
        },
    )
}

/** Exact 1:1 port of hiddify-app's NativeInboundOptionsScreen (edge-to-edge tiles + inline LAN actions). */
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
    val ip = state.detectedLanIp
    val reachable = !LanProxyConfig.isLocalOnly(ip)

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(if (ru) "Входящие" else "Inbound", onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp),
        ) {
            NativePreferenceTile(
                title = if (ru) "Режим службы" else "Service mode",
                summary = if (state.lanActive && state.status == ConnectionStatus.READY) {
                    if (ru) "VPN + LAN-прокси (активен · :${lan.port})" else "VPN + LAN proxy (active · :${lan.port})"
                } else if (ru) "VPN (TUN)" else "VPN (TUN)",
                icon = R.drawable.native_inbound_tun,
            )
            HorizontalDivider(Modifier.padding(start = 56.dp))
            NativePreferenceTile(
                title = if (ru) "Смешанный порт (SOCKS5 / HTTP)" else "Mixed port (SOCKS5 / HTTP)",
                summary = "${lan.port}",
                icon = R.drawable.native_inbound_port,
                enabled = state.editable,
                onClick = { portDialog = true },
            )
            HorizontalDivider(Modifier.padding(start = 56.dp))
            NativePreferenceTile(
                title = if (ru) "Логин и пароль прокси" else "Proxy credentials",
                summary = if (lan.password.isBlank()) (if (ru) "Без пароля" else "No password") else "${lan.username} · ••••••",
                icon = R.drawable.native_inbound_merge,
                enabled = state.editable,
                onClick = { authDialog = true },
            )
            HorizontalDivider(Modifier.padding(start = 56.dp))
            NativePreferenceTile(
                title = if (ru) "Раздача VPN по Wi-Fi / LAN" else "Share VPN over Wi-Fi / LAN",
                summary = "IP: ${ip ?: (if (ru) "не обнаружен" else "not detected")} · ${if (ru) "Порт" else "Port"}: ${lan.port}",
                icon = R.drawable.native_quick_share,
                enabled = state.editable,
                onClick = {
                    val nextEnabled = !lan.enabled
                    val nextPass = if (nextEnabled && lan.password.isBlank()) {
                        java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                    } else lan.password
                    actions.saveLanConfig(lan.copy(enabled = nextEnabled, password = nextPass))
                },
                trailing = {
                    Switch(
                        checked = lan.enabled,
                        onCheckedChange = null,
                        enabled = state.editable,
                    )
                },
            )
            FlowRow(
                Modifier.fillMaxWidth().padding(start = 56.dp, end = 16.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NativeElevatedButton(onClick = { actions.copySensitive("SOCKS5 Proxy", lan.socksUrl(ip!!)) }, enabled = reachable) {
                    Icon(painterResource(R.drawable.native_quick_link), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("SOCKS5")
                }
                NativeElevatedButton(onClick = { actions.copySensitive("HTTP Proxy", lan.httpUrl(ip!!)) }, enabled = reachable) {
                    Text("HTTP")
                }
                NativeElevatedButton(onClick = { qrUrl = lan.socksUrl(ip!!) }, enabled = reachable) {
                    Icon(painterResource(R.drawable.native_quick_qr_code), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("QR")
                }
                NativeTextButton(onClick = actions::refreshLanIp) {
                    Icon(painterResource(R.drawable.native_refresh), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (ru) "Обновить IP" else "Refresh IP")
                }
            }
            HorizontalDivider(Modifier.padding(start = 56.dp))
            NativePreferenceTile(
                title = if (ru) "Как подключить второе устройство" else "Second device setup guide",
                summary = "Android · Windows · Linux · macOS · iOS / iPadOS",
                icon = R.drawable.native_wifi_signal,
                onClick = onOpenWifiGuide,
                trailing = { Icon(painterResource(R.drawable.native_chevron), null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            )
            Text(
                if (ru) "Смешанный сервер SOCKS5 + HTTP/HTTPS CONNECT. Работает для NaiveProxy, Sudoku, Hysteria2 и Mieru."
                else "Mixed SOCKS5 + HTTP/HTTPS CONNECT proxy. Works for NaiveProxy, Sudoku, Hysteria2, and Mieru.",
                Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
        ScrollableTabRow(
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
    val primary = state.activeOrSelectedProfile
    val exitCandidates = remember(state.profiles.entries, primary) {
        state.profiles.entries.filter { !it.removedFromSubscription && primary != null && ChainConfig.canChain(primary, it) }
    }
    val activeExit = state.profiles.entries.firstOrNull { it.id == state.chain.exitProfileId }
        ?.takeIf { primary != null && ChainConfig.canChain(primary, it) }
    var pickExitDialog by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        NativePageHeader(if (ru) "Цепочка подключения" else "Connection chain", onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Card(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    NativeChainMotionIcon(extraSecurity = true, active = state.chain.enabled && state.status == ConnectionStatus.READY)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(if (ru) "Двухзвенная цепочка" else "Two-hop proxy chain", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (state.chain.enabled && primary != null && activeExit != null) "${primary.name} → ${activeExit.name}"
                            else (if (ru) "Трафик идёт через входной и выходной серверы" else "Route traffic through entry + exit servers"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.chain.enabled,
                        enabled = state.editable,
                        onCheckedChange = { actions.saveChain(state.chain.copy(enabled = it)) },
                    )
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        if (ru) "1. Входной сервер (основной профиль)" else "1. Entry hop (main profile)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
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
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                NativePreferenceValueRow(
                    title = if (ru) "2. Выходной сервер (конечный IP)" else "2. Exit hop (final IP)",
                    value = activeExit?.let { "${it.name} · ${it.protocol.label}" }
                        ?: if (exitCandidates.isEmpty()) (if (ru) "Добавьте профиль Sudoku или Mieru (TCP)" else "Add a Sudoku or Mieru TCP profile")
                        else (if (ru) "Выбрать (${exitCandidates.size} доступно)" else "Tap to choose (${exitCandidates.size} available)"),
                    icon = R.drawable.native_flash,
                    enabled = state.editable && exitCandidates.isNotEmpty(),
                ) { pickExitDialog = true }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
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
