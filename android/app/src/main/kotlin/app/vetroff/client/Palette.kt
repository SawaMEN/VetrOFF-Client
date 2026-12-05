package app.vetroff.client

import android.graphics.Color

internal data class Palette(val background: Int, val surface: Int, val text: Int, val muted: Int,
                           val accent: Int, val indicator: Int, val error: Int, val tertiary: Int, val outline: Int) {
    companion object {
        val DARK = palette("#091219", "#17232D", "#EAF3F7", "#B7C9D3", "#7CE5D2", "#203C3C", "#FFB4AB", "#D4BFFF", "#30434F")
        val BLACK = palette("#000000", "#141414", "#F2F5F6", "#B8C6CC", "#7CE5D2", "#17332F", "#FFB4AB", "#D4BFFF", "#343A3D")
        val LIGHT = palette("#F7FAFC", "#EDF4F5", "#162A33", "#4B626D", "#006B59", "#CEF4E9", "#BA1A1A", "#725498", "#CADADD")

        private fun palette(background: String, surface: String, text: String, muted: String,
                            accent: String, indicator: String, error: String, tertiary: String, outline: String) = Palette(
            Color.parseColor(background), Color.parseColor(surface), Color.parseColor(text),
            Color.parseColor(muted), Color.parseColor(accent),
            Color.parseColor(indicator), Color.parseColor(error), Color.parseColor(tertiary), Color.parseColor(outline),
        )
    }
}
