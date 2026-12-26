package app.vetroff.client

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.vetroff.client.core.TrafficSample
import java.util.Locale
import kotlin.math.roundToInt

internal class TrafficPanel(
    context: Context,
    private val accent: Int,
    surface: Int,
    private val text: Int,
    private val muted: Int,
    private val outline: Int,
) : LinearLayout(context) {
    private val ru = AppLocale.isRussian(context)
    private val sessionLine = TextView(context).apply {
        textSize = 12.5f
        setTextColor(muted)
        visibility = View.GONE
    }
    private val download = metric(R.drawable.native_arrow_down, if (ru) "Загрузка" else "Download")
    private val upload = metric(R.drawable.native_arrow_up, if (ru) "Отдача" else "Upload")

    private var lastSample: TrafficSample? = null
    private var lastSessionText: String? = null
    private var bound = false

    init {
        orientation = VERTICAL
        val compact = resources.configuration.screenWidthDp < 300 * resources.configuration.fontScale
        background = GradientDrawable().apply {
            cornerRadius = dp(22).toFloat()
            setColor(surface)
            setStroke(dp(1), outline.withAlpha(0.55f))
        }
        elevation = dp(1).toFloat()
        setPadding(dp(20), dp(16), dp(20), dp(18))
        addView(sessionLine, LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        val grid = LinearLayout(context).apply {
            orientation = if (compact) VERTICAL else HORIZONTAL
            addView(download.column, if (compact) LayoutParams(-1, -2) else LayoutParams(0, -2, 1f))
            addView(View(context), if (compact) LayoutParams(1, dp(16)) else LayoutParams(dp(14), 1))
            addView(upload.column, if (compact) LayoutParams(-1, -2) else LayoutParams(0, -2, 1f))
        }
        addView(grid)
        bind(null)
    }

    fun bind(sample: TrafficSample?, connectedSinceElapsed: Long = 0L, activeLabel: String? = null) {
        val uptimeText = if (connectedSinceElapsed > 0L) {
            val sec = ((SystemClock.elapsedRealtime() - connectedSinceElapsed) / 1000L).coerceAtLeast(0L)
            val h = sec / 3600
            val m = (sec % 3600) / 60
            val s = sec % 60
            val clock = String.format(Locale.ROOT, "%02d:%02d:%02d", h, m, s)
            listOfNotNull(activeLabel?.takeIf { it.isNotBlank() }, clock).joinToString(" · ")
        } else null
        if (bound && lastSample == sample && lastSessionText == uptimeText) return
        bound = true
        lastSample = sample
        lastSessionText = uptimeText
        sessionLine.text = uptimeText.orEmpty()
        sessionLine.visibility = if (uptimeText != null) View.VISIBLE else View.GONE
        show(download, sample?.receivedBytes, sample?.receivedPerSecond)
        show(upload, sample?.sentBytes, sample?.sentPerSecond)
    }

    private fun show(metric: Metric, total: Long?, rate: Long?) {
        metric.value.text = rate?.let(::amount) ?: "—"
        metric.unit.text = if (rate == null) {
            if (ru) "Скорость недоступна" else "Rate unavailable"
        } else {
            if (ru) "в секунду" else "per sec"
        }
        metric.total.text = total?.let { (if (ru) "За сеанс: " else "Session: ") + amount(it) }.orEmpty()
        metric.total.visibility = if (total == null) View.GONE else View.VISIBLE
    }

    private fun metric(icon: Int, title: String): Metric {
        val column = LinearLayout(context).apply { orientation = VERTICAL }
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(ImageView(context).apply {
            setImageResource(icon)
            setColorFilter(accent)
        }, LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(8) })
        header.addView(TextView(context).apply { this.text = title; textSize = 14f; setTextColor(muted) })
        column.addView(header)
        val value = TextView(context).apply {
            setTextColor(this@TrafficPanel.text)
            textSize = 23f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }
        val unit = TextView(context).apply { textSize = 13f; setTextColor(muted) }
        val total = TextView(context).apply { textSize = 12f; setTextColor(muted) }
        column.addView(value)
        column.addView(unit)
        column.addView(total)
        return Metric(column, value, unit, total)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun amount(value: Long): String {
        var current = value.toDouble()
        val units = if (ru) listOf("Б", "КБ", "МБ", "ГБ", "ТБ") else listOf("B", "KB", "MB", "GB", "TB")
        var unit = 0
        while (current >= 1024 && unit < units.lastIndex) {
            current /= 1024
            unit++
        }
        val formatted = if (unit == 0) value.toString() else String.format(Locale.getDefault(), "%.1f", current)
        return "$formatted ${units[unit]}"
    }

    private data class Metric(val column: LinearLayout, val value: TextView, val unit: TextView, val total: TextView)
}
