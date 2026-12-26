package app.vetroff.client

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject

internal data class RegionalServiceEntry(
    val id: String,
    val name: String,
    val packages: List<String>,
)

internal data class RegionalCatalogue(
    val ruBypassPackages: List<String>,
    val proxyServices: List<RegionalServiceEntry>,
)

internal object RegionalCatalogueLoader {
    fun load(context: Context): RegionalCatalogue = runCatching {
        val text = context.assets.open("region_routing.json").use { String(it.readBytes(), Charsets.UTF_8) }
        val root = JSONObject(text)
        val ru = mutableListOf<String>()
        root.optJSONArray("ruVpnAwarePackages")?.let { arr ->
            for (i in 0 until arr.length()) ru.add(arr.getString(i))
        }
        root.optJSONArray("ruCompatibilityPackages")?.let { arr ->
            for (i in 0 until arr.length()) ru.add(arr.getString(i))
        }
        val services = mutableListOf<RegionalServiceEntry>()
        root.optJSONArray("proxyServices")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                val pkgs = mutableListOf<String>()
                item.optJSONArray("packages")?.let { pArr ->
                    for (j in 0 until pArr.length()) pkgs.add(pArr.getString(j))
                }
                services.add(RegionalServiceEntry(item.getString("id"), item.getString("name"), pkgs))
            }
        }
        RegionalCatalogue(ru.distinct(), services)
    }.getOrDefault(RegionalCatalogue(emptyList(), emptyList()))

    fun installedSet(context: Context): Set<String> =
        runCatching { context.packageManager.getInstalledApplications(0).mapTo(mutableSetOf()) { it.packageName } }
            .getOrDefault(emptySet())
}

internal object RegionalAppsContent {
    fun render(
        context: Context,
        content: LinearLayout,
        palette: Palette,
        routing: AppRouting,
        editable: Boolean,
        onApplyRouting: (AppRouting, String) -> Unit,
        onOpenAppList: () -> Unit,
    ) {
        val ru = AppLocale.isRussian(context)
        val catalogue = RegionalCatalogueLoader.load(context)
        val installed = RegionalCatalogueLoader.installedSet(context)
        val installedRu = catalogue.ruBypassPackages.filter { it in installed }

        val infoCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = context.surfaceDrawable(palette, 22)
            setPadding(context.px(16), context.px(14), context.px(16), context.px(14))
            addView(context.uiLabel(
                if (ru) "Региональные профили приложений" else "Regional app presets",
                16, palette.text, true,
            ))
            addView(View(context), LinearLayout.LayoutParams(1, context.px(6)))
            addView(context.uiLabel(
                if (ru) "Использует нативную маршрутизацию приложений Android (VpnService) — работает со всеми пятью протоколами: VetroffProxy, NaiveProxy, Sudoku, Hysteria2 и Mieru."
                else "Uses native Android per-app VPN routing (VpnService) — works across all five protocols: VetroffProxy, NaiveProxy, Sudoku, Hysteria2, and Mieru.",
                13, palette.muted,
            ))
        }
        content.addView(infoCard)
        gap(content, context, 14)

        // Preset 1: Bypass installed Russian VPN-aware apps
        val ruCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = context.surfaceDrawable(palette, 22)
            setPadding(context.px(16), context.px(14), context.px(16), context.px(14))
            addView(context.uiLabel(
                if (ru) "Обход российских приложений (банки, госуслуги, маркетплейсы)" else "Bypass Russian VPN-aware apps",
                15, palette.text, true,
            ))
            addView(View(context), LinearLayout.LayoutParams(1, context.px(4)))
            addView(context.uiLabel(
                if (ru) "Найдено на устройстве: ${installedRu.size} из ${catalogue.ruBypassPackages.size}. Эти приложения пойдут напрямую в режиме «Все, кроме выбранных»."
                else "Installed on device: ${installedRu.size} of ${catalogue.ruBypassPackages.size}. Routed directly via Exclude mode.",
                13, palette.muted,
            ))
            addView(View(context), LinearLayout.LayoutParams(1, context.px(12)))
            addView(context.uiTonalButton(
                if (ru) "Исключить найденные (${installedRu.size})" else "Exclude detected (${installedRu.size})",
                palette,
                enabled = editable && installedRu.isNotEmpty(),
                primary = true,
            ) {
                val updated = routing.copy(
                    mode = AppRoutingMode.EXCLUDE,
                    excluded = routing.excluded + installedRu,
                )
                onApplyRouting(
                    updated,
                    if (ru) "Исключено приложений: ${installedRu.size} (всего вне VPN: ${updated.excluded.size})"
                    else "Excluded ${installedRu.size} apps (total bypassed: ${updated.excluded.size})",
                )
            })
        }
        content.addView(ruCard)
        gap(content, context, 14)

        // Preset 2: Only selected popular services via VPN
        val serviceHeader = context.uiLabel(
            if (ru) "Сервисы через VPN (режим «Только выбранные»)" else "Services through VPN (Include-only mode)",
            15, palette.accent, true,
        )
        content.addView(serviceHeader)
        gap(content, context, 8)

        val installedServices = catalogue.proxyServices.mapNotNull { svc ->
            val found = svc.packages.filter { it in installed }
            if (found.isEmpty()) null else svc to found
        }
        val allFoundServicePkgs = installedServices.flatMap { it.second }.distinct()

        if (installedServices.isEmpty()) {
            content.addView(context.uiLabel(
                if (ru) "На устройстве не найдены приложения из каталога сервисов." else "No catalogued service apps detected on this device.",
                13, palette.muted,
            ))
        } else {
            content.addView(context.uiTonalButton(
                if (ru) "Через VPN только найденные сервисы (${allFoundServicePkgs.size})"
                else "Route only detected services via VPN (${allFoundServicePkgs.size})",
                palette,
                enabled = editable,
                primary = false,
            ) {
                val updated = routing.copy(
                    mode = AppRoutingMode.INCLUDE,
                    included = routing.included + allFoundServicePkgs,
                )
                onApplyRouting(
                    updated,
                    if (ru) "Режим «Только выбранные»: добавлено ${allFoundServicePkgs.size} приложений"
                    else "Include-only mode: added ${allFoundServicePkgs.size} apps",
                )
            })
            gap(content, context, 10)
            for ((svc, pkgs) in installedServices) {
                val inVpn = routing.mode == AppRoutingMode.INCLUDE && pkgs.all { it in routing.included }
                content.addView(context.uiToggleRow(
                    iconId = R.drawable.privacy_apps,
                    title = svc.name,
                    description = pkgs.joinToString(", "),
                    checked = inVpn,
                    palette = palette,
                    enabled = editable,
                ) { checked ->
                    val nextIncluded = if (checked) routing.included + pkgs else routing.included - pkgs.toSet()
                    val nextMode = if (checked) AppRoutingMode.INCLUDE else if (nextIncluded.isEmpty()) AppRoutingMode.ALL else AppRoutingMode.INCLUDE
                    val updated = routing.copy(mode = nextMode, included = nextIncluded)
                    onApplyRouting(updated, if (ru) "Обновлено: ${svc.name}" else "Updated: ${svc.name}")
                })
                gap(content, context, 8)
            }
        }

        gap(content, context, 10)
        content.addView(context.uiSettingRow(
            R.drawable.settings_layers,
            if (ru) "Открыть полный список приложений" else "Open full app list",
            "${routing.mode.title} · ${routing.selection.size}",
            palette,
            enabled = true,
            click = onOpenAppList,
        ))
        if (!editable) {
            gap(content, context, 8)
            content.addView(context.uiLabel(
                if (ru) "Остановите VPN, чтобы изменить правила приложений." else "Disconnect VPN to change app routing.",
                13, palette.muted,
            ))
        }
    }

    private fun gap(parent: LinearLayout, context: Context, dp: Int) {
        parent.addView(View(context), LinearLayout.LayoutParams(1, context.px(dp)))
    }
}
