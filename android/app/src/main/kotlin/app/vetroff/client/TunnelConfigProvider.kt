package app.vetroff.client

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle

/** Private same-UID provider in the process owning profile preferences. */
class TunnelConfigProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != "selected") return null
        val app = context ?: return null
        val selected = ProfileStore(app).read().selected?.takeUnless { it.removedFromSubscription } ?: return null
        return TunnelClient.startIntent(app, selected).extras
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        internal fun selected(context: Context): TunnelRequest? = runCatching {
            val uri = Uri.parse("content://${context.packageName}.tunnel-config")
            val extras = context.contentResolver.acquireUnstableContentProviderClient(uri)?.use {
                it.call("selected", null, null)
            } ?: return null
            TunnelRequest.parse(android.content.Intent().putExtras(extras))
        }.getOrNull()
    }
}
