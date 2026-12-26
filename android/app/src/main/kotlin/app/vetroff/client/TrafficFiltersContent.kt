package app.vetroff.client

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import app.vetroff.client.core.TrafficFilterPresets
import app.vetroff.client.core.TrafficFilterState

internal object TrafficFiltersContent {
    fun render(
        context: Context,
        content: LinearLayout,
        palette: Palette,
        state: TrafficFilterState,
        editable: Boolean,
        onSave: (TrafficFilterState) -> Unit,
        onEditCustom: () -> Unit,
    ) {
        val ru = AppLocale.isRussian(context)
        val total = state.ruleCount()
        val headerCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = context.surfaceDrawable(palette, 22)
            setPadding(context.px(16), context.px(14), context.px(16), context.px(14))
            addView(context.uiLabel(
                if (ru) "Активных DNS-правил: $total из 256" else "Active DNS rules: $total of 256",
                16, palette.text, true,
            ))
            addView(View(context), LinearLayout.LayoutParams(1, context.px(4)))
            addView(context.uiLabel(
                if (ru) "Блокирует обычные UDP DNS-запросы (REFUSED) для Sudoku, Hysteria2 и Mieru. NaiveProxy использует встроенный mapdns; VetroffProxy работает через собственный TUN AAR. TCP DNS и DoH/DoT не перехватываются."
                else "Blocks plain UDP DNS queries (REFUSED) for Sudoku, Hysteria2, and Mieru. NaiveProxy uses built-in mapdns; VetroffProxy uses its own TUN AAR. TCP DNS and DoH/DoT are not intercepted.",
                13, palette.muted,
            ))
        }
        content.addView(headerCard)
        gap(content, context, 14)

        content.addView(context.uiToggleRow(
            iconId = R.drawable.privacy_shield_filled,
            title = if (ru) "Реклама и трекеры" else "Ads & Trackers",
            description = if (ru) "${TrafficFilterPresets.ADS_AND_TRACKERS.size} популярных рекламных доменов"
            else "${TrafficFilterPresets.ADS_AND_TRACKERS.size} common ad & tracker domains",
            checked = state.blockAds,
            palette = palette,
            enabled = editable,
        ) { onSave(state.copy(blockAds = it)) })
        gap(content, context, 8)

        content.addView(context.uiToggleRow(
            iconId = R.drawable.native_shield,
            title = if (ru) "Телеметрия и аналитика" else "Telemetry & Analytics",
            description = if (ru) "${TrafficFilterPresets.TELEMETRY.size} доменов сбора аналитики"
            else "${TrafficFilterPresets.TELEMETRY.size} analytics & telemetry domains",
            checked = state.blockTelemetry,
            palette = palette,
            enabled = editable,
        ) { onSave(state.copy(blockTelemetry = it)) })
        gap(content, context, 8)

        content.addView(context.uiToggleRow(
            iconId = R.drawable.privacy_error,
            title = if (ru) "Вредоносные и майнинг-домены" else "Malware & Crypto-miners",
            description = if (ru) "${TrafficFilterPresets.MALWARE.size} доменов криптомайнеров и вредоносных хостов"
            else "${TrafficFilterPresets.MALWARE.size} miner & malware domains",
            checked = state.blockMalware,
            palette = palette,
            enabled = editable,
        ) { onSave(state.copy(blockMalware = it)) })
        gap(content, context, 12)

        val customLines = state.customRules.lineSequence().count { it.isNotBlank() }
        content.addView(context.uiSettingRow(
            iconId = R.drawable.settings_dns,
            title = if (ru) "Пользовательские домены" else "Custom domain rules",
            description = if (customLines == 0) (if (ru) "Не заданы" else "None")
            else (if (ru) "Правил: $customLines" else "$customLines rules"),
            palette = palette,
            enabled = editable,
            click = onEditCustom,
        ))
        if (!editable) {
            gap(content, context, 8)
            content.addView(context.uiLabel(
                if (ru) "Остановите VPN, чтобы изменить фильтры." else "Disconnect VPN to change filters.",
                13, palette.muted,
            ))
        }
    }

    private fun gap(parent: LinearLayout, context: Context, dp: Int) {
        parent.addView(View(context), LinearLayout.LayoutParams(1, context.px(dp)))
    }
}
