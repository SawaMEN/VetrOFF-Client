package app.vetroff.client.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import app.vetroff.client.core.ConnectionStatus
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin

private fun trafficIntensity(bytesPerSecond: Long): Float {
    if (bytesPerSecond <= 0L) return 0f
    // Logarithmic mapping from ~1 KB/s to ~20 MB/s matching hiddify-app's visual energy curve.
    return ((ln(bytesPerSecond.toDouble() / 1024.0 + 1.0)) / ln(20480.0)).toFloat().coerceIn(0.12f, 1f)
}

/** Exact port of hiddify-app's NativeConnectionMotionLayer adapted for ConnectionStatus. */
@Composable
internal fun ConnectionMotionLayer(
    status: ConnectionStatus,
    launching: Boolean,
    downBytesPerSecond: Long,
    upBytesPerSecond: Long,
    modifier: Modifier = Modifier,
) {
    val motion = LocalVetroffMotionEnabled.current
    val failed = status == ConnectionStatus.FAILED
    val pending = launching || status == ConnectionStatus.STARTING || status == ConnectionStatus.STOPPING
    val connected = status == ConnectionStatus.READY && !pending
    val download = if (connected && motion) trafficIntensity(downBytesPerSecond) else 0f
    val upload = if (connected && motion) trafficIntensity(upBytesPerSecond) else 0f
    val down = animateFloatAsState(download, tween(if (motion) 900 else 0), label = "downloadLight")
    val up = animateFloatAsState(upload, tween(if (motion) 900 else 0), label = "uploadLight")
    val traffic = download > 0f || upload > 0f
    var fading by remember { mutableStateOf(false) }
    LaunchedEffect(traffic, connected, motion) {
        fading = connected && motion
        if (!traffic && fading) {
            delay(900)
            fading = false
        }
    }
    val running = motion && (pending || (connected && (traffic || fading)))
    val phase: State<Float> = if (running) {
        val clock = rememberInfiniteTransition(label = "connectionOrbit")
        clock.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(if (pending) 2000 else 6200, easing = LinearEasing)),
            label = "connectionPhase",
        )
    } else rememberUpdatedState(0f)

    val alert = remember { Animatable(0f) }
    LaunchedEffect(failed, motion) {
        if (failed && motion) {
            alert.snapTo(1f)
            alert.animateTo(0f, tween(900, easing = FastOutSlowInEasing))
        } else alert.snapTo(0f)
    }

    val colors = MaterialTheme.colorScheme
    Canvas(modifier.fillMaxSize()) {
        if (!motion) return@Canvas
        val center = Offset(size.width / 2f, size.height / 2f)
        val diameter = size.minDimension
        val rim = diameter * 0.425f
        val turn = phase.value
        fun arc(color: Color, start: Float, sweep: Float, width: Float, radius: Float = rim) {
            drawArc(
                color = color,
                startAngle = start,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2f, radius * 2f),
                style = Stroke(width, cap = StrokeCap.Round),
            )
        }
        if (failed) {
            val tint = colors.error.copy(alpha = 0.45f + 0.3f * alert.value)
            arc(tint, 20f, 50f, diameter * 0.012f)
            arc(tint, 110f, 50f, diameter * 0.012f)
        } else if (pending) {
            val direction = if (status == ConnectionStatus.STOPPING) -1f else 1f
            val sweep = 64f + 34f * (0.5f + 0.5f * sin(turn * 2f * PI).toFloat())
            for (trail in 5 downTo 0) {
                arc(
                    color = colors.primary.copy(alpha = 0.10f + (5 - trail) * 0.10f),
                    start = direction * (turn * 360f - trail * 9f) - 90f,
                    sweep = direction * sweep,
                    width = diameter * 0.012f,
                )
            }
        } else if (connected) {
            for (channel in 0..1) {
                val energy = if (channel == 0) down.value else up.value
                if (energy < 0.001f) continue
                val tint = if (channel == 0) Color(0xFFFFB44D) else Color(0xFF4EA7FF)
                val direction = if (channel == 0) 1f else -1f
                val start = turn * 360f * direction + channel * 180f - 90f
                val radius = rim + diameter * channel * 0.017f
                for (trail in 5 downTo 0) {
                    arc(
                        color = tint.copy(alpha = energy * (0.035f + (5 - trail) * 0.026f)),
                        start = start - direction * trail * 9f,
                        sweep = direction * (32f + energy * 66f),
                        width = diameter * (0.006f + energy * 0.004f),
                        radius = radius,
                    )
                }
                for (index in 0 until 18) {
                    val angle = 2.0 * PI * (index / 18.0 + turn * direction) + channel * PI
                    val wave = 0.5f + 0.5f * sin(index * 0.85 + turn * 2.0 * PI).toFloat()
                    val length = diameter * (0.008f + 0.028f * energy * wave)
                    val startPoint = Offset(
                        center.x + cos(angle).toFloat() * radius,
                        center.y + sin(angle).toFloat() * radius,
                    )
                    val endPoint = Offset(
                        center.x + cos(angle).toFloat() * (radius + length),
                        center.y + sin(angle).toFloat() * (radius + length),
                    )
                    drawLine(
                        color = tint.copy(alpha = energy * (0.16f + 0.40f * wave)),
                        start = startPoint,
                        end = endPoint,
                        strokeWidth = diameter * 0.005f,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
    }
}
