package app.vetroff.client.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.vetroff.client.ActiveInternetResult
import app.vetroff.client.R
import app.vetroff.client.core.ChainConfig
import app.vetroff.client.core.ConnectionStatus
import app.vetroff.client.core.Profile
import app.vetroff.client.core.ProfileForm
import app.vetroff.client.core.Protocol
import app.vetroff.client.core.ServerProbeResult
import app.vetroff.client.core.ServerRegionDetector
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal enum class RefreshPhase { UPDATING, SUCCESS, FAILURE }

private data class ProviderArtwork(val keyword: String, val drawable: Int, val color: Color)

private val providerArtworks = listOf(
    ProviderArtwork("cloudflare", R.drawable.native_provider_cloudflare, Color(0xFFF38020)),
    ProviderArtwork("hetzner", R.drawable.native_provider_hetzner, Color(0xFFD50C2D)),
    ProviderArtwork("ovh", R.drawable.native_provider_ovh, Color(0xFF123F6D)),
    ProviderArtwork("azure", R.drawable.native_provider_cloud, Color(0xFF0078D4)),
    ProviderArtwork("amazon", R.drawable.native_provider_cloud, Color(0xFFFF9900)),
    ProviderArtwork("aws", R.drawable.native_provider_cloud, Color(0xFFFF9900)),
    ProviderArtwork("oracle", R.drawable.native_provider_storage, Color(0xFFF80000)),
    ProviderArtwork("fastly", R.drawable.native_provider_fastly, Color(0xFFFF282D)),
    ProviderArtwork("digitalocean", R.drawable.native_provider_digitalocean, Color(0xFF0080FF)),
    ProviderArtwork("alibaba", R.drawable.native_provider_alibabacloud, Color(0xFFFF6A00)),
    ProviderArtwork("google", R.drawable.native_provider_googlecloud, Color(0xFF4285F4)),
    ProviderArtwork("starlink", R.drawable.native_provider_satellite, Color(0xFF000000)),
)

/** Exact port of hiddify-app's NativeOutboundCountryBadge with crisp circle-flags & provider badge. */
@Composable
internal fun NativeOutboundCountryBadge(
    countryCode: String,
    size: Dp = 40.dp,
    organization: String = "",
) {
    val code = countryCode.lowercase(Locale.ROOT)
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (code.isBlank()) {
            Icon(
                painterResource(R.drawable.native_question_circle),
                contentDescription = null,
                modifier = Modifier.size(size),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val key = if (code == "ir") "ir-shir" else code
            Image(
                painterResource(NativeFlagDrawables[key] ?: R.drawable.native_flag_xx),
                contentDescription = code.uppercase(Locale.ROOT),
                modifier = Modifier
                    .size((size - 6.dp).coerceAtLeast(1.dp))
                    .clip(RoundedCornerShape(8.dp)),
            )
            val provider = providerArtworks.firstOrNull { organization.lowercase(Locale.ROOT).contains(it.keyword) }
            if (provider != null) {
                val badgeSize = size / 2.5f
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .size(badgeSize)
                        .background(provider.color, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(provider.drawable),
                        contentDescription = null,
                        modifier = Modifier.size((badgeSize - 6.dp).coerceAtLeast(1.dp)),
                        tint = Color.White,
                    )
                }
            }
        }
    }
}

/** Exact port of hiddify-app's NativeRefreshMotionIcon. */
@Composable
internal fun NativeRefreshMotionIcon(
    phase: RefreshPhase?,
    modifier: Modifier = Modifier,
) {
    val motion = LocalVetroffMotionEnabled.current
    val colors = MaterialTheme.colorScheme
    Box(modifier.size(22.dp), contentAlignment = Alignment.Center) {
        AnimatedContent(
            targetState = phase,
            transitionSpec = {
                if (!motion) EnterTransition.None togetherWith ExitTransition.None
                else (fadeIn(tween(210)) + scaleIn(tween(210), initialScale = 0.85f)) togetherWith
                    (fadeOut(tween(130)) + scaleOut(tween(130), targetScale = 0.92f))
            },
            label = "SubscriptionUpdateState",
        ) { shown ->
            when (shown) {
                RefreshPhase.UPDATING ->
                    if (motion) CircularProgressIndicator(Modifier.size(19.dp), strokeWidth = 2.4.dp, color = colors.primary)
                    else Box(Modifier.size(19.dp).border(2.dp, colors.primary, CircleShape))
                RefreshPhase.SUCCESS ->
                    Icon(painterResource(R.drawable.native_check), null, Modifier.size(22.dp), tint = colors.primary)
                RefreshPhase.FAILURE ->
                    Icon(painterResource(R.drawable.privacy_error), null, Modifier.size(22.dp), tint = colors.error)
                null -> Icon(painterResource(R.drawable.native_profile_update), null, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
            }
        }
    }
}

/** Exact port of hiddify-app's NativeChainMotionIcon (orbiting shield for active 2-hop chain). */
@Composable
internal fun NativeChainMotionIcon(
    extraSecurity: Boolean = true,
    active: Boolean,
    profileMode: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val main = when {
        !active -> colors.onSurfaceVariant
        profileMode -> Color(0xFF4DA3E8)
        extraSecurity -> Color(0xFF5BD68A)
        else -> Color(0xFFFFC94D)
    }
    val light = when {
        profileMode -> Color(0xFF3CC8E0)
        extraSecurity -> Color(0xFF3CC8E0)
        else -> Color(0xFFFF8A3D)
    }
    val animated = active && LocalVetroffMotionEnabled.current
    val degrees: State<Float> = if (animated) {
        val transition = rememberInfiniteTransition(label = "chainStatusIcon")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(if (extraSecurity) 4200 else 5200, easing = LinearEasing), RepeatMode.Restart),
            label = "chainIconRotation",
        )
    } else rememberUpdatedState(0f)

    if (extraSecurity) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.native_shield), null, Modifier.size(20.dp), tint = main)
            if (animated) {
                Canvas(Modifier.matchParentSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    for (trail in 3 downTo 0) {
                        val radians = (degrees.value - trail * 11f) * PI / 180.0
                        val depth = sin(radians)
                        val front = depth >= 0.0
                        val dot = Offset(
                            center.x + cos(radians).toFloat() * size.width * 0.37f,
                            center.y + depth.toFloat() * size.height * 0.15f,
                        )
                        val opacity = (if (front) 1f else 0.38f) * (1f - trail * 0.23f)
                        drawCircle(
                            color = light.copy(alpha = opacity),
                            radius = size.minDimension * (if (trail == 0) 0.078f else 0.047f),
                            center = dot,
                        )
                    }
                }
            }
        }
    } else {
        Canvas(
            Modifier
                .size(25.dp)
                .graphicsLayer {
                    rotationZ = if (animated) (sin(degrees.value * PI / 180.0) * 10.0).toFloat() else 0f
                },
        ) {
            val unit = size.minDimension
            val ring = Offset(unit * 0.35f, unit * 0.34f)
            val stroke = unit * 0.095f
            drawCircle(main, radius = unit * 0.16f, center = ring, style = Stroke(stroke))
            drawLine(main, Offset(unit * 0.47f, unit * 0.46f), Offset(unit * 0.80f, unit * 0.79f), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(main, Offset(unit * 0.66f, unit * 0.65f), Offset(unit * 0.75f, unit * 0.56f), strokeWidth = stroke * 0.85f, cap = StrokeCap.Round)
            drawLine(main, Offset(unit * 0.75f, unit * 0.74f), Offset(unit * 0.83f, unit * 0.65f), strokeWidth = stroke * 0.85f, cap = StrokeCap.Round)
        }
    }
}

internal fun delaySignalBars(delayMs: Long): Int = when {
    delayMs <= 0L -> 0
    delayMs < 150L -> 4
    delayMs < 350L -> 3
    delayMs < 700L -> 2
    else -> 1
}

/** Exact port of hiddify-app's NativeProxyStatusIndicator (4-bar Canvas signal / numeric ms). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NativeProxyStatusIndicator(
    probe: ServerProbeResult?,
    signalStyle: Boolean,
    enabled: Boolean,
    ru: Boolean,
    onTest: () -> Unit,
    onToggleStyle: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val tint = when (probe) {
        ServerProbeResult.Failed -> scheme.error
        is ServerProbeResult.Success -> if (probe.millis < 800L) scheme.primary else scheme.tertiary
        ServerProbeResult.Running -> scheme.primary
        null -> scheme.onSurfaceVariant
    }
    val motion = LocalVetroffMotionEnabled.current
    Box(
        Modifier
            .widthIn(min = 64.dp, max = 112.dp)
            .heightIn(min = 48.dp)
            .combinedClickable(enabled = enabled, onClick = onTest, onLongClick = onToggleStyle)
            .padding(6.dp),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = Triple(probe, signalStyle, enabled),
            transitionSpec = {
                if (motion) fadeIn(tween(180, delayMillis = 70)) togetherWith fadeOut(tween(70))
                else EnterTransition.None togetherWith ExitTransition.None
            },
            label = "ProxySignalState",
        ) { (shownProbe, shownSignal, _) ->
            when (shownProbe) {
                is ServerProbeResult.Success -> {
                    if (shownSignal) {
                        val bars = delaySignalBars(shownProbe.millis)
                        Canvas(Modifier.size(30.dp, 24.dp)) {
                            val unit = size.width / 7f
                            for (index in 0..3) {
                                val height = size.height * (0.28f + index * 0.24f)
                                drawRoundRect(
                                    tint.copy(alpha = if (index < bars) 1f else 0.18f),
                                    Offset(index * unit * 2f, size.height - height),
                                    Size(unit, height),
                                    CornerRadius(unit / 2f),
                                )
                            }
                        }
                    } else {
                        Text(
                            "${shownProbe.millis}",
                            color = tint,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                ServerProbeResult.Running -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = tint)
                ServerProbeResult.Failed -> Text(
                    if (ru) "Таймаут" else "Timeout",
                    color = tint,
                    style = MaterialTheme.typography.labelMedium,
                )
                null -> Text(
                    "—",
                    color = tint,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

/** Obscures IP address or domain host in Home active server footer until tapped (matches hiddify-app). */
internal fun obscureEndpoint(endpoint: String): String {
    val hostPort = endpoint.substringBefore(" ·").substringBefore(" (").trim()
    val host = when {
        hostPort.startsWith("[") -> hostPort.substringAfter('[').substringBefore(']')
        ':' in hostPort && hostPort.count { it == ':' } == 1 -> hostPort.substringBefore(':')
        else -> hostPort
    }
    if (host.isBlank()) return "*.*.*.*"
    val parts = host.split('.')
    return when {
        parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 } -> "${parts.first()}.*.*.${parts.last()}"
        ':' in host -> host.split(':').mapIndexed { idx, p -> if (idx == 0) p else "*".repeat(p.length.coerceAtLeast(1)) }.joinToString(":")
        parts.size >= 2 -> {
            val first = parts.first()
            val masked = if (first.length <= 2) "***" else "${first.first()}***${first.last()}"
            "$masked.${parts.last()}"
        }
        else -> "*.*.*.*"
    }
}

private enum class HealthTone { GOOD, PENDING, ERROR, UNKNOWN }

/** Exact port of hiddify-app's NativeConnectionHealthSheet showing the 4-stage live connection path. */
@Composable
internal fun ConnectionHealthSheet(
    state: VetroffUiState,
    ru: Boolean,
    fastestProfile: Profile?,
    onDismiss: () -> Unit,
    onFullDiagnostics: () -> Unit,
    onTestSelected: () -> Unit,
    onChainSettings: () -> Unit,
    onSwitchToFastest: () -> Unit,
) {
    val motion = LocalVetroffMotionEnabled.current
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { revealed = true }

    val selected = state.activeOrSelectedProfile
    val probe = selected?.let { state.probeResults[it] }

    val vpnTone = when (state.status) {
        ConnectionStatus.READY -> HealthTone.GOOD
        ConnectionStatus.STARTING, ConnectionStatus.STOPPING -> HealthTone.PENDING
        ConnectionStatus.FAILED -> HealthTone.ERROR
        ConnectionStatus.IDLE -> HealthTone.UNKNOWN
    }
    val vpnDetail = when (state.status) {
        ConnectionStatus.READY -> if (ru) "Подключено (локальный TUN запущен)" else "Connected (local TUN running)"
        ConnectionStatus.STARTING -> if (ru) "Запуск…" else "Connecting…"
        ConnectionStatus.STOPPING -> if (ru) "Отключение…" else "Disconnecting…"
        ConnectionStatus.FAILED -> if (ru) "Ошибка запуска" else "Failed"
        ConnectionStatus.IDLE -> if (ru) "Отключено" else "Disconnected"
    }

    val serverTone = when (probe) {
        is ServerProbeResult.Success -> HealthTone.GOOD
        ServerProbeResult.Running -> HealthTone.PENDING
        ServerProbeResult.Failed -> HealthTone.ERROR
        null -> HealthTone.UNKNOWN
    }
    val serverDetail = when {
        selected == null -> if (ru) "Профиль не выбран" else "No profile selected"
        probe is ServerProbeResult.Success -> "${selected.name} · ${probe.millis} ms (${selected.protocol.label})"
        probe == ServerProbeResult.Running -> if (ru) "Идёт проверка сервера…" else "Probing server…"
        probe == ServerProbeResult.Failed -> if (ru) "${selected.name}: нет ответа" else "${selected.name}: timeout"
        else -> if (ru) "${selected.name} · не проверен" else "${selected.name} · untested"
    }

    val chainConfigured = state.chain.enabled
    val chainExit = state.profiles.entries.firstOrNull { it.id == state.chain.exitProfileId }
    val chainTone = when {
        !chainConfigured -> HealthTone.UNKNOWN
        state.status == ConnectionStatus.READY && !state.chainSummary.isNullOrBlank() -> HealthTone.GOOD
        state.status == ConnectionStatus.STARTING -> HealthTone.PENDING
        selected != null && chainExit != null && !ChainConfig.canChain(selected, chainExit) -> HealthTone.ERROR
        else -> HealthTone.UNKNOWN
    }
    val chainDetail = when {
        !chainConfigured -> if (ru) "Отключена (одиночный сервер)" else "Off (single hop)"
        !state.chainSummary.isNullOrBlank() -> state.chainSummary
        chainExit != null -> if (ru) "Настроена: выход ${chainExit.name}" else "Configured: exit ${chainExit.name}"
        else -> if (ru) "Выходной сервер не выбран" else "Exit server not selected"
    }

    val internetTone = when (state.internetResult) {
        is ActiveInternetResult.Success -> HealthTone.GOOD
        ActiveInternetResult.Running -> HealthTone.PENDING
        ActiveInternetResult.Failed -> HealthTone.ERROR
        ActiveInternetResult.Unavailable, null -> HealthTone.UNKNOWN
    }
    val internetDetail = when (val res = state.internetResult) {
        is ActiveInternetResult.Success -> if (ru) "Интернет доступен (${res.millis} ms)" else "Internet reachable (${res.millis} ms)"
        ActiveInternetResult.Running -> if (ru) "Проверка подключения…" else "Checking internet…"
        ActiveInternetResult.Failed -> if (ru) "Нет ответа через туннель" else "No response via tunnel"
        ActiveInternetResult.Unavailable -> if (ru) "Прямой TUN AAR (проверьте сервер)" else "Direct TUN AAR (use server probe)"
        null -> if (state.status == ConnectionStatus.READY) (if (ru) "Ещё не проверено" else "Not checked yet")
        else (if (ru) "Подключите VPN для проверки" else "Connect VPN to check")
    }

    val rows = listOf(
        Triple(if (ru) "Туннель VPN" else "VPN tunnel", vpnDetail, vpnTone),
        Triple(if (ru) "Выбранный сервер" else "Selected server", serverDetail, serverTone),
        Triple(if (ru) "Цепочка прокси" else "Proxy chain", chainDetail, chainTone),
        Triple(if (ru) "Доступ в интернет" else "Internet access", internetDetail, internetTone),
    )

    NativeModalSheet(onDismissRequest = onDismiss, sheetMaxWidth = 480.dp) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (ru) "Путь подключения" else "Connection path", style = MaterialTheme.typography.titleLarge)
            Text(
                if (ru) "Показывает реальное состояние локального TUN, выбранного узла, цепочки и проверки HTTPS 204."
                else "Shows observed status of local TUN, selected node, proxy chain, and HTTPS 204 check.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            rows.forEachIndexed { index, (title, detail, tone) ->
                AnimatedVisibility(
                    visible = revealed || !motion,
                    enter = fadeIn(tween(if (motion) 180 else 0, delayMillis = if (motion) 55 * index else 0)) +
                        slideInVertically(tween(if (motion) 180 else 0, delayMillis = if (motion) 55 * index else 0)) { it / 6 },
                ) {
                    HealthLineCard(title, detail, tone)
                }
            }
            Spacer(Modifier.height(6.dp))
            NativeButton(
                onClick = { onDismiss(); onFullDiagnostics() },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (ru) "Полная диагностика" else "Full diagnostics")
            }
            if (fastestProfile != null) {
                NativeButton(
                    onClick = { onDismiss(); onSwitchToFastest() },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (ru) "Переключиться на самый быстрый (${fastestProfile.name})" else "Switch to fastest (${fastestProfile.name})")
                }
            }
            if (selected != null) {
                NativeOutlinedButton(
                    onClick = { onDismiss(); onTestSelected() },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (ru) "Проверить выбранный сервер" else "Test selected server")
                }
            }
            if (chainConfigured) {
                NativeTextButton(
                    onClick = { onDismiss(); onChainSettings() },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (ru) "Настройки цепочки" else "Chain settings")
                }
            }
        }
    }
}

@Composable
private fun HealthLineCard(title: String, detail: String, tone: HealthTone) {
    val scheme = MaterialTheme.colorScheme
    val color = when (tone) {
        HealthTone.GOOD -> scheme.primary
        HealthTone.PENDING -> scheme.tertiary
        HealthTone.ERROR -> scheme.error
        HealthTone.UNKNOWN -> scheme.outline
    }
    Surface(shape = MaterialTheme.shapes.medium, color = scheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(12.dp).background(color, CircleShape))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
    }
}

/** Exact port of hiddify-app's NativeOutboundInfoDialog tailored to the 5 official VetrOFF cores. */
@Composable
internal fun ServerInfoDialog(
    profile: Profile,
    selected: Boolean,
    probe: ServerProbeResult?,
    ru: Boolean,
    onOpenDetails: () -> Unit,
    onDismiss: () -> Unit,
) {
    val region = remember(profile.name) { ServerRegionDetector.detect(profile.name) }
    val endpoint = remember(profile) { ProfileForm.endpointSummary(profile) }
    val vetroffInfo = remember(profile) { if (profile.protocol == Protocol.VETROFF) ProfileForm.inspectVetroff(profile.link) else null }
    val sudokuInfo = remember(profile) { if (profile.protocol == Protocol.SUDOKU) ProfileForm.parseSudoku(profile.link) else null }
    val hyInfo = remember(profile) { if (profile.protocol == Protocol.HYSTERIA) ProfileForm.parseHysteria(profile.link) else null }
    val mieruInfo = remember(profile) { if (profile.protocol == Protocol.MIERU) ProfileForm.parseMieru(profile.link) else null }
    val yes = if (ru) "Да" else "Yes"
    val no = if (ru) "Нет" else "No"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NativeOutboundCountryBadge(region?.code.orEmpty(), size = 34.dp, organization = profile.name)
                SelectionContainer { Text(profile.name, maxLines = 2) }
            }
        },
        text = {
            SelectionContainer {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 400.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ServerInfoRow(if (ru) "Протокол" else "Protocol", profile.protocol.label)
                    ServerInfoRow(if (ru) "Адрес" else "Endpoint", endpoint.orEmpty())
                    if (region != null) ServerInfoRow(if (ru) "Регион" else "Region", region.code)
                    ServerInfoRow(
                        if (ru) "Задержка" else "Delay",
                        when (probe) {
                            is ServerProbeResult.Success -> "${probe.millis} ms"
                            ServerProbeResult.Running -> if (ru) "Проверка…" else "Testing…"
                            ServerProbeResult.Failed -> if (ru) "Таймаут" else "Timeout"
                            null -> if (ru) "Не проверен" else "Untested"
                        },
                    )
                    ServerInfoRow(if (ru) "Выбран" else "Selected", if (selected) yes else no)
                    ServerInfoRow(if (ru) "Выход цепочки" else "Chain exit", if (ChainConfig.canBeExit(profile)) yes else no)
                    profile.mtuOverride?.let { ServerInfoRow("MTU", it.toString()) }
                    if (vetroffInfo != null) {
                        ServerInfoRow(if (ru) "Транспорт" else "Transport", vetroffInfo.transport)
                        if (vetroffInfo.flags.isNotEmpty()) {
                            ServerInfoRow(if (ru) "Опции" else "Flags", vetroffInfo.flags.joinToString(", "))
                        }
                    }
                    if (hyInfo != null) {
                        if (hyInfo.mport.isNotBlank()) ServerInfoRow("Port hopping", hyInfo.mport)
                        if (hyInfo.obfs.isNotBlank()) ServerInfoRow("Obfs", hyInfo.obfs)
                        if (hyInfo.ech.isNotBlank()) ServerInfoRow("ECH", yes)
                        profile.hysteriaCongestion?.let { ServerInfoRow("Congestion", it.uppercase()) }
                    }
                    if (sudokuInfo != null) {
                        ServerInfoRow("AEAD", sudokuInfo.aead)
                        ServerInfoRow("ASCII", sudokuInfo.ascii)
                        ServerInfoRow("HTTPMask", if (sudokuInfo.disableHttpMask) "off" else sudokuInfo.httpMaskMode + (if (sudokuInfo.httpMaskTls) "+TLS" else ""))
                    }
                    if (mieruInfo != null) {
                        ServerInfoRow(if (ru) "Транспорт" else "Transport", mieruInfo.transport)
                        ServerInfoRow("Multiplexing", (profile.mieruMultiplexing ?: mieruInfo.multiplexing).removePrefix("MULTIPLEXING_"))
                        ServerInfoRow("Handshake", if ((profile.mieruHandshakeMode ?: mieruInfo.handshakeMode) == "HANDSHAKE_NO_WAIT") "0-RTT" else "Standard")
                    }
                }
            }
        },
        confirmButton = {
            NativeTextButton(onClick = onDismiss) { Text(if (ru) "Закрыть" else "Close") }
        },
        dismissButton = {
            NativeTextButton(onClick = { onDismiss(); onOpenDetails() }) { Text(if (ru) "Настроить" else "Configure") }
        },
    )
}

@Composable
private fun ServerInfoRow(title: String, value: String) {
    if (value.isBlank()) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.weight(0.42f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
        Text(value, Modifier.weight(0.58f), textAlign = TextAlign.End, style = MaterialTheme.typography.bodyMedium)
    }
}
