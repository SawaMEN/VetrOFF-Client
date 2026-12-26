package app.vetroff.client

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import app.vetroff.client.core.LanProxyConfig
import app.vetroff.client.core.Protocol

internal object InboundContent {
    fun render(
        context: Context,
        content: LinearLayout,
        palette: Palette,
        config: LanProxyConfig,
        hostIp: String?,
        activeProtocol: Protocol?,
        lanRunning: Boolean,
        editable: Boolean,
        onToggleEnabled: (Boolean) -> Unit,
        onEditPort: () -> Unit,
        onEditCredentials: () -> Unit,
        onRefreshIp: () -> Unit,
        onCopyLink: (Boolean) -> Unit,
        onShowQr: (Boolean) -> Unit,
        onOpenWifiGuide: () -> Unit,
    ) {
        val ru = AppLocale.isRussian(context)

        val statusCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = context.surfaceDrawable(palette, 22)
            setPadding(context.px(16), context.px(14), context.px(16), context.px(14))
            val statusText = when {
                lanRunning -> if (ru) "Раздача активна · порт ${config.port}" else "Sharing active · port ${config.port}"
                config.enabled -> if (ru) "Включено · запустится при подключении VPN" else "Enabled · starts with VPN"
                else -> if (ru) "Раздача выключена" else "LAN sharing disabled"
            }
            addView(context.uiLabel(statusText, 16, if (lanRunning) palette.success else palette.text, true))
            addView(View(context), LinearLayout.LayoutParams(1, context.px(4)))
            val ipText = hostIp ?: if (ru) "Локальный Wi-Fi / hotspot IP не обнаружен" else "No Wi-Fi / hotspot IP detected"
            addView(context.uiLabel("IP: $ipText · ${if (ru) "Порт" else "Port"}: ${config.port}", 13, palette.muted))
            addView(View(context), LinearLayout.LayoutParams(1, context.px(4)))
            addView(context.uiLabel(
                if (ru) "Поддерживает SOCKS5 и HTTP/HTTPS CONNECT на одном порту. Работает для NaiveProxy, Sudoku, Hysteria2 и Mieru (VetroffProxy использует прямой TUN AAR)."
                else "Supports SOCKS5 and HTTP/HTTPS CONNECT on one port. Works for NaiveProxy, Sudoku, Hysteria2, and Mieru (VetroffProxy uses direct TUN AAR).",
                12, palette.muted,
            ))
            if (activeProtocol == Protocol.VETROFF) {
                addView(View(context), LinearLayout.LayoutParams(1, context.px(6)))
                addView(context.uiLabel(
                    if (ru) "Выбран VetroffProxy — для раздачи по Wi-Fi переключитесь на NaiveProxy, Sudoku, Hysteria2 или Mieru."
                    else "VetroffProxy is selected — switch to NaiveProxy, Sudoku, Hysteria2, or Mieru for LAN sharing.",
                    12, palette.warning, true,
                ))
            }
        }
        content.addView(statusCard)
        gap(content, context, 12)

        content.addView(context.uiToggleRow(
            iconId = R.drawable.native_quick_share,
            title = if (ru) "Раздача VPN по Wi-Fi / LAN" else "Share VPN over Wi-Fi / LAN",
            description = if (ru) "Открыть прокси-порт для устройств в локальной сети" else "Expose proxy port to local network devices",
            checked = config.enabled,
            palette = palette,
            enabled = editable,
            onChange = onToggleEnabled,
        ))
        gap(content, context, 8)

        content.addView(context.uiSettingRow(
            iconId = R.drawable.settings_input,
            title = if (ru) "Порт входящего прокси" else "Inbound proxy port",
            description = "${config.port} · SOCKS5 + HTTP CONNECT",
            palette = palette,
            enabled = editable,
            click = onEditPort,
        ))
        gap(content, context, 8)

        val passState = if (config.password.isBlank()) {
            if (ru) "Без пароля (не рекомендуется в открытых сетях)" else "No password (not recommended on public Wi-Fi)"
        } else {
            if (ru) "Пользователь: ${config.username} · пароль задан" else "User: ${config.username} · password set"
        }
        content.addView(context.uiSettingRow(
            iconId = R.drawable.native_shield,
            title = if (ru) "Аутентификация прокси" else "Proxy authentication",
            description = passState,
            palette = palette,
            enabled = editable,
            click = onEditCredentials,
        ))
        gap(content, context, 14)

        val actionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(context.uiTonalButton(if (ru) "Копировать HTTP" else "Copy HTTP", palette, enabled = !LanProxyConfig.isLocalOnly(hostIp)) {
                onCopyLink(true)
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = context.px(8) })
            addView(context.uiTonalButton(if (ru) "Копировать SOCKS5" else "Copy SOCKS5", palette, enabled = !LanProxyConfig.isLocalOnly(hostIp)) {
                onCopyLink(false)
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        content.addView(actionRow)
        gap(content, context, 8)

        val qrRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(context.uiTonalButton(if (ru) "QR-код SOCKS5" else "SOCKS5 QR", palette, enabled = !LanProxyConfig.isLocalOnly(hostIp)) {
                onShowQr(false)
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = context.px(8) })
            addView(context.uiTonalButton(if (ru) "Обновить IP" else "Refresh IP", palette, enabled = true) {
                onRefreshIp()
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        content.addView(qrRow)
        gap(content, context, 14)

        content.addView(context.uiSettingRow(
            iconId = R.drawable.native_wifi_signal,
            title = if (ru) "Инструкция для второго устройства" else "Second device setup guide",
            description = if (ru) "Android, Windows, Linux, macOS, iOS / iPadOS" else "Android, Windows, Linux, macOS, iOS / iPadOS",
            palette = palette,
            enabled = true,
            click = onOpenWifiGuide,
        ))

        if (!editable) {
            gap(content, context, 8)
            content.addView(context.uiLabel(
                if (ru) "Остановите VPN, чтобы изменить порт, пароль или включить/выключить раздачу."
                else "Disconnect VPN to change port, password, or toggle LAN sharing.",
                13, palette.muted,
            ))
        }
    }

    private fun gap(parent: LinearLayout, context: Context, dp: Int) {
        parent.addView(View(context), LinearLayout.LayoutParams(1, context.px(dp)))
    }
}
