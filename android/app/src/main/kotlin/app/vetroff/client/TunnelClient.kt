package app.vetroff.client

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import app.vetroff.client.core.ConnectionStatus
import app.vetroff.client.core.Profile
import app.vetroff.client.core.TrafficSample

/** Snapshot of the separate VPN process. Profiles and preferences stay in the application process. */
internal object TunnelClient {
    data class Session(val process: Long, val revision: Long)

    var status = ConnectionStatus.IDLE
        private set
    var activeProfileId: String? = null
        private set
    var traffic: TrafficSample? = null
        private set
    private var revision = 0L
    private var process = 0L
    val readySession: Session?
        get() = if (status == ConnectionStatus.READY) Session(process, revision) else null

    fun checkInternet(context: Context, session: Session): ActiveInternetResult {
        val token = Bundle().apply {
            putLong("process", session.process)
            putLong("revision", session.revision)
        }
        val result = call(context, "checkInternet", token) ?: return ActiveInternetResult.Unavailable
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
        val changed = nextRevision != revision || (process != 0L && nextProcess != process)
        revision = nextRevision
        process = nextProcess
        status = ConnectionStatus.entries.firstOrNull { it.name == state.getString("status") } ?: ConnectionStatus.IDLE
        activeProfileId = state.getString("profile")
        traffic = if (state.containsKey("rx")) TrafficSample(state.getLong("rx"), state.getLong("tx"),
            state.getLong("rx_rate", -1).takeIf { it >= 0 }, state.getLong("tx_rate", -1).takeIf { it >= 0 }) else null
        if (previous == ConnectionStatus.STOPPING && status == ConnectionStatus.IDLE && !state.getBoolean("handled")) {
            TunnelLog.add("Процесс VPN завершился при отключении", TunnelLog.Level.ERROR)
        }
        return previous != status || changed
    }

    fun startIntent(context: Context, profile: Profile): Intent {
        val routing = ProfileStore(context).appRouting()
        val tunnel = TunnelSettingsStore(context).read()
        return Intent(context, TunnelService::class.java).putExtra(TunnelService.PROFILE, profile.id)
            .putExtra("protocol", profile.protocol.name).putExtra("link", profile.link)
            .putExtra("include", routing.mode == AppRoutingMode.INCLUDE)
            .putStringArrayListExtra("apps", ArrayList(routing.selection))
            .putExtra("mtu", profile.mtuOverride ?: tunnel.mtu).putExtra("dns4", tunnel.dns4).putExtra("dns6", tunnel.dns6)
            .putExtra("autoRecover", tunnel.autoRecover)
            .putExtra("ipv6", tunnel.ipv6 || profile.protocol == app.vetroff.client.core.Protocol.VETROFF)
    }

    fun logs(context: Context): List<TunnelLog.Entry> {
        val entries = call(context, "logs")?.getStringArrayList("entries").orEmpty().mapNotNull { line ->
            val fields = line.split('\t', limit = 3)
            val level = TunnelLog.Level.entries.firstOrNull { it.name == fields.getOrNull(1) }
            if (fields.size == 3 && level != null) TunnelLog.Entry(fields[0], level, fields[2]) else null
        }
        return (entries + TunnelLog.snapshot()).sortedBy { it.time }.takeLast(60)
    }

    fun clearLogs(context: Context) {
        call(context, "clear")
        TunnelLog.clear()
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
        "checkInternet" -> extras?.let { TunnelService.checkInternet(it) }
        "logs" -> Bundle().apply {
            putStringArrayList("entries", ArrayList(TunnelLog.snapshot().map { "${it.time}\t${it.level.name}\t${it.message}" }))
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
