package app.vetroff.client.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import app.vetroff.client.AppLocale
import app.vetroff.client.AppUpdates
import app.vetroff.client.R
import app.vetroff.client.core.ConnectionStatus
import app.vetroff.client.core.Profile
import app.vetroff.client.core.ProfileForm
import app.vetroff.client.core.ServerProbeResult
import app.vetroff.client.core.ServerRegionDetector
import app.vetroff.client.core.Subscription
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
    onOpenConnection: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenChain: () -> Unit,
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
                ServiceCheckLink(ru, onOpenDiagnostics)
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
                    HomeProfileTile(
                        profile = selected,
                        automatic = state.automatic,
                        subscription = activeSubscription,
                        busy = activeSubscription?.id in state.refreshingSubscriptions,
                        ru = ru,
                        onClick = onOpenProfilesSheet,
                        onRefresh = { activeSubscription?.let(actions::refreshSubscription) },
                    )
                }

                Spacer(Modifier.height(18.dp))

                // Big Circular Connection Button + ConnectionMotionLayer
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ConnectionButtonCard(
                        state = state,
                        ru = ru,
                        onToggle = actions::toggleConnection,
                        onOpenChain = onOpenChain,
                    )

                    Spacer(Modifier.height(10.dp))

                    // Inline Active Delay row (tap to ping)
                    if (selected != null && (!state.automatic || state.status == ConnectionStatus.READY)) {
                        val probe = state.probeResults[selected]
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(enabled = probe != ServerProbeResult.Running) { actions.testServer(selected) }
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
                            val (delayText, delayColor) = when (probe) {
                                is ServerProbeResult.Success -> (if (ru) "HTTPS · ${probe.millis} мс" else "HTTPS · ${probe.millis} ms") to when {
                                    probe.millis < 150 -> Color(0xFF4CAF50)
                                    probe.millis < 400 -> Color(0xFFF2B84B)
                                    else -> MaterialTheme.colorScheme.error
                                }
                                ServerProbeResult.Running -> (if (ru) "Проверка…" else "Testing…") to MaterialTheme.colorScheme.primary
                                ServerProbeResult.Failed -> (if (ru) "Сбой проверки" else "Test failed") to MaterialTheme.colorScheme.error
                                null -> when {
                                    state.status == ConnectionStatus.READY -> if (ru) "Проверка…" else "Testing…"
                                    else -> if (ru) "Проверить пинг · HTTPS" else "Test delay · HTTPS"
                                } to MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Text(
                                delayText,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = delayColor,
                            )
                        }
                    }

                    if (state.status == ConnectionStatus.FAILED) {
                        NativeTextButton(onClick = onOpenDiagnostics) {
                            Text(if (ru) "Открыть диагностику ошибки" else "Open error diagnostics")
                        }
                    } else ServiceCheckLink(ru, onOpenDiagnostics)
                }

                if (state.status == ConnectionStatus.READY) {
                    if (!state.notificationsEnabled) {
                        NativeTextButton(onClick = actions::openNotificationSettings) {
                            Text(if (ru) "Включить уведомления VPN" else "Enable VPN notifications")
                        }
                    }
                    ConnectionLink(state, ru, onOpenConnection)
                    Spacer(Modifier.height(12.dp))
                }

                // Active Server Footer Card (matches hiddify-app NativeActiveProxyFooter)
                if (selected != null) {
                    HomeActiveServerFooter(
                        profile = selected,
                        automatic = state.automatic,
                        connected = state.status == ConnectionStatus.READY,
                        probing = state.probeResults[selected] == ServerProbeResult.Running &&
                            (!state.automatic || state.status == ConnectionStatus.READY),
                        chainSummary = state.chainSummary.takeIf { state.status == ConnectionStatus.READY },
                        ru = ru,
                        onOpenServers = onOpenServersSheet,
                        onPing = {
                            if (state.automatic && state.status != ConnectionStatus.READY) onOpenServersSheet()
                            else actions.testServer(selected)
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
}

@Composable
private fun HomeProfileTile(
    profile: Profile,
    automatic: Boolean,
    subscription: Subscription?,
    busy: Boolean,
    ru: Boolean,
    onClick: () -> Unit,
    onRefresh: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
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
                    Icon(
                        painterResource(R.drawable.native_refresh),
                        contentDescription = if (ru) "Обновить подписку" else "Refresh subscription",
                        tint = scheme.primary,
                    )
                }
            }
            Column(
                Modifier
                    .weight(1f)
                    .clickable(role = Role.Button, onClick = onClick)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        subscription?.name ?: if (automatic) (if (ru) "Локальные профили" else "Local profiles") else profile.name,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(painterResource(R.drawable.native_drop_down), null)
                }
                val usage = subscription?.usage
                val totalBytes = usage?.totalBytes
                if (usage != null && totalBytes != null && totalBytes > 0L) {
                    val consumed = ((usage.uploadBytes ?: 0L) + (usage.downloadBytes ?: 0L)).coerceAtLeast(0L)
                    val ratio = (consumed.toDouble() / totalBytes.toDouble()).coerceIn(0.0, 1.0).toFloat()
                    val fmt = remember { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 } }
                    val usedGb = fmt.format(consumed / 1_073_741_824.0)
                    val totalGb = fmt.format(totalBytes / 1_073_741_824.0)
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { ratio },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(16.dp)),
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("$usedGb / $totalGb GB", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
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
                        if (automatic) (if (ru) "Автовыбор" else "Automatic")
                        else if (subscription != null) "${profile.name} · ${profile.protocol.label}"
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
private fun ServiceCheckLink(ru: Boolean, onClick: () -> Unit) {
    NativeTextButton(onClick = onClick) {
        Icon(painterResource(R.drawable.home_health), null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(if (ru) "Проверка сервисов и сети" else "Service and network checks")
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
    onOpenChain: () -> Unit,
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
        ready -> if (ru) "Подключено" else "Connected"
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
    val canClick = !stopping && (ready || starting || (!state.readingDocument && state.profiles.selected != null))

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
                        onClick = onOpenChain,
                        modifier = Modifier.align(Alignment.TopStart),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = scheme.primaryContainer,
                            modifier = Modifier.size(36.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    painterResource(R.drawable.settings_webhook),
                                    contentDescription = "Chain",
                                    modifier = Modifier.size(18.dp),
                                    tint = scheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }
            }
            if (ready && !transitioning) {
                ConnectionTitle(
                    statusLabel, state.connectedSinceElapsed, Modifier.heightIn(min = 24.dp),
                    MaterialTheme.typography.bodyMedium.copy(textAlign = TextAlign.Center), scheme.onSurfaceVariant,
                )
            } else NativeAnimatedText(text = statusLabel, label = "statusLabel") { shown ->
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

@Composable
private fun HomeActiveServerFooter(
    profile: Profile,
    automatic: Boolean,
    connected: Boolean,
    probing: Boolean,
    chainSummary: String?,
    ru: Boolean,
    onOpenServers: () -> Unit,
    onPing: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val region = remember(profile.name) { ServerRegionDetector.detect(profile.name) }
    val endpoint = remember(profile) { ProfileForm.endpointSummary(profile) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainerLow,
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f)),
        shadowElevation = 2.dp,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onOpenServers)
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier
                    .size(46.dp)
                    .clickable(enabled = !probing, onClick = onPing),
                shape = CircleShape,
                color = colors.primary.copy(alpha = 0.13f),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (automatic) Icon(painterResource(R.drawable.privacy_auto), null, tint = colors.primary)
                    else Text(
                        region?.flag?.takeIf { it.isNotEmpty() } ?: profile.protocol.label.take(2).uppercase(),
                        style = if (region != null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.labelLarge,
                        color = colors.primary,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    if (automatic) (if (ru) "Автовыбор" else "Automatic") else chainSummary ?: profile.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (automatic && !connected) {
                    Text(if (ru) "Сервер с наименьшей задержкой" else "Lowest latency server",
                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(shape = RoundedCornerShape(10.dp), color = colors.primary.copy(alpha = 0.12f)) {
                        Text(
                            profile.protocol.label,
                            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.primary,
                        )
                    }
                    Text(
                        if (automatic) chainSummary ?: profile.name
                        else endpoint ?: (if (ru) "Нажмите для выбора сервера" else "Tap to choose server"),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Icon(
                painterResource(R.drawable.settings_chevron),
                null,
                Modifier.padding(start = 8.dp).size(22.dp),
                tint = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HomeStatsCard(state: VetroffUiState, ru: Boolean) {
    val sample = state.traffic.takeIf { state.status == ConnectionStatus.READY }
    NativeSurface(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.rateHistory.size >= 2) TrafficChart(state.rateHistory, ru)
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
            Icon(painterResource(icon), null, Modifier.size(18.dp),
                tint = if (icon == R.drawable.native_arrow_down) scheme.primary else scheme.tertiary)
            Text(label, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }
        Text(
            rate?.let { formatBytes(it, ru) } ?: "—",
            style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
        Text(
            if (rate != null) (if (ru) "в секунду" else "per sec")
            else (if (ru) "Ожидание трафика" else "Waiting for traffic"),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
        if (total != null) {
            Text(
                (if (ru) "За сеанс: " else "Session: ") + formatBytes(total, ru),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}
