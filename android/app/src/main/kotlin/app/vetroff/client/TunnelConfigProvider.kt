package app.vetroff.client

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import app.vetroff.client.core.AutoBalance

/** Private same-UID provider in the process owning profile preferences. */
class TunnelConfigProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val app = context ?: return null
        val state = ProfileStore(app).read()
        val profile = when (method) {
            "selected" -> TunnelSettingsStore(app).startProfile(state)
            "candidate" -> state.entries.firstOrNull { it.id == arg }
            "pool" -> {
                val current = state.entries.firstOrNull { it.id == arg } ?: return null
                val store = TunnelSettingsStore(app)
                val chain = store.chain()
                val exit = if (chain.enabled) {
                    state.entries.firstOrNull { it.id == chain.exitProfileId && !it.removedFromSubscription } ?: return null
                } else null
                val ids = AutoBalance.candidates(state.entries, current, exit,
                    store.effectiveDnsFilterRules().isNotBlank(), store.lanProxy().enabled, !store.read().ipv6)
                return Bundle().apply { putStringArrayList("ids", ArrayList(ids)) }
            }
            else -> null
        }?.takeUnless { it.removedFromSubscription } ?: return null
        return TunnelClient.startIntent(app, profile).extras
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        private fun call(context: Context, method: String, arg: String?): Bundle? = runCatching {
            val uri = Uri.parse("content://${context.packageName}.tunnel-config")
            context.contentResolver.acquireUnstableContentProviderClient(uri)?.use { it.call(method, arg, null) }
        }.getOrNull()

        internal fun selected(context: Context): TunnelRequest? =
            call(context, "selected", null)?.let { TunnelRequest.parse(android.content.Intent().putExtras(it)) }

        // Only IDs cross Binder in bulk. Fetch a fresh, validated start request for each bounded probe.
        internal fun pool(context: Context, currentId: String): List<String> =
            call(context, "pool", currentId)?.getStringArrayList("ids").orEmpty()

        internal fun candidate(context: Context, id: String, current: TunnelRequest): TunnelRequest? {
            val extras = call(context, "candidate", id) ?: return null
            val next = TunnelRequest.parse(android.content.Intent().putExtras(extras)) ?: return null
            return next.takeIf {
                it.settings.autoBalance && it.profile.id == id &&
                    it.profile.subscription == current.profile.subscription && it.chainExit == current.chainExit &&
                    it.include == current.include && it.apps.toSet() == current.apps.toSet() && it.excludedRoutes == current.excludedRoutes &&
                    it.dnsFilterRules == current.dnsFilterRules && it.lanConfig == current.lanConfig
            }
        }
    }
}
