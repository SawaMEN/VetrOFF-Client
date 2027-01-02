package app.vetroff.client.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.vetroff.client.AppLocale
import app.vetroff.client.ConnectionDiagnostics
import app.vetroff.client.R
import app.vetroff.client.core.ConnectionChecks
import app.vetroff.client.core.ConnectionStatus
import app.vetroff.client.core.ExitInfo
import app.vetroff.client.core.Inspection
import app.vetroff.client.core.RatePoint
import app.vetroff.client.core.ServerProbeResult
import app.vetroff.client.core.ServerRegionDetector
import app.vetroff.client.core.VetroffStatus
import java.util.Locale

private fun ExitInfo.location(ru: Boolean): String {
    val region = country?.let {
        val name = Locale("", it).getDisplayCountry(if (ru) Locale("ru") else Locale.ENGLISH)
        "${ServerRegionDetector.flagEmoji(it)} $name"
    }
    return listOfNotNull(region, city).distinct().joinToString(" · ")
}

@Composable
internal fun ConnectionLink(state: VetroffUiState, ru: Boolean, onClick: () -> Unit) {
    val exit = state.checks.exit
    val summary = when {
        state.checks.running.isNotEmpty() -> if (ru) "Выполняется проверка…" else "Checking…"
        exit != null -> exit.location(ru).ifBlank { exit.maskedIp }
        else -> if (ru) "Маршрут, IP выхода и тест скорости" else "Route, exit IP and speed test"
    }
    NativeSurface(Modifier.fillMaxWidth()) {
        val title = if (ru) "Подключение" else "Connection"
        NativeSettingsLink(
            title = title,
            connectedSince = state.connectedSinceElapsed,
            icon = R.drawable.privacy_route,
            summary = summary,
            onClick = onClick,
        )
    }
}

@Composable
internal fun ConnectionSheet(
    state: VetroffUiState,
    actions: VetroffActions,
    onServers: () -> Unit,
    onDiagnostics: () -> Unit,
    onDismiss: () -> Unit,
) {
    val ru = AppLocale.isRussian(LocalContext.current)
    val profile = state.activeOrSelectedProfile
    val route = state.route
    val probe = profile?.let { state.probeResults[it] }
    val available = !state.busy
    NativeModalSheet(onDismissRequest = onDismiss, sheetMaxWidth = 540.dp) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (ru) "Подключение" else "Connection", style = MaterialTheme.typography.headlineSmall)
            if (state.status != ConnectionStatus.READY || route == null) {
                Text(if (ru) "Нет активного туннеля" else "No active tunnel")
                NativeButton(onClick = onDiagnostics) { Text(if (ru) "Диагностика" else "Diagnostics") }
                return@Column
            }
            val mode = if (route.auto) {
                if (ru) "Автовыбор" else "Automatic"
            } else if (ru) "Вручную" else "Manual"
            Section(mode, state.connectedSinceElapsed) {
                Detail(if (ru) "Сеть устройства" else "Device network", state.networkStatusText)
                Detail(if (route.exit != null) {
                    if (ru) "Входной узел" else "Entry server"
                } else if (ru) "Сервер" else "Server", route.entry)
                route.exit?.let { Detail(if (ru) "Выходной узел" else "Exit server", it) }
                Detail(if (ru) "Интернет через VPN" else "Internet via VPN", ConnectionDiagnostics.probe(probe, ru),
                    error = probe == ServerProbeResult.Failed)
                Note(if (ru) "Задержка до контрольного сайта через весь маршрут. Медиана трёх запросов после установки TLS."
                    else "Delay through the entire route to a test site. Median of three requests after TLS setup.")
                NativeOutlinedButton(
                    onClick = { profile?.let(actions::testServer) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = available && profile != null && probe != ServerProbeResult.Running,
                ) { Text(if (ru) "Проверить задержку" else "Test latency") }
            }
            ExitSection(state.checks, actions, available, ru)
            SpeedSection(state.checks, actions, available, ru)
            Section(if (ru) "Параметры туннеля" else "Tunnel settings") {
                val family = if (route.ipv6) "IPv4 + IPv6" else "IPv4"
                val network = if (route.tcpOnly) "$family · TCP only" else family
                Detail("TUN", "$network · MTU ${route.mtu}")
                Detail("DNS", route.dns)
                fun enabled(on: Boolean) = if (ru) (if (on) "Вкл." else "Выкл.") else (if (on) "On" else "Off")
                Detail(if (ru) "Фильтр DNS" else "DNS filter", enabled(route.filter))
                val apps = when {
                    route.include -> if (ru) "Через VPN · ${route.appCount}" else "Via VPN · ${route.appCount}"
                    route.appCount > 0 -> if (ru) "В обход VPN · ${route.appCount}" else "Bypassing VPN · ${route.appCount}"
                    else -> if (ru) "Все приложения" else "All apps"
                }
                Detail(if (ru) "Приложения" else "Apps", apps)
                Detail(if (ru) "Исключения IP" else "IP exclusions", route.excluded.toString())
                Detail(if (ru) "Автовосстановление" else "Auto recovery", enabled(route.recover))
                if (route.lanPort > 0) Detail("LAN", "${route.lanPort}")
                Detail(if (ru) "Запуск" else "Startup", if (ru) "${route.startup} мс" else "${route.startup} ms")
                if (state.alwaysOn) Detail("Always-on VPN", enabled(true))
                if (state.lockdown) Detail(if (ru) "Блокировка без VPN" else "Block without VPN", enabled(true))
            }
            VetroffStatusCard(state, ru)
            NativeSurface(Modifier.fillMaxWidth()) {
                Column {
                    NativeSettingsLink(if (ru) "Сменить сервер" else "Change server", R.drawable.settings_layers,
                        onServers, enabled = !state.alwaysOn && !state.busy)
                    NativeSettingsLink(if (ru) "Переподключиться" else "Reconnect", R.drawable.native_refresh,
                        { onDismiss(); actions.reconnectActive() }, enabled = available && !state.alwaysOn && profile != null)
                    NativeSettingsLink(if (ru) "Диагностика и журнал" else "Diagnostics and logs", R.drawable.home_health,
                        onDiagnostics)
                }
            }
        }
    }
}

@Composable
private fun ExitSection(checks: ConnectionChecks, actions: VetroffActions, available: Boolean, ru: Boolean) {
    val exit = checks.exit
    var reveal by remember(exit, Inspection.EXIT in checks.running) { mutableStateOf(false) }
    Section(if (ru) "IP выхода" else "Exit IP") {
        if (exit != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (reveal) exit.ip else exit.maskedIp, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                NativeTextButton(onClick = { reveal = !reveal }) {
                    Text(if (reveal) (if (ru) "Скрыть" else "Hide") else (if (ru) "Показать" else "Show"))
                }
                if (reveal) IconButton(onClick = { actions.copySensitive("IP", exit.ip) }) {
                    Icon(painterResource(R.drawable.native_clipboard), if (ru) "Копировать IP" else "Copy IP")
                }
            }
            exit.location(ru).takeIf { it.isNotBlank() }?.let { Text(it) }
            val network = listOfNotNull(exit.network, exit.asn?.let { "AS$it" }).joinToString(" · ")
            if (network.isNotBlank()) Note(network)
        }
        Note(if (ru) "Запрос к Cloudflare через активный VPN. Местоположение определяется приблизительно по IP."
            else "Queries Cloudflare through the active VPN. IP-based location is approximate.")
        if (Inspection.EXIT in checks.failed) ErrorNote(ru)
        NativeButton(onClick = { actions.inspect(Inspection.EXIT) }, modifier = Modifier.fillMaxWidth(), enabled = available && Inspection.EXIT !in checks.running) {
            Text(when {
                Inspection.EXIT in checks.running -> if (ru) "Запрашиваем IP…" else "Checking IP…"
                exit != null -> if (ru) "Обновить IP" else "Refresh IP"
                else -> if (ru) "Проверить IP выхода" else "Check exit IP"
            })
        }
    }
}

@Composable
private fun SpeedSection(checks: ConnectionChecks, actions: VetroffActions, available: Boolean, ru: Boolean) {
    Section(if (ru) "Тест скорости" else "Speed test") {
        Note(if (ru) "Каждый запуск передаёт 2 МиБ тестовых данных через VPN до Cloudflare. Результат зависит от маршрута."
            else "Each test transfers 2 MiB via VPN to Cloudflare. Results depend on the route.")
        for (kind in listOf(Inspection.DOWNLOAD, Inspection.UPLOAD)) {
            val down = kind == Inspection.DOWNLOAD
            val label = if (down) (if (ru) "Загрузка" else "Download") else (if (ru) "Отдача" else "Upload")
            val rate = if (down) checks.download else checks.upload
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.labelLarge)
                    val value = when {
                        checks.queued(kind) -> if (ru) "В очереди" else "Queued"
                        kind in checks.running -> if (ru) "Измеряем…" else "Testing…"
                        rate != null -> String.format(Locale.getDefault(), "%.2f", rate * 8.0 / 1_000_000) +
                            (if (ru) " Мбит/с" else " Mbps")
                        else -> "—"
                    }
                    Text(value, style = MaterialTheme.typography.titleMedium)
                }
                NativeOutlinedButton(onClick = { actions.inspect(kind) }, enabled = available && kind !in checks.running) {
                    Text(if (ru) "Старт" else "Start")
                }
            }
            if (kind in checks.failed) ErrorNote(ru)
        }
    }
}

@Composable
internal fun VetroffStatusCard(state: VetroffUiState, ru: Boolean) {
    if (state.status != ConnectionStatus.READY || state.vetroffStatusJson == null &&
        state.activeOrSelectedProfile?.protocol != app.vetroff.client.core.Protocol.VETROFF) return
    val stats = remember(state.vetroffStatusJson) { VetroffStatus.parse(state.vetroffStatusJson) }
    val version = state.vetroffCoreVersion
    Section(listOfNotNull(if (ru) "Ядро VetroffProxy" else "VetroffProxy core", version).joinToString(" ")) {
        if (stats == null) {
            Note(if (ru) "Статистика ядра пока недоступна" else "Core statistics aren't available yet")
            return@Section
        }
        val status = when {
            stats.closed -> if (ru) "Остановлено" else "Stopped"
            else -> if (ru) "Работает" else "Running"
        }
        Detail(if (ru) "Состояние и транспорт" else "Status and transport",
            listOfNotNull(status, stats.transport).joinToString(" · "), error = stats.closed)
        stats.lastRoute?.let { Detail(if (ru) "Последний выбранный маршрут" else "Last selected route", it) }
        val uploads = listOfNotNull(stats.vatH2Acks?.let { "HTTP/2 · $it" }, stats.vatH3Acks?.let { "HTTP/3 · $it" })
        if (uploads.isNotEmpty()) Detail(if (ru) "Подтверждения блоков отправки" else "Upload acknowledgements", uploads.joinToString("   "))
        stats.vatH3Recoveries?.takeIf { it > 0 }?.let {
            Detail(if (ru) "Успешные возвраты на HTTP/3" else "Successful HTTP/3 recoveries", it.toString())
        }
        state.udpOversize?.takeIf { it.first > 0 || it.second > 0 }?.let { (v4, v6) ->
            Detail(if (ru) "Отброшено слишком больших пакетов UDP" else "Oversized UDP packets dropped",
                "IPv4 · $v4   IPv6 · $v6")
        }
        stats.security?.let { Detail(if (ru) "Защита" else "Security", it) }
        stats.browser?.let { Detail(if (ru) "Профиль браузера" else "Browser profile", it) }
        val counts = listOfNotNull(stats.tcp?.let { "TCP $it" }, stats.udp?.let { "UDP $it" },
            stats.pending?.let { if (ru) "в процессе $it" else "$it pending" })
        if (counts.isNotEmpty()) Detail(if (ru) "Соединения сейчас" else "Current connections", counts.joinToString(" · "))
        stats.limit?.let { Note(if (ru) "Лимит соединений · $it" else "Connection limit · $it") }
        stats.networkChanges?.takeIf { it > 0 }?.let {
            Note(if (ru) "Смен сети за сеанс · $it" else "Network changes this session · $it")
        }
    }
}

@Composable
private fun Section(title: String, connectedSince: Long = 0L, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
            if (connectedSince > 0) ConnectionTitle(title, connectedSince, style = style)
            else Text(title, style = style)
            content()
        }
    }
}

@Composable
private fun Detail(name: String, value: String, error: Boolean = false) {
    Column {
        Note(name)
        Text(value, style = MaterialTheme.typography.bodyMedium,
            color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ErrorNote(ru: Boolean) {
    Text(if (ru) "Не удалось выполнить тест. Проверьте задержку или повторите позже."
        else "Test failed. Check latency or try again later.", color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun TrafficChart(points: List<RatePoint>, ru: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val peak = points.maxOf { maxOf(it.down, it.up) }
    val latest = points.last().elapsed
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Note(if (ru) "Последняя минута" else "Last minute")
        Note((if (ru) "Пик " else "Peak ") + formatBytes(peak, ru) + if (ru) "/с" else "/s")
    }
    Canvas(Modifier.fillMaxWidth().height(64.dp)) {
        val floor = size.height - 2.dp.toPx()
        for (n in 0..2) {
            val y = floor * n / 2
            drawLine(scheme.outlineVariant.copy(alpha = 0.5f), Offset(0f, y), Offset(size.width, y))
        }
        for (down in listOf(true, false)) {
            val color = if (down) scheme.primary else scheme.tertiary
            var previous: Offset? = null
            for (p in points) {
                val value = if (down) p.down else p.up
                val x = size.width * (1f - (latest - p.elapsed) / 60000f)
                val y = floor * (1f - value.toFloat() / maxOf(1L, peak)) + 1.dp.toPx()
                val current = Offset(x, y)
                previous?.let { drawLine(color, it, current, 2.dp.toPx(), StrokeCap.Round) }
                previous = current
            }
        }
    }
}
