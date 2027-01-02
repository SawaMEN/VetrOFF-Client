package app.vetroff.client.ui

import android.content.Context
import app.vetroff.client.PrivacySetup
import app.vetroff.client.RouteSnapshot
import app.vetroff.client.core.ConnectionChecks
import app.vetroff.client.core.Inspection
import app.vetroff.client.core.RatePoint
import app.vetroff.client.AppLanguage
import app.vetroff.client.AppLocale
import app.vetroff.client.AppRouting
import app.vetroff.client.AppUpdates
import app.vetroff.client.ChainSelection
import app.vetroff.client.TunnelLog
import app.vetroff.client.TunnelSettings
import app.vetroff.client.core.ConnectionCheckHistory
import app.vetroff.client.core.ConnectionStatus
import app.vetroff.client.core.IpRange
import app.vetroff.client.core.LanProxyConfig
import app.vetroff.client.core.Profile
import app.vetroff.client.core.Profiles
import app.vetroff.client.core.Protocol
import app.vetroff.client.core.ReleaseChannel
import app.vetroff.client.core.ServerOrder
import app.vetroff.client.core.ServerProbeResult
import app.vetroff.client.core.Subscription
import app.vetroff.client.core.SubscriptionImport
import app.vetroff.client.core.SubscriptionInterval
import app.vetroff.client.core.TrafficFilterState
import app.vetroff.client.core.TrafficSample
import org.json.JSONObject
import java.util.Locale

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
}

internal data class ImportPreviewState(
    val additions: List<SubscriptionImport.Entry>,
    val duplicates: Int,
    val unrecognized: Int,
    val limited: Boolean,
)

internal data class ShareTarget(
    val id: String,
    val title: String,
    val data: String,
    val isSubscription: Boolean = false,
)

internal data class ConnectionChoice(val profile: Profile, val automatic: Boolean)

internal data class VetroffUiState(
    val versionName: String = "1.1.0",
    val versionCode: Long = 42L,
    val profiles: Profiles = Profiles(),
    val status: ConnectionStatus = ConnectionStatus.IDLE,
    val launching: Boolean = false,
    val pendingServerSwitch: ConnectionChoice? = null,
    val activeProfileId: String? = null,
    val traffic: TrafficSample? = null,
    val connectedSinceElapsed: Long = 0L,
    val alwaysOn: Boolean = false,
    val lockdown: Boolean = false,
    val appliedParameters: String? = null,
    val vetroffStatusJson: String? = null,
    val udpOversize: Pair<Long, Long>? = null,
    val lanActive: Boolean = false,
    val chainSummary: String? = null,
    val refreshingSubscriptions: Set<String> = emptySet(),
    val readingDocument: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val accent: AccentChoice = AccentChoice.TEAL,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val reduceMotion: Boolean = false,
    val haptics: Boolean = true,
    val dynamicNotification: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val subscriptionsAutoUpdate: Boolean = true,
    val releaseChannel: ReleaseChannel = ReleaseChannel.STABLE,
    val tunnelSettings: TunnelSettings = TunnelSettings.DEFAULT,
    val appRouting: AppRouting = AppRouting(app.vetroff.client.AppRoutingMode.ALL, emptySet(), emptySet()),
    val privacyBackup: PrivacySetup? = null,
    val privacyPending: Boolean = false,
    val excludedRoutes: List<IpRange> = emptyList(),
    val trafficFilters: TrafficFilterState = TrafficFilterState(),
    val lanConfig: LanProxyConfig = LanProxyConfig(),
    val detectedLanIp: String? = null,
    val chain: ChainSelection = ChainSelection(),
    val serverOrder: ServerOrder = ServerOrder.DEFAULT,
    val probeResults: Map<Profile, ServerProbeResult> = emptyMap(),
    val individualProbes: Set<Profile> = emptySet(),
    val testingBatch: Boolean = false,
    val choosingFastest: Boolean = false,
    val probeCompleted: Int = 0,
    val probeTotal: Int = 0,
    val route: RouteSnapshot? = null,
    val checks: ConnectionChecks = ConnectionChecks(),
    val rateHistory: List<RatePoint> = emptyList(),
    val networkStatusText: String = "",
    val session: app.vetroff.client.TunnelClient.Session? = null,
    val access: app.vetroff.client.AccessReport = app.vetroff.client.AccessReport(),
    val networkHandle: Long? = null,
    val checkHistory: List<ConnectionCheckHistory.Entry> = emptyList(),
    val logs: List<TunnelLog.Entry> = emptyList(),
    val logsPaused: Boolean = false,
    val updateResult: AppUpdates.Result? = null,
    val checkingUpdate: Boolean = false,
    val bundledCores: List<Pair<String, String>> = emptyList(),
    val licenses: List<String> = emptyList(),
    val importPreview: ImportPreviewState? = null,
    val shareTarget: ShareTarget? = null,
    val pendingReconnect: ConnectionChoice? = null,
) {
    val vetroffCoreVersion: String?
        get() = bundledCores.firstOrNull { it.first == "VetroffProxy" }?.second?.substringBefore(" · ")
    val busy: Boolean get() = launching || status.isBusy || pendingServerSwitch != null
    val canConfigure: Boolean get() = !busy && !status.isActive
    val editable: Boolean get() = canConfigure && !readingDocument
    val canRefreshSubscriptions get() = profiles.subscriptions.any { it.id !in refreshingSubscriptions }
    val activeOrSelectedProfile: Profile?
        get() = profiles.entries.firstOrNull { it.id == activeProfileId } ?: profiles.selected
    val automatic: Boolean get() = route?.auto ?: tunnelSettings.autoBalance
    fun isSelected(profile: Profile) = !automatic && profile.id == (activeProfileId ?: profiles.selectedId)
    fun isAutomaticGroup(profile: Profile) = automatic && activeOrSelectedProfile?.subscription == profile.subscription
}

internal interface VetroffActions {
    fun toggleConnection()
    fun reconnectActive()
    fun selectProfile(profile: Profile, automatic: Boolean = false)
    fun confirmReconnectSwitch()
    fun dismissReconnectSwitch()
    fun saveManualProfile(existing: Profile?, name: String, protocol: Protocol, link: String)
    fun deleteProfile(profile: Profile)
    fun updateProfileMtu(profile: Profile, mtu: Int?)
    fun updateProfileDns(profile: Profile, dns4: String?, dns6: String?)
    fun updateProfileTls(profile: Profile, sni: String?, pin: String?)
    fun updateProfileBandwidth(profile: Profile, upMbps: Int?, downMbps: Int?)
    fun updateProfileHysteriaOptions(
        profile: Profile,
        fastOpen: Boolean,
        lazy: Boolean,
        hopIntervalSec: Int?,
        disablePmtud: Boolean,
        congestion: String?,
        bbrProfile: String?,
        disableChromeParrot: Boolean,
        disableLossComp: Boolean,
    )
    fun updateProfileNaiveOptions(
        profile: Profile,
        concurrency: Int?,
        noPostQuantum: Boolean,
        extraHeaders: String?,
        hostResolverRules: String?,
        tunnelTimeoutSec: Int?,
        idleTimeoutSec: Int?,
    )
    fun updateProfileMieruOptions(
        profile: Profile,
        multiplexing: String?,
        handshakeMode: String?,
        tcpFragment: Boolean?,
        tcpFragmentTarget: String?,
        lowEntropyMode: String?,
        nonceType: String?,
    )
    fun importFromClipboard()
    fun importFromFile()
    fun launchQrScanner()
    fun importRawText(raw: String)
    fun confirmImportPreview()
    fun dismissImportPreview()
    fun addSubscription(name: String, url: String, autoRefresh: Boolean, interval: SubscriptionInterval)
    fun refreshSubscription(subscription: Subscription)
    fun refreshAllSubscriptions()
    fun toggleSubscriptionAutoRefresh(subscription: Subscription)
    fun setSubscriptionInterval(subscription: Subscription, interval: SubscriptionInterval)
    fun deleteSubscription(subscription: Subscription)
    fun openShare(target: ShareTarget)
    fun dismissShare()
    fun copySensitive(label: String, text: String)
    fun shareText(title: String, text: String)
    fun exportConfigurationToFile(target: ShareTarget)
    fun testServer(profile: Profile)
    fun testServers(profiles: List<Profile>)
    fun setVisibleServers(profiles: List<Profile>)
    fun cancelProbes()
    fun cancelProbe(profile: Profile)
    fun chooseFastestServer(candidates: List<Profile>)
    fun setServerOrder(order: ServerOrder)
    fun setThemeMode(mode: ThemeMode)
    fun setAccent(accent: AccentChoice)
    fun setLanguage(language: AppLanguage)
    fun setReduceMotion(enabled: Boolean)
    fun setHaptics(enabled: Boolean)
    fun setDynamicNotification(enabled: Boolean)
    fun openNotificationSettings()
    fun setSubscriptionsAutoUpdate(enabled: Boolean)
    fun setReleaseChannel(channel: ReleaseChannel)
    fun saveTunnelSettings(settings: TunnelSettings)
    fun saveAppRouting(routing: AppRouting, toastMessage: String? = null)
    fun saveExcludedRoutes(ranges: List<IpRange>)
    fun saveTrafficFilters(filters: TrafficFilterState)
    fun saveLanConfig(config: LanProxyConfig)
    fun refreshLanIp()
    fun saveChain(selection: ChainSelection)
    fun updatePrivacy(restore: Boolean)
    fun openAndroidVpnSettings()
    fun exportProfilesBackup()
    fun restoreProfilesBackup()
    fun exportAppRoutingBackup()
    fun restoreAppRoutingBackup()
    fun exportSettingsBackup(includeSecrets: Boolean)
    fun importSettingsBackup()
    fun exportSettingsToClipboard(includeSecrets: Boolean)
    fun importSettingsFromClipboard()
    fun openBatterySettings()
    fun resetAllSettings()
    fun inspect(kind: Inspection)
    fun clearCheckHistory()
    fun shareDiagnosticReport()
    fun toggleLogsPaused()
    fun clearLogs()
    fun shareLogs(text: String)
    fun exportLogs(text: String)
    fun checkForUpdates()
    fun openUrl(url: String)
    fun readLicense(name: String): String?
    fun toast(message: String)
}

internal fun formatBytes(bytes: Long, ru: Boolean): String {
    var current = bytes.toDouble().coerceAtLeast(0.0)
    val units = if (ru) listOf("Б", "КБ", "МБ", "ГБ", "ТБ") else listOf("B", "KB", "MB", "GB", "TB")
    var idx = 0
    while (current >= 1024.0 && idx < units.lastIndex) {
        current /= 1024.0
        idx++
    }
    val num = if (idx == 0) bytes.toString() else String.format(Locale.getDefault(), "%.1f", current)
    return "$num ${units[idx]}"
}

internal fun tr(context: Context, ru: String, en: String): String = AppLocale.tr(context, ru, en)
