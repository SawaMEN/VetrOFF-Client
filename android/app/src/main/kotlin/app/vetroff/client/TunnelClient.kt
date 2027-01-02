package app.vetroff.client

import app.vetroff.client.core.AuditOptions
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import app.vetroff.client.core.ChainConfig
import app.vetroff.client.core.ConnectionStatus
import app.vetroff.client.core.HysteriaTls
import app.vetroff.client.core.Profile
import app.vetroff.client.core.Inspection
import app.vetroff.client.core.RatePoint
import app.vetroff.client.core.Protocol
import app.vetroff.client.core.TrafficSample

/** Snapshot of the separate VPN process. Profiles and preferences stay in the application process. */
internal object TunnelClient {
    data class Session(val process: Long, val revision: Long)

    var status = ConnectionStatus.IDLE
        private set
    var activeProfileId: String? = null
        private set
    data class RouteLatency(val sampledAt: Long, val millis: Long)
    var routeLatencies = emptyMap<String, RouteLatency>()
        private set
    var access = AccessReport()
        private set
    var route: RouteSnapshot? = null
        private set
    var rateHistory: List<RatePoint> = emptyList()
        private set
    var traffic: TrafficSample? = null
        private set
    var alwaysOn = false
        private set
    var lockdown = false
        private set
    var appliedParameters: String? = null
        private set
    var connectedSinceElapsed: Long = 0L
        private set
    var vetroffStatusJson: String? = null
        private set
    var udpOversize: Pair<Long, Long>? = null
        private set
    var lanActive: Boolean = false
        private set
    var chainSummary: String? = null
        private set
    private var revision = 0L
    private var process = 0L
    val readySession: Session?
        get() = if (status == ConnectionStatus.READY) Session(process, revision) else null

    private fun Session.token() = Bundle().also {
        it.putLong("process", process)
        it.putLong("revision", revision)
    }

    fun audit(context: Context, session: Session, key: String): String? =
        call(context, "audit", session.token().apply { putString("key", key) })?.getString("result")

    fun inspect(context: Context, session: Session, kind: Inspection): String? =
        call(context, "inspect", session.token().apply { putString("kind", kind.name) })?.getString("result")

    fun checkInternet(context: Context, session: Session): ActiveInternetResult {
        val result = call(context, "checkInternet", session.token()) ?: return ActiveInternetResult.Unavailable
        return when {
            result.getBoolean("unavailable") -> ActiveInternetResult.Unavailable
            result.containsKey("millis") -> ActiveInternetResult.Success(result.getLong("millis"))
            else -> ActiveInternetResult.Failed
        }
    }

    fun refresh(context: Context): Boolean {
        val state = call(context, "state") ?: return false
        val previous = status
        val nextRevision = state.getLong("revision")
        val nextProcess = state.getLong("process")
        val nextAlwaysOn = state.getBoolean("alwaysOn")
        val nextLockdown = state.getBoolean("lockdown")
        val changed = nextRevision != revision || (process != 0L && nextProcess != process) ||
            alwaysOn != nextAlwaysOn || lockdown != nextLockdown
        alwaysOn = nextAlwaysOn
        lockdown = nextLockdown
        revision = nextRevision
        process = nextProcess
        status = ConnectionStatus.entries.firstOrNull { it.name == state.getString("status") } ?: ConnectionStatus.IDLE
        access = AccessReport.read(state.getBundle("access"))
        activeProfileId = state.getString("profile")
        if (changed || previous != status) route = state.getBundle("route")?.let(::RouteSnapshot)
        rateHistory = state.getLongArray("rates")?.let { points ->
            List(points.size / 3) { i -> RatePoint(points[3 * i], points[3 * i + 1], points[3 * i + 2]) }
        }.orEmpty()
        routeLatencies = state.getBundle("latencies")?.let { values ->
            values.keySet().associateWith { key ->
                val pair = checkNotNull(values.getLongArray(key))
                RouteLatency(pair[0], pair[1])
            }
        }.orEmpty()
        appliedParameters = state.getString("appliedParameters")
        connectedSinceElapsed = state.getLong("connectedSince", 0L)
        vetroffStatusJson = state.getString("vetroffStatus")
        udpOversize = state.getLongArray("vetroffOversize")?.takeIf { it.size == 2 }?.let { it[0] to it[1] }
        lanActive = state.getBoolean("lanActive", false)
        chainSummary = state.getString("chainSummary")
        traffic = if (state.containsKey("rx")) TrafficSample(state.getLong("rx"), state.getLong("tx"),
            state.getLong("rx_rate", -1).takeIf { it >= 0 }, state.getLong("tx_rate", -1).takeIf { it >= 0 }) else null
        if (previous == ConnectionStatus.STOPPING && status == ConnectionStatus.IDLE && !state.getBoolean("handled")) {
            TunnelLog.add("Процесс VPN завершился при отключении", TunnelLog.Level.ERROR, TunnelLog.Source.VPN)
        }
        return previous != status || changed
    }

    fun startIntent(context: Context, profile: Profile): Intent {
        val profileStore = ProfileStore(context)
        val routing = profileStore.appRouting()
        val store = TunnelSettingsStore(context)
        val tunnel = store.read()
        val lan = store.lanProxy()
        val displayPrefs = context.getSharedPreferences("display", Context.MODE_PRIVATE)
        val dynamicNotification = displayPrefs.getBoolean("dynamicNotification", true)
        val (dns4, dns6) = profile.effectiveDns(tunnel.dns4, tunnel.dns6)
        val chain = store.chain()
        val allProfiles = profileStore.read().entries
        val resolvedExit = if (chain.enabled) {
            val exitCandidate = allProfiles.firstOrNull { it.id == chain.exitProfileId }
            if (exitCandidate != null && ChainConfig.canChain(profile, exitCandidate)) exitCandidate else null
        } else null
        val effectiveProtocol = resolvedExit?.protocol ?: profile.protocol
        return Intent(context, TunnelService::class.java)
            .putExtra(TunnelService.PROFILE, profile.id)
            .putExtra("profileName", profile.name)
            .putExtra("protocol", profile.protocol.name)
            .putExtra("link", if (profile.protocol == Protocol.VETROFF) profile.link.substringBefore('#') else HysteriaTls.effectiveLink(profile))
            .putExtra("subscriptionId", profile.subscription)
            .putExtra("chainEnabled", chain.enabled)
            .putExtra("autoBalance", tunnel.autoBalance)
            .putExtra("hy2UpMbps", profile.hysteriaUpMbps ?: 0)
            .putExtra("hy2DownMbps", profile.hysteriaDownMbps ?: 0)
            .putExtra("hy2FastOpen", profile.hysteriaFastOpen)
            .putExtra("hy2Lazy", profile.hysteriaLazy)
            .putExtra("hy2HopSec", profile.hysteriaHopIntervalSec ?: 0)
            .putExtra("hy2DisablePmtud", profile.hysteriaDisablePmtud)
            .putExtra("hy2Congestion", profile.hysteriaCongestion.orEmpty())
            .putExtra("hy2BbrProfile", profile.hysteriaBbrProfile.orEmpty())
            .putExtra("hy2DisableChromeParrot", profile.hysteriaDisableChromeParrot)
            .putExtra("hy2DisableLossComp", profile.hysteriaDisableLossComp)
            .putExtra("naiveConc", profile.naiveConcurrency ?: 0)
            .putExtra("naiveNoPq", profile.naiveNoPostQuantum)
            .putExtra("naiveHeaders", profile.naiveExtraHeaders.orEmpty())
            .putExtra("naiveResolverRules", profile.naiveHostResolverRules.orEmpty())
            .putExtra("naiveTunnelTimeout", profile.naiveTunnelTimeoutSec ?: 0)
            .putExtra("naiveIdleTimeout", profile.naiveIdleTimeoutSec ?: 0)
            .putExtra("mieruMux", profile.mieruMultiplexing.orEmpty())
            .putExtra("mieruHandshake", profile.mieruHandshakeMode.orEmpty())
            .putExtra("mieruTcpFragment", profile.mieruTcpFragment?.let { if (it) 1 else 0 } ?: -1)
            .putExtra("mieruTcpFragmentTarget", profile.mieruTcpFragmentTarget.orEmpty())
            .putExtra("mieruLowEntropyMode", profile.mieruLowEntropyMode.orEmpty())
            .putExtra("mieruNonceType", profile.mieruNonceType.orEmpty())
            .putExtra("include", routing.mode == AppRoutingMode.INCLUDE)
            .putStringArrayListExtra("apps", ArrayList(routing.selection))
            .putExtra("mtu", profile.mtuOverride ?: tunnel.mtu)
            .putExtra("dns4", dns4)
            .putExtra("dns6", dns6)
            .putExtra("autoRecover", tunnel.autoRecover)
            .putExtra("vetroffTcpOnly", tunnel.vetroffTcpOnly)
            .putExtra("vetroffQuicCongestion", tunnel.vetroffQuicCongestion)
            .putExtra("vetroffTcpCongestion", tunnel.vetroffTcpCongestion)
            .putExtra("dnsFilterRules", store.effectiveDnsFilterRules())
            .putStringArrayListExtra("excludedRoutes", ArrayList(store.excludedRoutes().map { it.toString() }))
            .putExtra("ipv6", tunnel.ipv6 || effectiveProtocol == Protocol.VETROFF)
            .putExtra("lanEnabled", lan.enabled)
            .putExtra("lanPort", lan.port)
            .putExtra("lanUser", lan.username)
            .putExtra("lanPassword", lan.password)
            .putExtra("dynamicNotification", dynamicNotification)
            .putExtra(AuditOptions.KEY, displayPrefs.getString(AuditOptions.KEY, null))
            .apply {
                if (resolvedExit != null) {
                    putExtra("chainExitId", resolvedExit.id)
                    putExtra("chainExitName", resolvedExit.name)
                    putExtra("chainExitProtocol", resolvedExit.protocol.name)
                    putExtra("chainExitLink", resolvedExit.link)
                    putExtra("chainExitMieruMux", resolvedExit.mieruMultiplexing.orEmpty())
                    putExtra("chainExitMieruHandshake", resolvedExit.mieruHandshakeMode.orEmpty())
                    putExtra("chainExitMieruTcpFragment", resolvedExit.mieruTcpFragment?.let { if (it) 1 else 0 } ?: -1)
                    putExtra("chainExitMieruTcpFragmentTarget", resolvedExit.mieruTcpFragmentTarget.orEmpty())
                    putExtra("chainExitMieruLowEntropyMode", resolvedExit.mieruLowEntropyMode.orEmpty())
                    putExtra("chainExitMieruNonceType", resolvedExit.mieruNonceType.orEmpty())
                }
            }
    }

    private var logRevision = -1L
    private var logProcess = Long.MIN_VALUE
    private var remoteLog = emptyList<TunnelLog.Entry>()
    private var localLogRevision = -1L
    private var combinedLog = emptyList<TunnelLog.Entry>()

    fun logs(context: Context): List<TunnelLog.Entry> {
        val response = call(context, "logs", Bundle().apply {
            putLong("revision", logRevision)
            putLong("process", logProcess)
        })
        var changed = false
        if (response != null && response.containsKey("entries")) {
            remoteLog = response.getStringArrayList("entries").orEmpty().mapNotNull { line ->
                val fields = line.split('\t', limit = 4)
                val level = TunnelLog.Level.entries.firstOrNull { it.name == fields.getOrNull(1) }
                val source = TunnelLog.Source.entries.firstOrNull { it.name == fields.getOrNull(2) }
                if (fields.size == 4 && level != null && source != null) {
                    TunnelLog.Entry(fields[0], level, source, fields[3])
                } else null
            }
            logRevision = response.getLong("revision", -1)
            logProcess = response.getLong("process", Long.MIN_VALUE)
            changed = true
        }
        val (localRevision, localEntries) = TunnelLog.snapshotSince(if (changed) -1 else localLogRevision)
        if (localEntries != null) {
            localLogRevision = localRevision
            combinedLog = (remoteLog + localEntries).sortedBy { it.time }.takeLast(300)
        }
        return combinedLog
    }

    fun clearLogs(context: Context) {
        call(context, "clear")
        TunnelLog.clear()
        logRevision = -1L
        logProcess = Long.MIN_VALUE
        remoteLog = emptyList()
        localLogRevision = -1L
        combinedLog = emptyList()
    }

    private fun call(context: Context, method: String, extras: Bundle? = null): Bundle? = runCatching {
        val uri = Uri.parse("content://${context.packageName}.tunnel-state")
        context.contentResolver.acquireUnstableContentProviderClient(uri)?.use { provider ->
            provider.call(method, null, extras)
        }
    }.getOrNull()
}

class TunnelStateProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? = when (method) {
        "state" -> TunnelService.snapshot()
        "audit" -> extras?.let { token ->
            val key = token.getString("key")?.takeIf(AuditRequests::permitted) ?: return@let null
            TunnelService.checkInternet(token, auditKey = key)
        }
        "checkInternet" -> extras?.let { TunnelService.checkInternet(it) }
        "inspect" -> extras?.let { token ->
            val kind = Inspection.entries.firstOrNull { it.name == token.getString("kind") }
            kind?.let { TunnelService.checkInternet(token, it) }
        }
        "logs" -> Bundle().apply {
            val process = TunnelService.snapshot().getLong("process")
            val known = if (extras != null && extras.getLong("process") == process) extras.getLong("revision", -1) else -1L
            val (revision, entries) = TunnelLog.snapshotSince(known)
            putLong("process", process)
            putLong("revision", revision)
            entries?.let { rows ->
                putStringArrayList("entries", ArrayList(rows.map { "${it.time}\t${it.level.name}\t${it.source.name}\t${it.message}" }))
            }
        }
        "clear" -> Bundle().also { TunnelLog.clear() }
        else -> null
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
