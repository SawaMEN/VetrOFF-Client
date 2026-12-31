package app.vetroff.client.ui

import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.vetroff.client.AccessMonitor
import app.vetroff.client.AccessReport
import app.vetroff.client.AuditRequests
import app.vetroff.client.R
import app.vetroff.client.TunnelService
import app.vetroff.client.VpnNotifications
import app.vetroff.client.core.*
import app.vetroff.client.directNetwork
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private enum class Mode(val ru: String, val en: String) {
    SITES("Сервисы", "Services"), ACCESS("Белые списки", "Allowlist"), LEAKS("Утечки", "Leaks");
    fun title(russian: Boolean) = if (russian) ru else en
}

@Composable
internal fun NetworkAuditCard(state: VetroffUiState, actions: VetroffActions, ru: Boolean) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("display", Context.MODE_PRIVATE) }
    var options by remember { mutableStateOf(AuditOptions.decode(prefs.getString(AuditOptions.KEY, null))) }
    var tab by rememberSaveable { mutableStateOf(Mode.SITES) }
    var settings by rememberSaveable { mutableStateOf(false) }
    fun service(next: AuditOptions, command: String = "") {
        if (state.session == null) return
        try {
            context.startService(Intent(context, TunnelService::class.java).setAction(TunnelService.NETWORK_AUDIT)
                .putExtra(AuditOptions.KEY, next.encode()).putExtra("run", command == "run")
                .putExtra("cancel", command == "cancel"))
        } catch (_: RuntimeException) {
            Toast.makeText(context, if (ru) "Служба VPN недоступна" else "VPN service unavailable", Toast.LENGTH_SHORT).show()
        }
    }
    NativeSurface(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val heading = if (tab == Mode.SITES) {
                    if (ru) "Выбрано ${options.services.size} из ${AuditSites.hosts.size}" else "${options.services.size} of ${AuditSites.hosts.size} selected"
                } else tab.title(ru)
                Text(heading, Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                NativeTextButton(onClick = { settings = true }) {
                    Icon(painterResource(R.drawable.native_settings), null, Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(if (ru) "Настроить" else "Configure")
                }
            }
            TabRow(selectedTabIndex = tab.ordinal, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                Mode.entries.forEach { mode ->
                    Tab(selected = tab == mode, onClick = { tab = mode }) {
                        Text(if (ru && mode == Mode.ACCESS) "БС" else mode.title(ru),
                            Modifier.padding(vertical = 14.dp), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            // Dispose jobs and private results with the session or underlying network.
            key(state.session, state.networkHandle) {
                AuditBody(state, options, tab, ru, { settings = true }, actions::openNotificationSettings) { service(options, it) }
            }
        }
    }
    if (settings) AuditSettings(tab, options, ru, { settings = false }) { next ->
        settings = false
        if (next != options) {
            prefs.edit().putString(AuditOptions.KEY, next.encode()).apply()
            options = next
            if (tab == Mode.ACCESS) {
                VpnNotifications.clearAlert(context)
                service(next)
            }
        }
    }
}

@Composable
private fun AuditBody(
    state: VetroffUiState, options: AuditOptions, tab: Mode, ru: Boolean, edit: () -> Unit,
    permissions: () -> Unit, command: (String) -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val session = state.session
    var manual by remember { mutableStateOf(AccessReport()) }
    val notify by rememberUpdatedState(options.notify)
    val local = remember {
        AccessMonitor(context, scope) { report ->
            manual = report
            if (report.state == AccessState.RESTRICTED && notify) VpnNotifications.offlineAlert(context)
        }
    }
    LaunchedEffect(options) { local.configure(options.copy(automatic = false)) }
    val access = if (session != null) state.access else manual
    var vpnSites by remember { mutableStateOf(emptyMap<String, ServiceMeasurement>()) }
    var directSites by remember { mutableStateOf(emptyMap<String, ServiceMeasurement>()) }
    // Permission to compare directly is local to this screen and the current network.
    var compare by remember { mutableStateOf(false) }
    var leaks by remember { mutableStateOf(emptyMap<LeakCheck, LeakResult>()) }
    var revealed by remember { mutableStateOf(false) }
    var serviceJob by remember { mutableStateOf<Job?>(null) }
    var leakJob by remember { mutableStateOf<Job?>(null) }
    // Only invalidate the tab whose targets changed.
    DisposableEffect(options.services) {
        onDispose {
            serviceJob?.cancel()
            vpnSites = emptyMap()
            directSites = emptyMap()
            compare = false
        }
    }
    DisposableEffect(options.leaks) {
        onDispose {
            leakJob?.cancel()
            leaks = emptyMap()
            revealed = false
        }
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                compare = false
                directSites = emptyMap()
                revealed = false
                leaks = emptyMap()
                serviceJob?.cancel()
                leakJob?.cancel()
                if (manual.busy) local.clear()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val targets = AuditSites.services.filter { it.host in options.services }
    val scheme = MaterialTheme.colorScheme
    val ready = !state.busy
    if (tab == Mode.ACCESS) {
        val summary = when {
            !options.enabled -> if (ru) "Проверка БС выключена" else "Allowlist check off"
            !options.canCheck -> if (ru) "Выберите минимум 2 российских и 3 зарубежных сайта" else "Select at least 2 Russian and 3 external sites"
            access.state == AccessState.IDLE -> if (ru) "Сравним доступность сайтов без VPN" else "Compare website reachability outside VPN"
            access.state == AccessState.NO_NETWORK -> if (ru) "Нет доступной исходной сети" else "No underlying network"
            access.state == AccessState.PORTAL -> if (ru) "Сеть требует авторизации" else "Network sign-in required"
            access.state == AccessState.RUNNING -> if (ru) "Первый замер…" else "First check…"
            access.state == AccessState.CONFIRMING -> if (ru) "Перепроверяем ограничения…" else "Confirming restrictions…"
            access.state == AccessState.RESTRICTED -> if (ru) "Ограничения БС · два совпавших замера" else "Possible allowlist · two matching checks"
            access.state == AccessState.OPEN -> if (ru) "Признаков БС нет" else "No sign of allowlisting"
            else -> if (ru) "Недостаточно данных" else "Inconclusive"
        }
        Text(summary, style = MaterialTheme.typography.titleSmall,
            color = if (access.state == AccessState.RESTRICTED) scheme.error else scheme.onSurface)
        if (!options.canCheck) {
            NativeOutlinedButton(edit, Modifier.fillMaxWidth()) { Text(if (ru) "Настроить" else "Configure") }
            return
        }
        Note(if (ru) "Прямые HTTPS-запросы раскрывают сайтам IP вашей сети. Результат косвенный, это не подтверждение блокировки оператором."
            else "Direct HTTPS requests expose your network IP to these sites. Results are indicative only.")
        if (options.automatic) Note(if (ru) "При активном VPN каждые ${options.minutes} мин" else "Every ${options.minutes} min while VPN is active")
        if (options.notify && !state.notificationsEnabled) {
            NativeTextButton(permissions) { Text(if (ru) "Разрешить уведомления в Android" else "Allow notifications in Android") }
        }
        NativeButton(onClick = {
            if (session != null) command(if (access.busy) "cancel" else "run")
            else if (access.busy) local.clear() else {
                VpnNotifications.clearAlert(context)
                local.start()
            }
        }, modifier = Modifier.fillMaxWidth(), enabled = access.busy || ready) {
            Text(if (access.busy) (if (ru) "Остановить" else "Stop") else if (ru) "Проверить БС" else "Check allowlist")
        }
        if (access.timestamp > 0) Note((if (ru) "Последний замер · " else "Last check · ") + DateFormat.format("dd.MM HH:mm:ss", access.timestamp))
        SiteRows(options.domestic, access.sites, ru, if (ru) "Россия" else "Russia")
        SiteRows(options.foreign, access.sites, ru, if (ru) "Зарубежные" else "International")
        return
    }

    val isLeak = tab == Mode.LEAKS
    val count = if (isLeak) options.leaks.size else targets.size
    if (count == 0) {
        Note(if (ru) "Все проверки раздела выключены" else "No checks selected")
        NativeOutlinedButton(edit, Modifier.fillMaxWidth()) { Text(if (ru) "Настроить" else "Configure") }
        return
    }
    if (isLeak) {
        Note(if (ru) "Сравним адреса напрямую и через VPN на ipleak.net. Сайт увидит оба IP. DNS проверяется по уникальным именам. Адреса не сохраняются."
            else "Compare direct and VPN addresses on ipleak.net. It sees both IPs. Unique hostnames test DNS. Addresses are not stored.")
        if (session == null) {
            Text(if (ru) "Сначала подключите VPN" else "Connect VPN first", color = scheme.primary)
            return
        }
    } else if (session != null) {
        Note(if (ru) "Здесь проверяются сайты через ядро VPN. Путь установленного приложения смотрите в разделе «Региональные приложения»."
            else "These checks use the VPN backend. See Regional apps for an installed app’s routing rule.")
        NativeSwitchRow(if (ru) "Сравнить без VPN" else "Compare without VPN",
            if (compare) (if (ru) "Сайты увидят IP вашей сети" else "Sites will see your network IP") else null,
            null, compare, serviceJob == null && state.networkHandle != null) {
            compare = it
            if (!it) directSites = emptyMap()
        }
    } else {
        Note(if (ru) "VPN отключён. При прямой проверке сайты увидят IP вашей сети."
            else "VPN is off. Direct checks expose your network IP to these sites.")
    }
    val direct = !isLeak && (session == null || compare)
    val total = if (direct && session != null) 2 * count else count
    val done = if (isLeak) leaks.size else vpnSites.size + directSites.size
    val job = if (isLeak) leakJob else serviceJob
    NativeButton(onClick = {
        if (job != null) {
            job.cancel()
        } else {
            val network = context.directNetwork()
            if (direct && (network == null || network.networkHandle != state.networkHandle)) {
                Toast.makeText(context, if (ru) "Исходная сеть недоступна" else "Underlying network unavailable", Toast.LENGTH_SHORT).show()
                return@NativeButton
            }
            val next = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                try {
                    if (isLeak && session != null) {
                        revealed = false
                        leaks = emptyMap()
                        for (kind in options.leaks) {
                            val result = AuditRequests.leak(context, kind, network, session)
                            ensureActive()
                            if (network != context.directNetwork()) break
                            leaks = leaks + (kind to result)
                        }
                    } else {
                        vpnSites = emptyMap()
                        directSites = emptyMap()
                        coroutineScope {
                            if (session != null) launch {
                                AuditRequests.services(context, targets, session = session) { host, value ->
                                    vpnSites = vpnSites + (host to value)
                                }
                            }
                            if (direct && network != null) launch {
                                AuditRequests.services(context, targets, network = network) { host, value ->
                                    if (context.directNetwork() == network) directSites = directSites + (host to value)
                                }
                            }
                        }
                    }
                } finally {
                    if (isLeak) leakJob = null else serviceJob = null
                }
            }
            if (isLeak) leakJob = next else serviceJob = next
            next.start()
        }
    }, modifier = Modifier.fillMaxWidth(), enabled = job != null ||
        (ready && (!direct || state.networkHandle != null))) {
        Text(when {
            job != null -> if (ru) "Остановить · $done из $total" else "Stop · $done of $total"
            isLeak -> if (ru) "Проверить утечки" else "Test for leaks"
            session == null -> if (ru) "Проверить без VPN" else "Check without VPN"
            compare -> if (ru) "Сравнить оба маршрута" else "Compare both routes"
            else -> if (ru) "Проверить через VPN" else "Check via VPN"
        })
    }
    if (!isLeak) {
        val running = serviceJob != null
        ServiceTable(targets, directSites, vpnSites, running && direct, running && session != null, ru)
        Note(if (ru) "Задержка HTTPS — медиана трёх запросов после настройки TLS. Нажмите на строку, чтобы увидеть замеры. Ответ сайта не гарантирует вход или воспроизведение видео."
            else "HTTPS delay is the median of three requests after TLS setup. Tap a row for samples. Responses do not guarantee login or playback.")
        return
    }
    if (leaks.isNotEmpty()) {
        NativeTextButton({ revealed = !revealed }) {
            Text(if (revealed) (if (ru) "Скрыть IP" else "Hide IPs") else if (ru) "Показать IP" else "Show IPs")
        }
    }
    for (kind in options.leaks) {
        HorizontalDivider()
        Text(kind.label, style = MaterialTheme.typography.titleSmall)
        val value = leaks[kind]
        if (value == null) { Note("—"); continue }
        val result = value.signal(kind)
        val message = when (result) {
            LeakSignal.SAME_IP -> if (ru) "IP совпал · возможна утечка" else "Same IP · possible leak"
            LeakSignal.DIFFERENT -> if (ru) "Адреса различаются" else "Addresses differ"
            LeakSignal.SHARED_DNS -> if (ru) "Есть общий DNS. Это не доказывает утечку." else "Shared DNS. This alone does not prove a leak."
            LeakSignal.NO_BASELINE -> if (ru) "Нет прямого ответа для сравнения" else "Direct baseline unavailable"
            LeakSignal.NO_TUNNEL -> if (ru) "Нет ответа через VPN" else "No response via VPN"
        }
        Text(message, color = if (result == LeakSignal.SAME_IP) scheme.error else scheme.onSurface,
            style = MaterialTheme.typography.bodyMedium)
        fun fmt(ips: Set<String>) = if (ips.isEmpty()) "—" else if (revealed) ips.joinToString(", ") else "•••• × ${ips.size}"
        Note((if (ru) "Напрямую · " else "Direct · ") + fmt(value.direct) + "\nVPN · " + fmt(value.tunnel))
    }
    Note(if (ru) "Тест охватывает HTTPS и DNS выбранного маршрута. Другие приложения и WebRTC могут использовать иной путь."
        else "This tests HTTPS and DNS on the active route. Other apps and WebRTC may use different paths.")
}

private val LeakCheck.label get() = when (this) {
    LeakCheck.IPV4 -> "IPv4"
    LeakCheck.IPV6 -> "IPv6"
    LeakCheck.DNS -> "DNS"
}

@Composable
private fun Note(value: String) = Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun SiteRows(targets: List<AuditSite>, replies: Map<String, SiteReply>, ru: Boolean, title: String) {
    val answered = targets.count { replies[it.host]?.responded == true }
    Text("$title · $answered/${targets.size}", style = MaterialTheme.typography.titleSmall)
    for (target in targets) {
        val reply = replies[target.host]
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (ru) target.russian else target.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            val label = when {
                reply == null -> "—"
                !reply.responded -> if (ru) "Нет ответа" else "No response"
                !reply.available -> if (ru) "Есть ответ · HTTP ${reply.code}" else "Answered · HTTP ${reply.code}"
                reply.millis <= 0 -> if (ru) "Есть ответ" else "Answered"
                else -> "${reply.millis} " + if (ru) "мс" else "ms"
            }
            Text(label, style = MaterialTheme.typography.labelLarge, color = when {
                reply == null -> MaterialTheme.colorScheme.onSurfaceVariant
                reply.responded -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.error
            })
        }
    }
    if (targets.any { replies[it.host]?.code == 498 }) {
        Note(if (ru) "HTTP 498 · сайт ответил, но отклонил запрос проверки. Для БС это подтверждает связь с сайтом."
            else "HTTP 498 · the site rejected the check. For allowlist detection it still counts as a response.")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AuditSettings(
    tab: Mode, saved: AuditOptions, ru: Boolean, dismiss: () -> Unit, save: (AuditOptions) -> Unit,
) {
    var draft by remember { mutableStateOf(saved) }
    fun toggle(set: Set<String>, host: String) = if (host in set) set - host else set + host
    val valid = tab != Mode.ACCESS || !draft.enabled || draft.canCheck
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(tab.title(ru)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                when (tab) {
                    Mode.ACCESS -> {
                        NativeSwitchRow(if (ru) "Проверка БС" else "Allowlist checks", null, null, draft.enabled, true) {
                            draft = draft.copy(enabled = it, automatic = it && draft.automatic)
                        }
                        if (draft.enabled) {
                            NativeSwitchRow(if (ru) "Автопроверка" else "Auto check",
                                if (ru) "При подключении и смене сети, затем по таймеру" else "On connect, network change and timer",
                                null, draft.automatic, true) { draft = draft.copy(automatic = it) }
                            if (draft.automatic) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AuditSites.intervals.forEach { n ->
                                        FilterChip(draft.minutes == n, { draft = draft.copy(minutes = n) },
                                            { Text("$n " + if (ru) "мин" else "min") })
                                    }
                                }
                            }
                            NativeSwitchRow(if (ru) "В шторке" else "Notifications",
                                if (ru) "Показывать ограничения БС" else "Show allowlist warnings",
                                null, draft.notify, true) { draft = draft.copy(notify = it) }
                            Note(if (ru) "Сайты проверяются напрямую, даже при активном VPN. Они увидят IP исходной сети."
                                else "Sites are checked directly even with VPN on. They see the network IP.")
                            Text(if (ru) "Россия · минимум 2" else "Russia · at least 2")
                            SitePicker(AuditSites.domestic, draft.direct, ru) { draft = draft.copy(direct = toggle(draft.direct, it)) }
                            Text(if (ru) "Зарубежные · минимум 3" else "International · at least 3")
                            SitePicker(AuditSites.foreign, draft.direct, ru) { draft = draft.copy(direct = toggle(draft.direct, it)) }
                            if (!valid) Text(if (ru) "Недостаточно сайтов для сравнения" else "Select more sites",
                                color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Mode.SITES -> {
                        Text(if (ru) "Через VPN · ${draft.services.size} из ${AuditSites.hosts.size}" else "Via VPN · ${draft.services.size} of ${AuditSites.hosts.size}")
                        Row {
                            NativeTextButton({ draft = draft.copy(services = AuditSites.hosts) }) { Text(if (ru) "Все" else "All") }
                            NativeTextButton({ draft = draft.copy(services = emptySet()) }) { Text(if (ru) "Снять все" else "None") }
                        }
                        SitePicker(AuditSites.services, draft.services, ru) { draft = draft.copy(services = toggle(draft.services, it)) }
                    }
                    Mode.LEAKS -> {
                        Note(if (ru) "Только вручную. Отключите все пункты, чтобы выключить тест." else "Manual only. Deselect all checks to disable.")
                        LeakCheck.entries.forEach { item ->
                            NativeSwitchRow(item.label, null, null, item in draft.leaks, true) {
                                draft = draft.copy(leaks = if (it) draft.leaks + item else draft.leaks - item)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { NativeTextButton({ save(draft) }, enabled = valid) { Text(if (ru) "Сохранить" else "Save") } },
        dismissButton = { NativeTextButton(dismiss) { Text(if (ru) "Отмена" else "Cancel") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SitePicker(sites: List<AuditSite>, selected: Set<String>, ru: Boolean, toggle: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        sites.forEach { target ->
            FilterChip(target.host in selected, onClick = { toggle(target.host) },
                label = { Text(if (ru) target.russian else target.name) })
        }
    }
}
