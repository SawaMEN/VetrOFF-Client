package app.vetroff.client

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import app.vetroff.client.core.ChainConfig
import app.vetroff.client.core.Profile
import app.vetroff.client.core.Profiles

/** Port of hiddify-app's NativeChainScreen adapted honestly to the five official cores. */
internal object ChainContent {
    fun render(
        context: Context,
        content: LinearLayout,
        palette: Palette,
        profiles: Profiles,
        selection: ChainSelection,
        editable: Boolean,
        onToggle: (Boolean) -> Unit,
        onPickExit: () -> Unit,
    ) {
        val ru = AppLocale.isRussian(context)
        val primary = profiles.selected
        val exitCandidates = profiles.entries.filter {
            !it.removedFromSubscription && primary != null && ChainConfig.canChain(primary, it)
        }
        val activeExit = profiles.entries.firstOrNull { it.id == selection.exitProfileId }
            ?.takeIf { primary != null && ChainConfig.canChain(primary, it) }

        val introCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = context.surfaceDrawable(palette, 22)
            setPadding(context.px(16), context.px(14), context.px(16), context.px(14))
            addView(context.uiLabel(
                if (ru) "Двухзвенная цепочка прокси" else "Two-hop proxy chain",
                16, palette.text, true,
            ))
            addView(View(context), LinearLayout.LayoutParams(1, context.px(4)))
            addView(context.uiLabel(
                if (ru) "Трафик идёт через основной сервер (вход), а затем туннелируется через второй сервер (выход), скрывая конечный IP и протокол."
                else "Traffic enters through your selected primary server and tunnels out through a second exit server.",
                13, palette.muted,
            ))
        }
        content.addView(introCard)
        gap(content, context, 12)

        content.addView(context.uiToggleRow(
            iconId = R.drawable.settings_webhook,
            title = if (ru) "Включить цепочку прокси" else "Enable proxy chain",
            description = if (selection.enabled && activeExit != null && primary != null) {
                "${primary.name} → ${activeExit.name}"
            } else if (selection.enabled) {
                if (ru) "Выберите совместимый выходной сервер ниже" else "Select a compatible exit server below"
            } else {
                if (ru) "Используется прямое подключение к одному серверу" else "Direct single-hop connection"
            },
            checked = selection.enabled,
            palette = palette,
            enabled = editable,
            onChange = onToggle,
        ))
        gap(content, context, 14)

        // Visual hop cards
        hopCard(
            context, content, palette,
            step = if (ru) "1. Входной сервер (выбранный профиль)" else "1. Entry hop (selected profile)",
            title = primary?.name ?: (if (ru) "Профиль не выбран" else "No profile selected"),
            subtitle = when {
                primary == null -> ""
                ChainConfig.canBeEntry(primary.protocol) -> "${primary.protocol.label} · " + (if (ru) "подходит для входа" else "valid entry hop")
                else -> "${primary.protocol.label} · " + (if (ru) "не поддерживается в цепочке (прямой TUN AAR)" else "not chainable (direct TUN AAR)")
            },
            ok = primary != null && ChainConfig.canBeEntry(primary.protocol),
        )
        gap(content, context, 8)

        content.addView(context.uiSettingRow(
            iconId = R.drawable.native_flash,
            title = if (ru) "2. Выходной сервер (конечный IP)" else "2. Exit hop (final IP)",
            description = activeExit?.let { "${it.name} · ${it.protocol.label}" }
                ?: if (exitCandidates.isEmpty()) {
                    if (ru) "Нет совместимых профилей (нужен Sudoku или Mieru TCP)"
                    else "No compatible exit profiles (requires Sudoku or Mieru TCP)"
                } else {
                    if (ru) "Нажмите, чтобы выбрать (доступно: ${exitCandidates.size})"
                    else "Tap to select (${exitCandidates.size} available)"
                },
            palette = palette,
            enabled = editable && exitCandidates.isNotEmpty(),
            click = onPickExit,
        ))
        gap(content, context, 16)

        // Honest compatibility matrix for all 5 official adapters
        val matrix = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = context.surfaceDrawable(palette, 22)
            setPadding(context.px(16), context.px(14), context.px(16), context.px(14))
            addView(context.uiLabel(
                if (ru) "Совместимость пяти официальных ядер" else "Compatibility of the five official cores",
                15, palette.accent, true,
            ))
            addView(View(context), LinearLayout.LayoutParams(1, context.px(8)))
            val rows = if (ru) listOf(
                "Hysteria2 → Вход (SOCKS5). Выход недоступен (QUIC/UDP).",
                "NaiveProxy → Вход (SOCKS5). Выход недоступен (фиксированный порт URL).",
                "Sudoku → Вход и Выход (TCP + AEAD/ECDH через локальный мост).",
                "Mieru → Вход и Выход (для выхода требуется один TCP-сервер).",
                "VetroffProxy → Прямой TUN AAR, без локального SOCKS5 (только одиночный режим).",
            ) else listOf(
                "Hysteria2 → Entry (SOCKS5). Exit unsupported (QUIC/UDP).",
                "NaiveProxy → Entry (SOCKS5). Exit unsupported (fixed URL port).",
                "Sudoku → Entry & Exit (TCP + AEAD/ECDH via loopback relay).",
                "Mieru → Entry & Exit (single TCP server required for exit).",
                "VetroffProxy → Direct TUN AAR without local SOCKS5 (single-hop only).",
            )
            for (line in rows) {
                addView(context.uiLabel("• $line", 13, palette.muted))
                addView(View(context), LinearLayout.LayoutParams(1, context.px(4)))
            }
        }
        content.addView(matrix)
        if (!editable) {
            gap(content, context, 8)
            content.addView(context.uiLabel(
                if (ru) "Остановите VPN, чтобы изменить цепочку." else "Disconnect VPN to edit the chain.",
                13, palette.muted,
            ))
        }
    }

    private fun hopCard(
        context: Context,
        parent: LinearLayout,
        palette: Palette,
        step: String,
        title: String,
        subtitle: String,
        ok: Boolean,
    ) {
        parent.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = context.surfaceDrawable(palette, 20, if (ok) palette.accent.withAlpha(0.55f) else palette.error.withAlpha(0.5f))
            setPadding(context.px(16), context.px(12), context.px(16), context.px(12))
            addView(context.uiLabel(step, 12, palette.muted, true))
            addView(View(context), LinearLayout.LayoutParams(1, context.px(3)))
            addView(context.uiLabel(title, 16, palette.text, true))
            if (subtitle.isNotEmpty()) {
                addView(View(context), LinearLayout.LayoutParams(1, context.px(2)))
                addView(context.uiLabel(subtitle, 13, if (ok) palette.accent else palette.error))
            }
        })
    }

    private fun gap(parent: LinearLayout, context: Context, dp: Int) {
        parent.addView(View(context), LinearLayout.LayoutParams(1, context.px(dp)))
    }
}
