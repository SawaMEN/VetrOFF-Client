package app.vetroff.client.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material3.LocalContentColor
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
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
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
import java.util.Locale
import java.util.concurrent.TimeUnit

/** 1:1 visual port of SawaMEN/hiddify-app HomeScreen with VetrOFF AutoBalance, live timer, and traffic chart. */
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
    var serverInfoProfile by remember { mutableStateOf<Profile?>(null) }

    Column(
        Modifier
            .fillMaxSize()
            .drawWithCache {
                val glow = Brush.radialGradient(
                    listOf(homeAccent.copy(alpha = 0.12f), Color.Transparent),
                    center = Offset(size.width * 0.5f, size.height * 0.34f),
                    radius = size.width * 0.85f,
                )
                onDrawBehind { drawRect(glow) }
            }
    ) {
        // Exact Top Header Bar (hiddify-app NativeApp.kt:1003-1029)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painterResource(R.drawable.vetroff_app_logo),
                contentDescription = null,
                modifier = Modifier.size(28.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "VetrOFF Client",
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(4.dp))
            Text(
                state.versionName,
                modifier = Modifier
                    .widthIn(max = 80.dp)
                    .heightIn(min = 48.dp)
                    .clickable(enabled = updateAvailable, onClick = onOpenAbout)
                    .wrapContentHeight(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (updateAvailable) {
                    if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color(0xFFF2B84B) else Color(0xFF946C00)
                } else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            IconButton(onClick = onOpenDiagnostics) {
                Icon(painterResource(R.drawable.home_health), contentDescription = if (ru) "Диагностика соединения" else "Diagnostics")
            }
            FilledTonalIconButton(onClick = onOpenAddProfile, enabled = state.editable) {
                Icon(painterResource(R.drawable.home_add), contentDescription = if (ru) "Добавить" else "Add")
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
                    Modifier.size(72.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(24.dp))
                Text(
                    if (ru) "Добавьте профиль или подписку, чтобы начать работу"
                    else "Add a profile or subscription to get started",
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                NativeButton(onClick = onOpenAddProfile, enabled = state.editable) {
                    Icon(painterResource(R.drawable.home_add), null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (ru) "Добавить" else "Add")
                }
                Spacer(Modifier.height(8.dp))
                ServiceCheckLink(ru, onOpenDiagnostics)
            }
            return@Column
        }

        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                // Active Profile Tile (exact hiddify-app padding & NativeProfileTile layout)
                if (selected != null) {
                    Box(Modifier.fillMaxWidth().padding(start = 20.dp, top = 12.dp, end = 20.dp)) {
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
                }

                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 20.dp),
                ) {
                    // Big Circular Connection Button + Delay + Diagnostics Link
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ConnectionButtonCard(
                            state = state,
                            ru = ru,
                            onToggle = actions::toggleConnection,
                            onOpenChain = onOpenChain,
                        )

                        Spacer(Modifier.height(12.dp))

                        if (selected != null && (!state.automatic || state.status == ConnectionStatus.READY)) {
                            val probe = state.probeResults[selected]
                            HomeActiveProxyDelay(
                                probe = probe,
                                connected = state.status == ConnectionStatus.READY,
                                ru = ru,
                                onTest = { actions.testServer(selected) },
                            )
                        }

                        if (state.status == ConnectionStatus.FAILED) {
                            NativeTextButton(onClick = onOpenDiagnostics) {
                                Text(if (ru) "Открыть диагностику ошибки" else "Open error diagnostics")
                            }
                        } else {
                            ServiceCheckLink(ru, onOpenDiagnostics)
                        }

                        if (state.status == ConnectionStatus.READY && !state.notificationsEnabled) {
                            NativeTextButton(onClick = actions::openNotificationSettings) {
                                Text(if (ru) "Включить уведомления VPN" else "Enable VPN notifications")
                            }
                        }
                    }

                    if (state.status == ConnectionStatus.READY) {
                        ConnectionLink(state, ru, onOpenConnection)
                        Spacer(Modifier.height(12.dp))
                    }

                    // Active Server Footer Card (exact hiddify-app NativeActiveProxyFooter)
                    if (selected != null) {
                        val selectedProbe = state.probeResults[selected]
                        HomeActiveServerFooter(
                            profile = selected,
                            automatic = state.automatic,
                            connected = state.status == ConnectionStatus.READY,
                            probing = selectedProbe == ServerProbeResult.Running &&
                                (!state.automatic || state.status == ConnectionStatus.READY),
                            haptics = state.haptics,
                            chainSummary = state.chainSummary.takeIf { state.status == ConnectionStatus.READY },
                            ru = ru,
                            onOpenServers = onOpenServersSheet,
                            onInspectServer = {
                                if (state.automatic && state.status != ConnectionStatus.READY) {
                                    onOpenServersSheet()
                                } else {
                                    serverInfoProfile = selected
                                    if (selectedProbe == null) actions.testServer(selected)
                                }
                            },
                            onTest = {
                                if (state.automatic && state.status != ConnectionStatus.READY) onOpenServersSheet()
                                else actions.testServer(selected)
                            },
                        )
                        Spacer(Modifier.height(12.dp))
                    }

                    // Traffic Stats Card (exact hiddify-app ConnectionStatsCard + live TrafficChart)
                    HomeStatsCard(state = state, ru = ru)

                    Spacer(Modifier.height(16.dp))

                    // Exact Quick Settings Trigger Card (hiddify-app NativeApp.kt:1176-1182)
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
                }
            }
        }
    }

    serverInfoProfile?.let { inspected ->
        ServerInfoDialog(
            profile = inspected,
            selected = state.isSelected(inspected),
            probe = state.probeResults[inspected],
            ru = ru,
            onOpenDetails = { onOpenProfileDetails(inspected) },
            onDismiss = { serverInfoProfile = null },
        )
    }
}

/** Exact port of hiddify-app's NativeActiveProxyDelay. */
@Composable
private fun HomeActiveProxyDelay(
    probe: ServerProbeResult?,
    connected: Boolean,
    ru: Boolean,
    onTest: () -> Unit,
) {
    val busy = probe == ServerProbeResult.Running
    val timeout = probe == ServerProbeResult.Failed
    val delayStyle = MaterialTheme.typography.titleMedium.toSpanStyle().copy(
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = "tnum",
    )
    Row(
        Modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(enabled = !busy, onClick = onTest)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(painterResource(R.drawable.native_wifi_signal), null, Modifier.size(20.dp))
        when (probe) {
            is ServerProbeResult.Success -> {
                Text(
                    buildAnnotatedString {
                        withStyle(delayStyle) { append(probe.millis.toString()) }
                        append(if (ru) " мс" else " ms")
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = LocalContentColor.current,
                )
            }
            ServerProbeResult.Failed -> {
                Text(
                    if (ru) "Таймаут" else "Timeout",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            ServerProbeResult.Running -> {
                Box(
                    Modifier
                        .width(44.dp)
                        .height(14.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                )
            }
            null -> {
                Text(
                    if (connected) (if (ru) "Проверка…" else "Testing…")
                    else (if (ru) "Проверить задержку" else "Test delay"),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (timeout) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Exact port of hiddify-app's main NativeProfileTile on HomeScreen. */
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
    val tileColor = lerp(scheme.surfaceContainerLow, scheme.primaryContainer, 0.45f)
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
                .heightIn(min = 56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (subscription != null) {
                IconButton(onClick = onRefresh, enabled = !busy) {
                    NativeRefreshMotionIcon(if (busy) RefreshPhase.UPDATING else null)
                }
            }
            Column(
                Modifier
                    .weight(1f)
                    .clickable(role = Role.Button, onClick = onClick)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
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
                } else if (automatic) {
                    Text(
                        if (ru) "Автовыбор" else "Automatic",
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
        stopping -> if (ru) "Отключение…" else "Disconnecting…"
        ready -> if (ru) "Отключиться" else "Disconnect"
        else -> if (ru) "Подключиться" else "Connect"
    }
    val statusLabel = when {
        starting -> if (ru) "Подключение…" else "Connecting…"
        stopping -> if (ru) "Отключение…" else "Disconnecting…"
        ready -> if (ru) "Подключено" else "Connected"
        failed -> if (ru) "Не удалось подключиться" else "Connection failed"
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
        val buttonSize = minOf((176 * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)).dp, maxWidth - 48.dp)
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
                        disabledContainerColor = stateColor,
                        disabledContentColor = contentColor,
                    ),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp, pressedElevation = 1.dp),
                    contentPadding = PaddingValues(20.dp),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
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
                        NativeChainMotionIcon(
                            extraSecurity = true,
                            active = ready && !failed,
                            profileMode = true,
                        )
                    }
                }
            }
            if (ready && !transitioning) {
                ConnectionTitle(
                    statusLabel,
                    state.connectedSinceElapsed,
                    Modifier.heightIn(min = 28.dp),
                    MaterialTheme.typography.bodyMedium.copy(textAlign = TextAlign.Center),
                    scheme.onSurfaceVariant,
                )
            } else {
                NativeAnimatedText(text = statusLabel, label = "statusLabel") { shown ->
                    Text(
                        shown,
                        Modifier.heightIn(min = 28.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (failed) scheme.error else scheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/** Exact port of hiddify-app's NativeActiveProxyFooter (tints only while actively probing). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeActiveServerFooter(
    profile: Profile,
    automatic: Boolean,
    connected: Boolean,
    probing: Boolean,
    haptics: Boolean,
    chainSummary: String?,
    ru: Boolean,
    onOpenServers: () -> Unit,
    onInspectServer: () -> Unit,
    onTest: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val view = LocalView.current
    val region = remember(profile.name) { ServerRegionDetector.detect(profile.name) }
    val endpoint = remember(profile) { ProfileForm.endpointSummary(profile) }
    val motion = LocalVetroffMotionEnabled.current
    val cardColor by animateColorAsState(
        if (probing) lerp(colors.surfaceContainerLow, colors.primaryContainer, 0.25f) else colors.surfaceContainerLow,
        animationSpec = tween(if (motion) 220 else 0),
        label = "ActiveProxySurface",
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = cardColor,
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f)),
        shadowElevation = 2.dp,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .combinedClickable(
                    role = Role.Button,
                    onClick = onOpenServers,
                    onLongClick = {
                        if (haptics) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        onTest()
                    },
                )
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onInspectServer),
                contentAlignment = Alignment.Center,
            ) {
                if (automatic && !connected) {
                    Surface(Modifier.size(44.dp), shape = CircleShape, color = colors.primary.copy(alpha = 0.12f)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.privacy_auto), null, Modifier.size(22.dp), tint = colors.primary)
                        }
                    }
                } else {
                    NativeOutboundCountryBadge(
                        countryCode = region?.code.orEmpty(),
                        size = 44.dp,
                        organization = profile.name,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (automatic && !connected) (if (ru) "Автовыбор" else "Automatic")
                    else chainSummary ?: profile.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (automatic && !connected) {
                    Text(
                        if (ru) "Сервер с наименьшей задержкой" else "Lowest latency server",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                    )
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            if (automatic) "${profile.protocol.label} · ${if (ru) "Авто" else "Auto"}"
                            else profile.protocol.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onSurfaceVariant,
                        )
                        val masked = remember(endpoint) { endpoint?.let(::obscureEndpoint) }
                        if (!masked.isNullOrBlank()) {
                            Text(
                                masked,
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr),
                                color = colors.onSurfaceVariant,
                                textAlign = TextAlign.End,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            Icon(
                painterResource(R.drawable.native_chevron),
                null,
                Modifier.padding(start = 8.dp).size(24.dp),
                tint = colors.onSurfaceVariant,
            )
        }
    }
}

private fun splitTrafficAmount(bytes: Long, ru: Boolean): Pair<String, String> {
    var current = bytes.toDouble().coerceAtLeast(0.0)
    val units = if (ru) listOf("Б", "КБ", "МБ", "ГБ", "ТБ") else listOf("B", "KB", "MB", "GB", "TB")
    var idx = 0
    while (current >= 1024.0 && idx < units.lastIndex) {
        current /= 1024.0
        idx++
    }
    val value = if (idx == 0) bytes.toString() else String.format(Locale.getDefault(), "%.1f", current)
    return value to units[idx]
}

/** Exact port of hiddify-app's ConnectionStatsCard with 4-line TrafficMetric + live TrafficChart. */
@Composable
private fun HomeStatsCard(state: VetroffUiState, ru: Boolean) {
    val sample = state.traffic.takeIf { state.status == ConnectionStatus.READY }
    NativeSurface(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (state.rateHistory.size >= 2) TrafficChart(state.rateHistory, ru)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val stacked = maxWidth < (280 * LocalDensity.current.fontScale).dp
                if (stacked) {
                    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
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
    val rateAmount = rate?.let { splitTrafficAmount(it, ru) }
    val sessionAmount = total?.let { splitTrafficAmount(it, ru) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(painterResource(icon), null, Modifier.size(20.dp), tint = scheme.primary)
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }
        Text(
            rateAmount?.first ?: "—",
            style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
        Text(
            if (rateAmount != null) (if (ru) "${rateAmount.second}/с" else "${rateAmount.second}/s")
            else (if (ru) "Ожидание данных" else "Waiting for data"),
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
        )
        if (sessionAmount != null) {
            Text(
                (if (ru) "За сессию: " else "Session: ") + "${sessionAmount.first} ${sessionAmount.second}",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}
