package app.vetroff.client

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
    private val download = metric(R.drawable.native_arrow_down, "Загрузка")
    private val upload = metric(R.drawable.native_arrow_up, "Отдача")

    private var lastSample: TrafficSample? = null
    private var bound = false

    init {
        val compact = resources.configuration.screenWidthDp < 300 * resources.configuration.fontScale
        orientation = if (compact) VERTICAL else HORIZONTAL
        background = GradientDrawable().apply {
            cornerRadius = dp(20).toFloat()
            setColor(surface)
            setStroke(dp(1), outline)
        }
        setPadding(dp(20), dp(20), dp(20), dp(20))
        addView(download.column, if (compact) LayoutParams(-1, -2) else LayoutParams(0, -2, 1f))
        addView(View(context), if (compact) LayoutParams(1, dp(18)) else LayoutParams(dp(14), 1))
        addView(upload.column, if (compact) LayoutParams(-1, -2) else LayoutParams(0, -2, 1f))
        bind(null)
    }

    fun bind(sample: TrafficSample?) {
        if (bound && lastSample == sample) return
        bound = true
        lastSample = sample
        show(download, sample?.receivedBytes, sample?.receivedPerSecond)
        show(upload, sample?.sentBytes, sample?.sentPerSecond)
    }

    private fun show(metric: Metric, total: Long?, rate: Long?) {
        metric.value.text = rate?.let(::amount) ?: "—"
        metric.unit.text = if (rate == null) "Скорость недоступна" else "в секунду"
        metric.total.text = total?.let { "За сеанс: ${amount(it)}" }.orEmpty()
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
            setTypeface(Typeface.DEFAULT, Typeface.NORMAL)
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
        val units = listOf("Б", "КБ", "МБ", "ГБ", "ТБ")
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
