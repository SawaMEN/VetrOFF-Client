package app.vetroff.client

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import kotlin.math.roundToInt

internal fun Context.px(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

internal fun Context.uiLabel(value: String, size: Int, color: Int, bold: Boolean = false) = TextView(this).apply {
    text = value
    textSize = size.toFloat()
    setTextColor(color)
    if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
}

internal fun Int.withAlpha(alphaFraction: Float): Int {
    val a = (alphaFraction.coerceIn(0f, 1f) * 255).roundToInt()
    return (this and 0x00FFFFFF) or (a shl 24)
}

internal fun Context.surfaceDrawable(palette: Palette, radiusDp: Int = 22, borderColor: Int? = null): GradientDrawable =
    GradientDrawable().apply {
        setColor(palette.surface)
        cornerRadius = px(radiusDp).toFloat()
        setStroke(px(1), borderColor ?: palette.outline.withAlpha(0.45f))
    }

/** Tonal 42dp rounded icon badge matching hiddify-app's NativeIconBadge. */
internal fun Context.uiIconBadge(iconRes: Int, palette: Palette, enabled: Boolean = true): FrameLayout =
    FrameLayout(this).apply {
        background = GradientDrawable().apply {
            setColor(palette.accent.withAlpha(if (enabled) 0.14f else 0.05f))
            cornerRadius = px(14).toFloat()
        }
        addView(ImageView(this@uiIconBadge).apply {
            setImageResource(iconRes)
            setColorFilter(palette.accent.withAlpha(if (enabled) 1f else 0.4f))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, FrameLayout.LayoutParams(px(22), px(22), Gravity.CENTER))
    }

/** Compact pill badge matching hiddify-app's protocol/latency tags. */
internal fun Context.uiPill(text: String, bgColor: Int, textColor: Int): TextView = TextView(this).apply {
    this.text = text
    textSize = 11.5f
    setTextColor(textColor)
    setTypeface(Typeface.DEFAULT, Typeface.BOLD)
    background = GradientDrawable().apply {
        setColor(bgColor)
        cornerRadius = px(10).toFloat()
    }
    setPadding(px(9), px(4), px(9), px(4))
}

internal fun Context.uiSettingRow(
    iconId: Int,
    title: String,
    description: String,
    palette: Palette,
    enabled: Boolean = true,
    click: () -> Unit,
): LinearLayout = LinearLayout(this).apply {
    background = surfaceDrawable(palette, 22)
    elevation = px(1).toFloat()
    gravity = Gravity.CENTER_VERTICAL
    minimumHeight = px(68)
    setPadding(px(14), px(12), px(14), px(12))
    addView(uiIconBadge(iconId, palette, enabled), LinearLayout.LayoutParams(px(42), px(42)).apply { marginEnd = px(14) })
    addView(LinearLayout(this@uiSettingRow).apply {
        orientation = LinearLayout.VERTICAL
        addView(uiLabel(title, 16, palette.text, true))
        if (description.isNotEmpty()) addView(uiLabel(description, 13, palette.muted))
    }, LinearLayout.LayoutParams(0, -2, 1f))
    addView(ImageView(this@uiSettingRow).apply {
        setImageResource(R.drawable.native_chevron)
        setColorFilter(palette.muted)
        scaleType = ImageView.ScaleType.FIT_CENTER
    }, LinearLayout.LayoutParams(px(22), px(22)))
    setOnClickListener { click() }
    isEnabled = enabled
    alpha = if (enabled) 1f else 0.5f
}

internal fun Context.uiToggleRow(
    iconId: Int,
    title: String,
    description: String,
    checked: Boolean,
    palette: Palette,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
): LinearLayout = LinearLayout(this).apply {
    background = surfaceDrawable(palette, 22)
    elevation = px(1).toFloat()
    gravity = Gravity.CENTER_VERTICAL
    minimumHeight = px(68)
    setPadding(px(14), px(12), px(14), px(12))
    addView(uiIconBadge(iconId, palette, enabled), LinearLayout.LayoutParams(px(42), px(42)).apply { marginEnd = px(14) })
    addView(LinearLayout(this@uiToggleRow).apply {
        orientation = LinearLayout.VERTICAL
        addView(uiLabel(title, 15, palette.text, true))
        if (description.isNotEmpty()) addView(uiLabel(description, 13, palette.muted))
    }, LinearLayout.LayoutParams(0, -2, 1f))
    val toggle = Switch(this@uiToggleRow).apply {
        isChecked = checked
        isEnabled = enabled
        thumbTintList = ColorStateList.valueOf(if (checked) palette.accent else palette.muted)
        trackTintList = ColorStateList.valueOf(if (checked) palette.indicator else palette.outline.withAlpha(0.5f))
        setOnCheckedChangeListener { _, isChecked -> onChange(isChecked) }
    }
    addView(toggle)
    setOnClickListener { if (enabled) toggle.isChecked = !toggle.isChecked }
    isEnabled = enabled
    alpha = if (enabled) 1f else 0.5f
}

internal fun Context.uiTonalButton(title: String, palette: Palette, enabled: Boolean = true, primary: Boolean = false, click: () -> Unit): TextView =
    TextView(this).apply {
        text = title
        textSize = 15f
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        gravity = Gravity.CENTER
        val bg = if (primary) palette.accent else palette.indicator
        val fg = if (primary) (if (palette.isDark) Color.rgb(12, 26, 23) else Color.WHITE) else palette.accent
        setTextColor(fg)
        background = GradientDrawable().apply {
            setColor(bg)
            cornerRadius = px(16).toFloat()
        }
        minimumHeight = px(48)
        setPadding(px(18), px(12), px(18), px(12))
        isEnabled = enabled
        isClickable = enabled
        isFocusable = enabled
        alpha = if (enabled) 1f else 0.45f
        setOnClickListener { if (enabled) click() }
    }

internal fun EditText.observeText(change: (String) -> Unit) {
    addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = change(s?.toString().orEmpty())
        override fun afterTextChanged(s: Editable?) = Unit
    })
}
