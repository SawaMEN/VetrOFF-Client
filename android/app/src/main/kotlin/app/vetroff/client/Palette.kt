package app.vetroff.client

import android.graphics.Color

internal enum class AccentChoice(val labelRu: String, val labelEn: String) {
    TEAL("Бирюзовый (VetrOFF)", "Teal (VetrOFF)"),
    GRAY("Графитовый", "Graphite"),
    BLUE("Синий", "Blue"),
    VIOLET("Фиолетовый", "Violet"),
    ROSE("Розовый", "Rose"),
    ORANGE("Оранжевый", "Orange"),
    GREEN("Зелёный", "Green"),
    BROWN("Коричневый", "Brown"),
    AMBER("Янтарный", "Amber");

    companion object {
        fun fromStored(value: String?): AccentChoice =
            entries.firstOrNull { it.name == value } ?: TEAL
    }
}

internal data class Palette(
    val background: Int,
    val surface: Int,
    val text: Int,
    val muted: Int,
    val accent: Int,
    val indicator: Int,
    val error: Int,
    val tertiary: Int,
    val outline: Int,
    val success: Int,
    val warning: Int,
    val isDark: Boolean,
) {
    fun withAccent(choice: AccentChoice): Palette {
        if (choice == AccentChoice.TEAL) return this
        val (fg, container) = when (choice) {
            AccentChoice.TEAL -> return this
            AccentChoice.GRAY -> if (isDark) 0xFFC3C7CF to 0xFF414750 else 0xFF575E68 to 0xFFE0E3EB
            AccentChoice.BLUE -> if (isDark) 0xFFACC7FF to 0xFF2C4774 else 0xFF365F99 to 0xFFD8E3FF
            AccentChoice.VIOLET -> if (isDark) 0xFFD0BCFF to 0xFF4F378B else 0xFF6750A4 to 0xFFEADDFF
            AccentChoice.ROSE -> if (isDark) 0xFFFFB1C5 to 0xFF7B294A else 0xFF984061 to 0xFFFFD9E2
            AccentChoice.ORANGE -> if (isDark) 0xFFFFB787 to 0xFF753509 else 0xFFC25918 to 0xFFFFE6D5
            AccentChoice.GREEN -> if (isDark) 0xFFA2D4AB to 0xFF285033 else 0xFF356A4A to 0xFFBDEFC6
            AccentChoice.BROWN -> if (isDark) 0xFFF1BCA0 to 0xFF663E2A else 0xFF80543D to 0xFFFFDBC8
            AccentChoice.AMBER -> if (isDark) 0xFFE7C36D to 0xFF574419 else 0xFF735B18 to 0xFFFFE1A1
        }
        return copy(accent = fg.toInt(), indicator = container.toInt())
    }

    companion object {
        val DARK = palette("#091219", "#17232D", "#EAF3F7", "#B7C9D3", "#7CE5D2", "#174940", "#FFB4AB", "#D4BFFF", "#30434F", "#69DB7C", "#FFD166", true)
        val BLACK = palette("#000000", "#141414", "#F2F5F6", "#B8C6CC", "#7CE5D2", "#17332F", "#FFB4AB", "#D4BFFF", "#343A3D", "#69DB7C", "#FFD166", true)
        val LIGHT = palette("#F7FAFC", "#FFFFFF", "#162A33", "#4B626D", "#006B59", "#CEF4E9", "#BA1A1A", "#725498", "#CADADD", "#2E7D32", "#C67C00", false)

        fun resolve(theme: Int, systemDark: Boolean, accent: AccentChoice): Palette {
            val base = when (theme) {
                1 -> LIGHT
                2 -> DARK
                3 -> BLACK
                else -> if (systemDark) DARK else LIGHT
            }
            return base.withAccent(accent)
        }

        private fun palette(
            background: String, surface: String, text: String, muted: String,
            accent: String, indicator: String, error: String, tertiary: String,
            outline: String, success: String, warning: String, isDark: Boolean,
        ) = Palette(
            Color.parseColor(background), Color.parseColor(surface), Color.parseColor(text),
            Color.parseColor(muted), Color.parseColor(accent), Color.parseColor(indicator),
            Color.parseColor(error), Color.parseColor(tertiary), Color.parseColor(outline),
            Color.parseColor(success), Color.parseColor(warning), isDark,
        )
    }
}
