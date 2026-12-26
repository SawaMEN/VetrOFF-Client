package app.vetroff.client.core

/**
 * Curated, compact DNS blocking presets that fit comfortably within [DomainPolicy.LIMIT] (256 rules).
 * Applied via the UDP DNS packet relay for Sudoku, Hysteria2, and Mieru.
 */
data class TrafficFilterState(
    val blockAds: Boolean = false,
    val blockTelemetry: Boolean = false,
    val blockMalware: Boolean = false,
    val customRules: String = "",
) {
    val anyActive: Boolean
        get() = blockAds || blockTelemetry || blockMalware || customRules.isNotBlank()

    fun effectiveRules(): String {
        val merged = linkedSetOf<String>()
        if (blockAds) merged.addAll(TrafficFilterPresets.ADS_AND_TRACKERS)
        if (blockTelemetry) merged.addAll(TrafficFilterPresets.TELEMETRY)
        if (blockMalware) merged.addAll(TrafficFilterPresets.MALWARE)
        customRules.lineSequence().map(String::trim).filter(String::isNotEmpty).forEach { merged.add(it) }
        if (merged.isEmpty()) return ""
        val capped = merged.take(DomainPolicy.LIMIT)
        return DnsFilterPolicy.rules(capped.joinToString("\n"))
    }

    fun ruleCount(): Int = effectiveRules().lineSequence().count { it.isNotBlank() }
}

object TrafficFilterPresets {
    val ADS_AND_TRACKERS = listOf(
        "*.doubleclick.net",
        "*.googlesyndication.com",
        "*.googleadservices.com",
        "*.adservice.google.com",
        "*.ads.youtube.com",
        "*.adnxs.com",
        "*.adsrvr.org",
        "*.taboola.com",
        "*.outbrain.com",
        "*.criteo.com",
        "*.criteo.net",
        "*.pubmatic.com",
        "*.rubiconproject.com",
        "*.openx.net",
        "*.casalemedia.com",
        "*.amazon-adsystem.com",
        "*.moatads.com",
        "*.scorecardresearch.com",
        "*.quantserve.com",
        "*.adform.net",
        "*.smartadserver.com",
        "*.advertising.com",
        "*.applovin.com",
        "*.unityads.unity3d.com",
        "*.vungle.com",
        "*.chartboost.com",
        "*.inmobi.com",
        "*.mopub.com",
        "*.ads.vk.com",
        "*.an.yandex.ru",
        "*.adfox.ru",
        "*.mytarget.ru",
    )

    val TELEMETRY = listOf(
        "*.google-analytics.com",
        "*.app-measurement.com",
        "*.firebase-settings.crashlytics.com",
        "*.crashlytics.com",
        "*.mixpanel.com",
        "*.amplitude.com",
        "*.segment.io",
        "*.segment.com",
        "*.appsflyer.com",
        "*.adjust.com",
        "*.branch.io",
        "*.hotjar.com",
        "*.fullstory.com",
        "*.sentry.io",
        "*.bugsnag.com",
        "*.flurry.com",
        "*.mc.yandex.ru",
        "*.appmetrica.yandex.net",
        "*.telemetry.mozilla.org",
        "*.data.microsoft.com",
        "*.events.data.microsoft.com",
        "*.metrics.icloud.com",
    )

    val MALWARE = listOf(
        "*.coinhive.com",
        "*.coin-hive.com",
        "*.cryptoloot.pro",
        "*.jsecoin.com",
        "*.authedmine.com",
        "*.minero.cc",
        "*.webminepool.com",
        "*.monerominer.rocks",
        "*.2giga.link",
        "*.malwaredomainlist.com",
        "*.eicar.org",
    )
}
