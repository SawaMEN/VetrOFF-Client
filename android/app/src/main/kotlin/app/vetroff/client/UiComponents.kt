package app.vetroff.client

import android.content.Context
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.widget.EditText
import android.widget.TextView
import kotlin.math.roundToInt

internal fun Context.px(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

internal fun Context.uiLabel(value: String, size: Int, color: Int, bold: Boolean = false) = TextView(this).apply {
    text = value
    textSize = size.toFloat()
    setTextColor(color)
    if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
}

internal fun EditText.observeText(change: (String) -> Unit) {
    addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = change(s?.toString().orEmpty())
        override fun afterTextChanged(s: Editable?) = Unit
    })
}
