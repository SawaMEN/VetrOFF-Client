package app.vetroff.client

import android.content.Context

internal enum class AppLanguage(val labelRu: String, val labelEn: String) {
    SYSTEM("Системный", "System default"),
    RU("Русский", "Русский"),
    EN("English", "English");

    companion object {
        fun fromStored(value: String?): AppLanguage =
            entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}

internal object AppLocale {
    fun current(context: Context): AppLanguage {
        val prefs = context.getSharedPreferences("display", Context.MODE_PRIVATE)
        return AppLanguage.fromStored(prefs.getString("language", null))
    }

    fun save(context: Context, language: AppLanguage) {
        context.getSharedPreferences("display", Context.MODE_PRIVATE)
            .edit().putString("language", language.name).apply()
    }

    fun isRussian(context: Context): Boolean = when (current(context)) {
        AppLanguage.RU -> true
        AppLanguage.EN -> false
        AppLanguage.SYSTEM -> context.resources.configuration.locales[0].language != "en"
    }

    fun tr(context: Context, ru: String, en: String): String = if (isRussian(context)) ru else en
}
