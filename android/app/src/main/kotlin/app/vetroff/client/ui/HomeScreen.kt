package app.vetroff.client.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.vetroff.client.ActiveInternetResult
import app.vetroff.client.AppLocale
import app.vetroff.client.AppUpdates
import app.vetroff.client.R
import app.vetroff.client.core.ConnectionStatus
import app.vetroff.client.core.Profile
import app.vetroff.client.core.ProfileForm
import app.vetroff.client.core.ServerProbeResult
import app.vetroff.client.core.ServerRegionDetector
import app.vetroff.client.core.Subscription
import app.vetroff.client.core.fastestServer
import java.text.NumberFormat
import java.util.concurrent.TimeUnit

@Composable
internal fun HomeScreen(
    state: VetroffUiState,
    actions: VetroffActions,
    onOpenAddProfile: () -> Unit,
    onOpenProfilesSheet: () -> Unit,
    onOpenServersSheet: () -> Unit,
    onOpenQuickSettings: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenChain: () -> Unit,
    onOpenProfileDetails: (Profile) -> Unit,
) {
    val context = LocalContext.current
    val ru = AppLocale.isRussian(context)
    val selected = state.activeOrSelectedProfile
    val activeSubscription = selected?.subscription?.takeIf { it.isNotEmpty() }?.let { subId ->
        state.profiles.subscriptions.firstOrNull { it.id == subId }
    }
    val updateAvailable = state.updateResult is AppUpdates.Result.Available
    val homeAccent by animateColorAsState(
        connectionAccent(state.status, state.launching),
        animationSpec = tween(if (LocalVetroffMotionEnabled.current) 300 else 0),
        label = "homeGlow",
    )

    var healthSheetOpen by remember { mutableStateOf(false) }
    var serverInfoProfile by remember { mutableStateOf<Profile?>(null) }

    val selectedProbe = selected?.let { state.probeResults[it] }
    val fastestOther = remember(selected, state.profiles.entries, state.probeResults) {
        if (selected == null || state.profiles.entries.size < 2) null
        else {
            val best = fastestServer(state.profiles.entries, state.probeResults)
            val bestProbe = best?.let { state.probeResults[it] } as? ServerProbeResult.Success
            if (best == null || best.id == selected.id || bestProbe == null) null
            else when (selectedProbe) {
                ServerProbeResult.Failed -> best
                is ServerProbeResult.Success -> if (bestProbe.millis + 50L < selectedProbe.millis) best else null
                else -> best
            }
        }
    }

    val showPathWarning = state.status == ConnectionStatus.FAILED ||
        (state.status == ConnectionStatus.READY && (
            selectedProbe == ServerProbeResult.Failed ||
                state.internetResult == ActiveInternetResult.Failed
            ))

    Column(
        Modifier
            .fillMaxSize()
            .drawWithCache {
                val glow = Brush.radialGradient(
                    listOf(homeAccent.copy(alpha = 0.13f), Color.Transparent),
                    center = Offset(size.width * 0.5f, size.height * 0.34f),
                    radius = size.width * 0.85f,
                )
                onDrawBehind { drawRect(glow) }
            }
    ) {
        // Top Header Bar (matches hiddify-app HomeScreen header 1:1)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painterResource(R.drawable.vetroff_app_logo),
                contentDescription = null,
                modifier = Modifier.size(28.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                "VetrOFF Client",
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                state.versionName,
                modifier = Modifier
                    .widthIn(max = 80.dp)
                    .heightIn(min = 44.dp)
                    .clickable(enabled = updateAvailable, onClick = onOpenAbout)
                    .wrapContentHeight()
                    .padding(horizontal = 6.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (updateAvailable) {
                    if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color(0xFFF2B84B) else Color(0xFF946C00)
                } else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            IconButton(onClick = onOpenDiagnostics) {
                Icon(painterResource(R.drawable.home_health), contentDescription = if (ru) "Диагностика" else "Diagnostics")
            }
            FilledTonalIconButton(onClick = onOpenAddProfile, enabled = state.editable) {
                Icon(painterResource(R.drawable.home_add), contentDescription = if (ru) "Добавить профиль" else "Add profile")
            }
        }

        if (state.profiles.entries.isEmpty() && !state.status.isActive) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    painterResource(R.drawable.home_add_moderator),
                    null,
                    Modifier.size(76.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(22.dp))
                Text(
                    if (ru) "Добавьте профиль или подписку, чтобы подключиться"
                    else "Add a profile or subscription to connect",
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "VetroffProxy · NaiveProxy · Sudoku · Hysteria2 · Mieru",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(22.dp))
                NativeButton(onClick = onOpenAddProfile, enabled = state.editable) {
                    Icon(painterResource(R.drawable.home_add), null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (ru) "Добавить профиль" else "Add profile")
                }
            }
            return@Column
        }

        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                // Active Profile Card (matches hiddify-app NativeProfileTile)
                if (selected != null) {
                    val subRefreshPhase = if (activeSubscription != null &&
                        (state.refreshTargetId == activeSubscription.id || state.refreshTargetId == "__all__")
                    ) state.refreshPhase else null
                    HomeProfileTile(
                        profile = selected,
                        subscription = activeSubscription,
                        refreshPhase = subRefreshPhase,
                        busy = state.loadingSubscription,
                        ru = ru,
                        onClick = onOpenProfilesSheet,
                        onRefresh = { activeSubscription?.let(actions::refreshSubscription) },
                    )
                }

                Spacer(Modifier.height(16.dp))

                // Big Circular Connection Button + ConnectionMotionLayer + Chain Badge
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ConnectionButtonCard(
                        state = state,
                        ru = ru,
                        onToggle = actions::toggleConnection,
                        onOpenHealth = { healthSheetOpen = true },
                    )

                    Spacer(Modifier.height(8.dp))

                    // Inline Active Delay row (matches hiddify-app NativeActiveProxyDelay)
                    if (selected != null) {
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(enabled = !state.probing) { actions.testServer(selected) }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                painterResource(R.drawable.native_wifi_signal),
                                null,
                                Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            val (delayText, delayColor) = when (selectedProbe) {
                                is ServerProbeResult.Success -> "${selectedProbe.millis} ms" to when {
                                    selectedProbe.millis < 150 -> Color(0xFF4CAF50)
                                    selectedProbe.millis < 400 -> Color(0xFFF2B84B)
                                    else -> MaterialTheme.colorScheme.error
                                }
                                ServerProbeResult.Running -> (if (ru) "Проверка…" else "Testing…") to MaterialTheme.colorScheme.primary
                                ServerProbeResult.Failed -> (if (ru) "Таймаут" else "Timeout") to MaterialTheme.colorScheme.error
                                null -> (if (ru) "Проверить задержку" else "Test delay") to MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Text(
                                delayText,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = delayColor,
                            )
                        }
                    }

                    // Switch to fastest suggestion pill (matches hiddify-app)
                    AnimatedVisibility(
                        visible = fastestOther != null && !state.probing,
                        enter = fadeIn(tween(180)) + expandVertically(),
                        exit = fadeOut(tween(120)) + shrinkVertically(),
                    ) {
                        fastestOther?.let { faster ->
                            val fasterMs = (state.probeResults[faster] as? ServerProbeResult.Success)?.millis
                            NativeOutlinedButton(
                                onClick = { actions.selectProfile(faster) },
                                modifier = Modifier.padding(top = 2.dp, bottom = 4.dp),
                            ) {
                                Icon(painterResource(R.drawable.native_flash), null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (ru) "Быстрее: ${faster.name}${fasterMs?.let { " ($it ms)" }.orEmpty()}"
                                    else "Switch to fastest: ${faster.name}${fasterMs?.let { " ($it ms)" }.orEmpty()}",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    // Health Status Button → opens live 4-stage ConnectionHealthSheet
                    NativeTextButton(onClick = { healthSheetOpen = true }) {
                        val healthText = when {
                            state.status == ConnectionStatus.READY && state.lanActive ->
                                if (ru) "Туннель активен · LAN :${state.lanConfig.port}"
                                else "Tunnel active · LAN :${state.lanConfig.port}"
                            state.status == ConnectionStatus.READY && state.internetResult is ActiveInternetResult.Success ->
                                if (ru) "Интернет работает · ${state.internetResult.millis} ms"
                                else "Internet reachable · ${state.internetResult.millis} ms"
                            state.status == ConnectionStatus.READY ->
                                if (ru) "Путь подключения" else "Connection path"
                            state.status == ConnectionStatus.FAILED ->
                                if (ru) "Диагностика ошибки подключения" else "Diagnose connection failure"
                            else ->
                                if (ru) "Путь подключения и диагностика" else "Connection path & diagnostics"
                        }
                        Text(healthText, textAlign = TextAlign.Center)
                    }
                }

                // Path Warning Banner (matches hiddify-app errorContainer warning card)
                AnimatedVisibility(
                    visible = showPathWarning,
                    enter = fadeIn(tween(200)) + expandVertically(),
                    exit = fadeOut(tween(140)) + shrinkVertically(),
                ) {
                    val scheme = MaterialTheme.colorScheme
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        shape = MaterialTheme.shapes.large,
                        color = scheme.errorContainer,
                        contentColor = scheme.onErrorContainer,
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { healthSheetOpen = true }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(painterResource(R.drawable.native_warning), null, Modifier.size(22.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    when {
                                        state.status == ConnectionStatus.FAILED ->
                                            if (ru) "Не удалось запустить туннель" else "Tunnel failed to start"
                                        state.internetResult == ActiveInternetResult.Failed ->
                                            if (ru) "Трафик через туннель не проходит" else "No internet through tunnel"
                                        else ->
                                            if (ru) "Выбранный сервер не отвечает" else "Selected server timed out"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    if (ru) "Нажмите, чтобы проверить путь или выбрать другой сервер"
                                    else "Tap to inspect path or switch server",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Icon(painterResource(R.drawable.native_chevron), null, Modifier.size(20.dp))
                        }
                    }
                }

                // Active Server Footer Card (exact 1:1 port of hiddify-app NativeActiveProxyFooter)
                if (selected != null) {
                    HomeActiveServerFooter(
                        profile = selected,
                        connected = state.status == ConnectionStatus.READY,
                        probing = state.probing || selectedProbe == ServerProbeResult.Running,
                        haptics = state.haptics,
                        chainSummary = state.chainSummary.takeIf { state.status == ConnectionStatus.READY },
                        ru = ru,
                        onOpenServers = onOpenServersSheet,
                        onInspectServer = {
                            serverInfoProfile = selected
                            if (selectedProbe == null && !state.probing) actions.testServer(selected)
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                }

                // Traffic Stats Card (matches hiddify-app ConnectionStatsCard)
                HomeStatsCard(
                    state = state,
                    ru = ru,
                )

                Spacer(Modifier.height(14.dp))

                // Quick Settings Trigger Card
                NativeSurface(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button, onClick = onOpenQuickSettings)
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(painterResource(R.drawable.home_tune), null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            if (ru) "Быстрые настройки" else "Quick settings",
                            Modifier
                                .weight(1f)
                                .padding(start = 12.dp),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Icon(painterResource(R.drawable.home_arrow_up), null)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (healthSheetOpen) {
        ConnectionHealthSheet(
            state = state,
            ru = ru,
            fastestProfile = fastestOther,
            onDismiss = { healthSheetOpen = false },
            onFullDiagnostics = onOpenDiagnostics,
            onTestSelected = { selected?.let(actions::testServer) },
            onChainSettings = onOpenChain,
            onSwitchToFastest = { fastestOther?.let(actions::selectProfile) },
        )
    }

    serverInfoProfile?.let { inspected ->
        ServerInfoDialog(
            profile = inspected,
            selected = inspected.id == state.profiles.selectedId,
            probe = state.probeResults[inspected],
            ru = ru,
            onOpenDetails = { onOpenProfileDetails(inspected) },
            onDismiss = { serverInfoProfile = null },
        )
    }
}

@Composable
internal fun HomeProfileTile(
    profile: Profile,
    subscription: Subscription?,
    refreshPhase: RefreshPhase?,
    busy: Boolean,
    ru: Boolean,
    onClick: () -> Unit,
    onRefresh: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val motion = LocalVetroffMotionEnabled.current
    val tileColor = lerp(scheme.surfaceContainerLow, scheme.primaryContainer, 0.40f)
    val borderColor = scheme.primary.copy(alpha = 0.45f)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = tileColor,
        contentColor = scheme.onSurface,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 2.dp,
    ) {
        Row(
            Modifier
                .heightIn(min = 64.dp)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (subscription != null) {
                IconButton(onClick = onRefresh, enabled = !busy) {
                    NativeRefreshMotionIcon(phase = refreshPhase)
                }
            }
            Column(
                Modifier
                    .weight(1f)
                    .clickable(enabled = !busy, role = Role.Button, onClick = onClick)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        subscription?.name ?: profile.name,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(painterResource(R.drawable.native_drop_down), null)
                }
                val usage = subscription?.usage
                val totalBytes = usage?.totalBytes
                if (usage != null && totalBytes != null) {
                    val consumed = ((usage.uploadBytes ?: 0L) + (usage.downloadBytes ?: 0L)).coerceAtLeast(0L)
                    val unlimited = totalBytes <= 0L || totalBytes > 1_000_000_000_000_000L
                    val remaining = if (unlimited) 1f else (1.0 - (consumed.toDouble() / totalBytes.toDouble())).coerceIn(0.0, 1.0).toFloat()
                    val animatedProgress by animateFloatAsState(
                        targetValue = remaining,
                        animationSpec = tween(if (motion) 420 else 0),
                        label = "subUsageBar",
                    )
                    val fmt = remember { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 } }
                    val usedGb = fmt.format(consumed / 1_073_741_824.0)
                    val totalGb = if (unlimited) "∞" else fmt.format(totalBytes / 1_073_741_824.0)
                    val barColor = when {
                        unlimited -> scheme.primary
                        remaining <= 0.15f -> scheme.error
                        remaining <= 0.35f -> Color(0xFFF2B84B)
                        else -> scheme.primary
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(16.dp)),
                        color = barColor,
                        trackColor = scheme.surfaceContainerHighest,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        val trafficText = if (!unlimited && consumed >= totalBytes) {
                            if (ru) "Трафик исчерпан" else "No traffic left"
                        } else "$usedGb / $totalGb GiB"
                        Text(
                            trafficText,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (!unlimited && consumed >= totalBytes) scheme.error else scheme.onSurfaceVariant,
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
                } else {
                    Text(
                        if (subscription != null) "${profile.name} · ${profile.protocol.label}"
                        else "${profile.protocol.label} · " + (if (ru) "Локальный профиль" else "Local profile"),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun connectionAccent(status: ConnectionStatus, launching: Boolean): Color = when {
    launching || status == ConnectionStatus.STARTING || status == ConnectionStatus.STOPPING -> Color(0xFFF2B84B)
    status == ConnectionStatus.FAILED -> Color(0xFFD32F2F)
    status == ConnectionStatus.READY -> Color(0xFF4CAF50)
    else -> MaterialTheme.colorScheme.primaryContainer
}

@Composable
private fun ConnectionButtonCard(
    state: VetroffUiState,
    ru: Boolean,
    onToggle: () -> Unit,
    onOpenHealth: () -> Unit,
) {
    val motion = LocalVetroffMotionEnabled.current
    val ready = state.status == ConnectionStatus.READY
    val starting = state.launching || state.status == ConnectionStatus.STARTING
    val stopping = state.status == ConnectionStatus.STOPPING
    val failed = state.status == ConnectionStatus.FAILED
    val transitioning = starting || stopping

    val successRipple = remember { Animatable(1f) }
    var previousStatus by remember { mutableStateOf(state.status) }
    LaunchedEffect(state.status, motion) {
        val celebrate = motion && previousStatus != ConnectionStatus.READY && state.status == ConnectionStatus.READY
        previousStatus = state.status
        if (celebrate) {
            successRipple.snapTo(0f)
            successRipple.animateTo(1f, tween(850, easing = FastOutSlowInEasing))
        } else {
            successRipple.snapTo(1f)
        }
    }

    val actionLabel = when {
        state.alwaysOn && (ready || starting) -> if (ru) "Настройки VPN" else "VPN Settings"
        starting -> if (ru) "Отменить" else "Cancel"
        stopping -> if (ru) "Отключение…" else "Stopping…"
        ready -> if (ru) "Отключить" else "Disconnect"
        else -> if (ru) "Подключить" else "Connect"
    }
    val statusLabel = when {
        starting -> if (ru) "Подключение…" else "Connecting…"
        stopping -> if (ru) "Отключение…" else "Disconnecting…"
        ready -> {
            val up = formatUptime(state.connectedSinceElapsed)
            if (up != null) (if (ru) "Подключено · $up" else "Connected · $up")
            else (if (ru) "Подключено" else "Connected")
        }
        failed -> if (ru) "Ошибка подключения" else "Connection failed"
        else -> if (ru) "Отключено" else "Disconnected"
    }

    val scheme = MaterialTheme.colorScheme
    val animationDuration = if (motion) 300 else 0
    val buttonScale by animateFloatAsState(
        if (motion && transitioning) 0.975f else 1f,
        tween(if (motion) 240 else 0, easing = FastOutSlowInEasing),
        label = "btnScale",
    )
    val stateColor by animateColorAsState(
        connectionAccent(state.status, state.launching),
        animationSpec = tween(animationDuration),
        label = "btnColor",
    )
    val contentColor by animateColorAsState(
        when {
            transitioning -> Color(0xFF302100)
            failed -> Color.White
            ready -> Color(0xFF002105)
            else -> scheme.onPrimaryContainer
        },
        animationSpec = tween(animationDuration),
        label = "btnContentColor",
    )
    val view = LocalView.current
    val canClick = !stopping && (ready || starting || (!state.loadingSubscription && !state.readingDocument && state.profiles.selected != null))

    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val buttonSize = minOf((176 * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)).dp, maxWidth - 48.dp)
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(buttonSize + 44.dp)
                    .drawBehind {
                        val progress = successRipple.value
                        if (motion && progress < 1f) {
                            drawCircle(
                                color = stateColor.copy(alpha = (1f - progress) * 0.54f),
                                radius = buttonSize.toPx() / 2f + (8 + 14 * progress).dp.toPx(),
                                style = Stroke(width = (3f - progress).dp.toPx()),
                            )
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                ConnectionMotionLayer(
                    status = state.status,
                    launching = state.launching,
                    downBytesPerSecond = if (ready) state.traffic?.receivedPerSecond ?: 0L else 0L,
                    upBytesPerSecond = if (ready) state.traffic?.sentPerSecond ?: 0L else 0L,
                )
                Button(
                    onClick = {
                        if (state.haptics) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        onToggle()
                    },
                    enabled = canClick,
                    modifier = Modifier
                        .size(buttonSize)
                        .graphicsLayer {
                            scaleX = buttonScale
                            scaleY = buttonScale
                        },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = stateColor,
                        contentColor = contentColor,
                        disabledContainerColor = stateColor.copy(alpha = 0.7f),
                        disabledContentColor = contentColor.copy(alpha = 0.7f),
                    ),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 6.dp, pressedElevation = 1.dp),
                    contentPadding = PaddingValues(20.dp),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Crossfade(
                            targetState = failed,
                            animationSpec = tween(if (motion) 220 else 0),
                            label = "powerIcon",
                        ) { isError ->
                            Icon(
                                painterResource(if (isError) R.drawable.privacy_error else R.drawable.home_power),
                                null,
                                Modifier.size(48.dp),
                            )
                        }
                        NativeAnimatedText(text = actionLabel, label = "actionLabel") { caption ->
                            Text(
                                caption,
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
                if (state.chain.enabled) {
                    IconButton(
                        onClick = onOpenHealth,
                        modifier = Modifier.align(Alignment.TopStart),
                    ) {
                        NativeChainMotionIcon(
                            extraSecurity = true,
                            active = ready && !state.chainSummary.isNullOrBlank(),
                            profileMode = true,
                        )
                    }
                }
            }
            NativeAnimatedText(text = statusLabel, label = "statusLabel") { shown ->
                Text(
                    shown,
                    Modifier.heightIn(min = 24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (failed) scheme.error else scheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Exact port of hiddify-app's NativeActiveProxyFooter (circle-flag badge, click-to-reveal masked IP/host, protocol pill). */
@Composable
private fun HomeActiveServerFooter(
    profile: Profile,
    connected: Boolean,
    probing: Boolean,
    haptics: Boolean,
    chainSummary: String?,
    ru: Boolean,
    onOpenServers: () -> Unit,
    onInspectServer: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalVetroffMotionEnabled.current
    val view = LocalView.current
    val region = remember(profile.name) { ServerRegionDetector.detect(profile.name) }
    val endpoint = remember(profile) { ProfileForm.endpointSummary(profile) }
    var revealEndpoint by remember(profile.id) { mutableStateOf(false) }

    val cardColor by animateColorAsState(
        if (connected) lerp(colors.surfaceContainerLow, colors.primaryContainer, 0.22f) else colors.surfaceContainerLow,
        tween(if (motion) 260 else 0),
        label = "activeServerCardColor",
    )
    val cardBorder by animateColorAsState(
        if (connected) colors.primary.copy(alpha = 0.42f) else colors.outlineVariant.copy(alpha = 0.45f),
        tween(if (motion) 260 else 0),
        label = "activeServerBorder",
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = cardColor,
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, cardBorder),
        shadowElevation = 2.dp,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onOpenServers)
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onInspectServer)
                    .padding(2.dp),
                contentAlignment = Alignment.Center,
            ) {
                NativeOutboundCountryBadge(
                    countryCode = region?.code.orEmpty(),
                    size = 48.dp,
                    organization = profile.name,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    chainSummary ?: profile.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val displayedEndpoint = if (endpoint != null) {
                        if (revealEndpoint) endpoint else obscureEndpoint(endpoint)
                    } else {
                        if (ru) "Нажмите для выбора сервера" else "Tap to choose server"
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = endpoint != null) {
                                if (haptics) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                revealEndpoint = !revealEndpoint
                            },
                    ) {
                        Crossfade(
                            targetState = displayedEndpoint,
                            animationSpec = tween(if (motion) 180 else 0),
                            label = "obscureHost",
                        ) { shown ->
                            Text(
                                shown,
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Surface(shape = RoundedCornerShape(10.dp), color = colors.primary.copy(alpha = 0.14f)) {
                        Text(
                            profile.protocol.label,
                            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.primary,
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            if (probing) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = colors.primary)
            } else {
                Icon(
                    painterResource(R.drawable.settings_chevron),
                    null,
                    Modifier.size(22.dp),
                    tint = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun HomeStatsCard(state: VetroffUiState, ru: Boolean) {
    val sample = state.traffic.takeIf { state.status == ConnectionStatus.READY }
    NativeSurface(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val stacked = maxWidth < (280 * LocalDensity.current.fontScale).dp
                if (stacked) {
                    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        TrafficMetricBlock(
                            icon = R.drawable.native_arrow_down,
                            label = if (ru) "Загрузка" else "Download",
                            rate = sample?.receivedPerSecond,
                            total = sample?.receivedBytes,
                            ru = ru,
                        )
                        TrafficMetricBlock(
                            icon = R.drawable.native_arrow_up,
                            label = if (ru) "Отдача" else "Upload",
                            rate = sample?.sentPerSecond,
                            total = sample?.sentBytes,
                            ru = ru,
                        )
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        TrafficMetricBlock(
                            icon = R.drawable.native_arrow_down,
                            label = if (ru) "Загрузка" else "Download",
                            rate = sample?.receivedPerSecond,
                            total = sample?.receivedBytes,
                            ru = ru,
                            modifier = Modifier.weight(1f),
                        )
                        TrafficMetricBlock(
                            icon = R.drawable.native_arrow_up,
                            label = if (ru) "Отдача" else "Upload",
                            rate = sample?.sentPerSecond,
                            total = sample?.sentBytes,
                            ru = ru,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            if (state.smartSelection && state.profiles.entries.size > 1) {
                Text(
                    if (ru) "Умный выбор сервера включён" else "Smart server selection enabled",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun TrafficMetricBlock(
    icon: Int,
    label: String,
    rate: Long?,
    total: Long?,
    ru: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(painterResource(icon), null, Modifier.size(18.dp), tint = scheme.primary)
            Text(label, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }
        val split = rate?.let { formatBytesSplit(it, ru) }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                split?.first ?: "—",
                style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
            )
            if (split != null) {
                Text(
                    "${split.second}/${if (ru) "с" else "s"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 3.dp),
                )
            }
        }
        Text(
            if (total != null) (if (ru) "За сеанс: " else "Session: ") + formatBytes(total, ru)
            else if (rate != null) (if (ru) "Активный обмен" else "Active traffic")
            else (if (ru) "Ожидание трафика" else "Waiting for traffic"),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
    }
}
