package app.vetroff.client.ui

import android.os.SystemClock
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** Recompose this text only, on the connection's second boundaries, independently of polling. */
@Composable
internal fun ConnectionTitle(
    title: String,
    since: Long,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleMedium,
    color: Color = Color.Unspecified,
) {
    val owner = LocalLifecycleOwner.current
    fun elapsed() = (SystemClock.elapsedRealtime() - since).coerceAtLeast(0)
    var seconds by remember(since) { mutableLongStateOf(elapsed() / 1000) }
    LaunchedEffect(since, owner) {
        if (since <= 0) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                val ms = elapsed()
                seconds = ms / 1000
                delay(1000 - ms % 1000)
            }
        }
    }
    val text = buildAnnotatedString {
        append(title)
        if (since > 0) {
            append(" · ")
            withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) {
                append(String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60))
            }
        }
    }
    Text(text, modifier, style = style, color = color)
}
