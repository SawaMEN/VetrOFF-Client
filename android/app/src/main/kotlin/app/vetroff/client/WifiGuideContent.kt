package app.vetroff.client

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import app.vetroff.client.core.LanProxyConfig

/** Port of hiddify-app's NativeWifiSharingGuideScreen for 5 client OS platforms. */
internal object WifiGuideContent {
    private val platforms = listOf("Android", "Windows", "Linux", "macOS", "iOS / iPadOS")
    private val helpUrls = listOf(
        "https://support.google.com/android/answer/9059108",
        "https://support.microsoft.com/en-us/windows/experience/connectivity-networking/use-a-proxy-server-in-windows",
        "https://help.gnome.org/users/gnome-help/stable/net-proxy.html.en",
        "https://support.apple.com/guide/mac-help/mchlp2591/mac",
        "https://support.apple.com/guide/iphone/iphw5gjwl8k2/ios",
    )

    fun render(
        context: Context,
        content: LinearLayout,
        palette: Palette,
        selectedPlatform: Int,
        config: LanProxyConfig,
        hostIp: String?,
        onSelectPlatform: (Int) -> Unit,
        onRefreshIp: () -> Unit,
        onOpenUrl: (String) -> Unit,
    ) {
        val ru = AppLocale.isRussian(context)
        val platform = selectedPlatform.coerceIn(0, platforms.lastIndex)
        val host = hostIp ?: if (ru) "IP этого телефона (например 192.168.43.1)" else "This phone's IP (e.g. 192.168.43.1)"
        val port = config.port

        val tabRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        platforms.forEachIndexed { index, label ->
            val active = index == platform
            tabRow.addView(TextView(context).apply {
                text = label
                textSize = 13f
                setTypeface(Typeface.DEFAULT, if (active) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (active) palette.accent else palette.muted)
                background = GradientDrawable().apply {
                    setColor(if (active) palette.indicator else palette.surface)
                    setStroke(context.px(1), if (active) palette.accent else palette.outline.withAlpha(0.5f))
                    cornerRadius = context.px(14).toFloat()
                }
                setPadding(context.px(14), context.px(8), context.px(14), context.px(8))
                setOnClickListener { onSelectPlatform(index) }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = context.px(8) })
        }
        content.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabRow)
        })
        gap(content, context, 14)

        // Credentials summary card
        val credCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = context.surfaceDrawable(palette, 22)
            setPadding(context.px(16), context.px(14), context.px(16), context.px(14))
            addView(context.uiLabel(if (ru) "Параметры прокси этого телефона" else "This phone's proxy details", 15, palette.text, true))
            addView(View(context), LinearLayout.LayoutParams(1, context.px(6)))
            val authLine = if (config.password.isBlank()) {
                if (ru) "Пароль: не задан" else "Password: not set"
            } else {
                if (ru) "Пользователь: ${config.username}\nПароль: ${config.password}"
                else "Username: ${config.username}\nPassword: ${config.password}"
            }
            addView(context.uiLabel(
                (if (ru) "IP-адрес: " else "Host IP: ") + "$host\n" +
                    (if (ru) "Порт (HTTP / SOCKS5): " else "Port (HTTP / SOCKS5): ") + "$port\n$authLine",
                14, palette.text,
            ).apply { setTextIsSelectable(true) })
            addView(View(context), LinearLayout.LayoutParams(1, context.px(10)))
            addView(context.uiTonalButton(if (ru) "Обновить IP раздатчика" else "Refresh host IP", palette) { onRefreshIp() })
        }
        content.addView(credCard)
        gap(content, context, 14)

        val steps = guideSteps(platform, ru, host, port, config.password.isNotEmpty())
        steps.forEachIndexed { idx, step ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
                val badge = TextView(context).apply {
                    text = "${idx + 1}"
                    textSize = 13f
                    setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                    setTextColor(palette.accent)
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply {
                        setColor(palette.indicator)
                        cornerRadius = context.px(14).toFloat()
                    }
                }
                addView(badge, LinearLayout.LayoutParams(context.px(28), context.px(28)).apply { marginEnd = context.px(12) })
                addView(context.uiLabel(step, 14, palette.text).apply { setTextIsSelectable(true) }, LinearLayout.LayoutParams(0, -2, 1f))
            }
            content.addView(row)
            gap(content, context, 10)
        }

        // Schematic preview card
        val sketch = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = context.surfaceDrawable(palette, 18, palette.accent.withAlpha(0.6f))
            setPadding(context.px(14), context.px(12), context.px(14), context.px(12))
            addView(context.uiLabel(
                (if (ru) "Схема настроек · " else "Settings sketch · ") + platforms[platform],
                13, palette.accent, true,
            ))
            addView(View(context), LinearLayout.LayoutParams(1, context.px(8)))
            val fields = listOf(
                (if (ru) "Прокси / Proxy" else "Proxy") to (if (ru) "Вручную (HTTP / SOCKS5)" else "Manual (HTTP / SOCKS5)"),
                (if (ru) "Имя узла / Host" else "Host") to host,
                (if (ru) "Порт / Port" else "Port") to port.toString(),
            )
            for ((k, v) in fields) {
                addView(context.uiLabel(k, 12, palette.muted))
                addView(context.uiLabel(v, 14, palette.text, true).apply {
                    background = GradientDrawable().apply {
                        setColor(palette.indicator.withAlpha(0.6f))
                        cornerRadius = context.px(8).toFloat()
                    }
                    setPadding(context.px(10), context.px(6), context.px(10), context.px(6))
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = context.px(6) })
            }
        }
        content.addView(sketch)
        gap(content, context, 12)

        content.addView(context.uiSettingRow(
            R.drawable.privacy_open,
            if (ru) "Официальная справка ${platforms[platform]}" else "Official ${platforms[platform]} help",
            helpUrls[platform],
            palette,
            enabled = true,
        ) { onOpenUrl(helpUrls[platform]) })
    }

    private fun guideSteps(platform: Int, ru: Boolean, host: String, port: Int, hasAuth: Boolean): List<String> {
        val authNote = if (hasAuth) {
            if (ru) "При запросе введите логин и пароль прокси из карточки выше."
            else "When prompted, enter the proxy username and password shown above."
        } else {
            if (ru) "Пароль не задан — для безопасности рекомендуется задать его в настройках раздачи."
            else "No password is set — setting one in LAN sharing settings is recommended."
        }
        return when (platform) {
            0 -> if (ru) listOf(
                "Включите точку доступа Wi-Fi на этом телефоне (или подключите оба устройства к одной Wi-Fi сети) и запустите VPN с включённой раздачей LAN.",
                "На втором Android откройте Настройки → Сеть и интернет → Wi-Fi → нажмите на сеть → Изменить (карандаш) → Расширенные настройки.",
                "В поле «Прокси» выберите «Вручную», укажите имя узла $host и порт $port, затем сохраните.",
                authNote,
            ) else listOf(
                "Enable Wi-Fi Hotspot on this phone (or join the same Wi-Fi) and connect VPN with LAN sharing enabled.",
                "On the second Android device open Settings → Network & Internet → Wi-Fi → tap the network → Edit → Advanced.",
                "Set Proxy to Manual, enter host $host and port $port, then save.",
                authNote,
            )
            1 -> if (ru) listOf(
                "Подключите ПК с Windows к точке доступа этого телефона или к той же сети Wi-Fi.",
                "Откройте Параметры → Сеть и Интернет → Прокси-сервер → Настройка прокси вручную → Настроить.",
                "Включите «Использовать прокси-сервер», укажите адрес $host и порт $port, нажмите Сохранить.",
                authNote,
            ) else listOf(
                "Connect the Windows PC to this phone's hotspot or the same Wi-Fi network.",
                "Open Settings → Network & Internet → Proxy → Manual proxy setup → Set up.",
                "Enable Use a proxy server, enter address $host and port $port, then click Save.",
                authNote,
            )
            2 -> if (ru) listOf(
                "Подключите Linux-устройство к точке доступа этого телефона или общей сети Wi-Fi.",
                "Откройте Настройки → Сеть → Сетевой прокси → Вручную.",
                "Укажите HTTP/HTTPS или SOCKS-узел $host и порт $port.",
                authNote,
            ) else listOf(
                "Connect the Linux machine to this phone's hotspot or shared Wi-Fi.",
                "Open Settings → Network → Network Proxy → Manual.",
                "Enter HTTP/HTTPS or SOCKS host $host and port $port.",
                authNote,
            )
            3 -> if (ru) listOf(
                "Подключите Mac к точке доступа телефона или к общей Wi-Fi сети.",
                "Откройте Системные настройки → Wi-Fi → Подробнее… → Прокси.",
                "Включите Веб-прокси (HTTP) и Защищённый веб-прокси (HTTPS) или SOCKS-прокси: сервер $host, порт $port.",
                authNote,
            ) else listOf(
                "Connect your Mac to the phone's hotspot or shared Wi-Fi.",
                "Open System Settings → Wi-Fi → Details… → Proxies.",
                "Enable Web Proxy (HTTP) & Secure Web Proxy (HTTPS) or SOCKS Proxy: server $host, port $port.",
                authNote,
            )
            else -> if (ru) listOf(
                "Подключите iPhone или iPad к точке доступа этого телефона или общей сети Wi-Fi.",
                "Откройте Настройки → Wi-Fi → значок (i) рядом с сетью → Настройка прокси → Вручную.",
                "Введите сервер $host и порт $port. Если задан пароль — включите «Аутентификация» и введите логин/пароль.",
                authNote,
            ) else listOf(
                "Connect iPhone or iPad to this phone's hotspot or shared Wi-Fi.",
                "Open Settings → Wi-Fi → (i) next to the network → Configure Proxy → Manual.",
                "Enter server $host and port $port. If a password is set, enable Authentication and enter credentials.",
                authNote,
            )
        }
    }

    private fun gap(parent: LinearLayout, context: Context, dp: Int) {
        parent.addView(View(context), LinearLayout.LayoutParams(1, context.px(dp)))
    }
}
