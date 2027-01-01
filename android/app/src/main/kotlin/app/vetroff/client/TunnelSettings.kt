package app.vetroff.client

import app.vetroff.client.core.VetroffCongestion
import android.content.Context
import app.vetroff.client.core.AutoBalance
import app.vetroff.client.core.DnsAddress
import app.vetroff.client.core.LanProxyConfig
import app.vetroff.client.core.Profile
import app.vetroff.client.core.Profiles
import app.vetroff.client.core.TrafficFilterState

internal data class TunnelSettings(
    val mtu: Int,
    val dns4: String,
    val dns6: String,
    val autoRecover: Boolean = false,
    val ipv6: Boolean = true,
    val vetroffTcpOnly: Boolean = false,
    val autoBalance: Boolean = true,
    val vetroffQuicCongestion: String = "auto",
    val vetroffTcpCongestion: String = "auto",
) {
    companion object {
        val MTU_RANGE = 1280..1500
        val DEFAULT = TunnelSettings(1500, "9.9.9.9", "2620:fe::fe")

        fun validDns(value: String, ipv6: Boolean): Boolean = DnsAddress.valid(value, ipv6)
    }
}

internal data class ChainSelection(
    val enabled: Boolean = false,
    val entryProfileId: String = "",
    val exitProfileId: String = "",
)

internal class TunnelSettingsStore(context: Context) {
    private val preferences = context.getSharedPreferences("tunnel", Context.MODE_PRIVATE)

    fun read(): TunnelSettings {
        val default = TunnelSettings.DEFAULT
        return TunnelSettings(
            preferences.getInt("mtu", default.mtu).takeIf { it in TunnelSettings.MTU_RANGE } ?: default.mtu,
            preferences.getString("dns4", null)?.takeIf { TunnelSettings.validDns(it, false) } ?: default.dns4,
            preferences.getString("dns6", null)?.takeIf { TunnelSettings.validDns(it, true) } ?: default.dns6,
            preferences.getBoolean("autoRecover", false),
            preferences.getBoolean("ipv6", true),
            preferences.getBoolean("vetroffTcpOnly", false),
            preferences.getBoolean("autoBalance", default.autoBalance),
            VetroffCongestion.quic(preferences.getString("vetroffQuicCongestion", null)),
            VetroffCongestion.tcp(preferences.getString("vetroffTcpCongestion", null)),
        )
    }

    fun privacyBackup() = PrivacySetup.original(preferences)

    fun configurePrivacy() = PrivacySetup.configure(preferences,
        PrivacySetup.current(read(), lanProxy().enabled))

    fun restorePrivacy() = PrivacySetup.restore(preferences)

    fun clearPrivacyBackup() { preferences.edit().remove(PrivacySetup.BACKUP).apply() }

    fun setAutomatic(automatic: Boolean) {
        preferences.edit().putBoolean("autoBalance", automatic).apply()
    }

    // In Auto the stored ID identifies the group. It need not be a valid entry for the current chain.
    fun startProfile(state: Profiles, anchor: Profile? = state.selected, automatic: Boolean = read().autoBalance): Profile? {
        anchor ?: return null
        if (!automatic) return state.entries.firstOrNull { it.id == anchor.id && !it.removedFromSubscription }
        val chain = chain()
        val exit = if (chain.enabled) {
            state.entries.firstOrNull { it.id == chain.exitProfileId && !it.removedFromSubscription } ?: return null
        } else null
        val eligible = AutoBalance.eligible(state.entries, anchor, exit, effectiveDnsFilterRules().isNotBlank(),
            lanProxy().enabled, !read().ipv6)
        return eligible.firstOrNull { it.id == anchor.id } ?: eligible.firstOrNull()
    }

    fun excludedRoutes(): List<app.vetroff.client.core.IpRange> = runCatching {
        app.vetroff.client.core.RouteExclusions.parse(preferences.getString("excludedRoutes", "").orEmpty())
    }.getOrDefault(emptyList())

    fun saveExcludedRoutes(ranges: List<app.vetroff.client.core.IpRange>) {
        val text = ranges.joinToString("\n")
        val validated = app.vetroff.client.core.RouteExclusions.parse(text)
        preferences.edit().putString("excludedRoutes", validated.joinToString("\n")).apply()
    }

    fun trafficFilters(): TrafficFilterState = TrafficFilterState(
        blockAds = preferences.getBoolean("filterAds", false),
        blockTelemetry = preferences.getBoolean("filterTelemetry", false),
        blockMalware = preferences.getBoolean("filterMalware", false),
        customRules = dnsFilterRules(),
    )

    fun saveTrafficFilters(state: TrafficFilterState) {
        val custom = app.vetroff.client.core.DnsFilterPolicy.rules(state.customRules)
        preferences.edit()
            .putBoolean("filterAds", state.blockAds)
            .putBoolean("filterTelemetry", state.blockTelemetry)
            .putBoolean("filterMalware", state.blockMalware)
            .putString("dnsFilterRules", custom)
            .apply()
    }

    fun dnsFilterRules(): String = runCatching {
        app.vetroff.client.core.DnsFilterPolicy.rules(preferences.getString("dnsFilterRules", "").orEmpty())
    }.getOrDefault("")

    fun effectiveDnsFilterRules(): String = runCatching {
        trafficFilters().effectiveRules()
    }.getOrDefault("")

    fun saveDnsFilterRules(text: String) {
        preferences.edit().putString("dnsFilterRules", app.vetroff.client.core.DnsFilterPolicy.rules(text)).apply()
    }

    fun lanProxy(): LanProxyConfig = runCatching {
        LanProxyConfig(
            enabled = preferences.getBoolean("lanEnabled", false),
            port = preferences.getInt("lanPort", LanProxyConfig.DEFAULT_PORT),
            username = preferences.getString("lanUser", LanProxyConfig.DEFAULT_USER).orEmpty().ifBlank { LanProxyConfig.DEFAULT_USER },
            password = preferences.getString("lanPassword", "").orEmpty(),
        ).validated()
    }.getOrDefault(LanProxyConfig())

    fun saveLanProxy(config: LanProxyConfig) {
        val valid = config.validated()
        preferences.edit()
            .putBoolean("lanEnabled", valid.enabled)
            .putInt("lanPort", valid.port)
            .putString("lanUser", valid.username)
            .putString("lanPassword", valid.password)
            .apply()
    }

    fun chain(): ChainSelection = ChainSelection(
        enabled = preferences.getBoolean("chainEnabled", false),
        entryProfileId = preferences.getString("chainEntryId", "").orEmpty(),
        exitProfileId = preferences.getString("chainExitId", "").orEmpty(),
    )

    fun saveChain(selection: ChainSelection) {
        preferences.edit()
            .putBoolean("chainEnabled", selection.enabled)
            .putString("chainEntryId", selection.entryProfileId)
            .putString("chainExitId", selection.exitProfileId)
            .apply()
    }

    fun save(settings: TunnelSettings) {
        preferences.edit().putInt("mtu", settings.mtu)
            .putString("dns4", settings.dns4).putString("dns6", settings.dns6)
            .putBoolean("autoRecover", settings.autoRecover)
            .putBoolean("ipv6", settings.ipv6)
            .putBoolean("vetroffTcpOnly", settings.vetroffTcpOnly)
            .putString("vetroffQuicCongestion", settings.vetroffQuicCongestion)
            .putString("vetroffTcpCongestion", settings.vetroffTcpCongestion)
            .putBoolean("autoBalance", settings.autoBalance)
            .apply()
    }

    fun reset() {
        preferences.edit().clear().apply()
    }
}
