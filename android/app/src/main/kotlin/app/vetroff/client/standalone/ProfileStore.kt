package app.vetroff.client.standalone

import android.content.Context
import app.vetroff.client.core.Profile
import app.vetroff.client.core.Profiles
import app.vetroff.client.core.Protocol
import app.vetroff.client.core.Subscription
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal class ProfileStore(context: Context) {
    private val preferences = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)

    fun read(): Profiles = Profiles(
        entries = readList("items") { item ->
            Profile(item.getString("id"), item.getString("name"), Protocol.stored(item.optString("protocol")),
                item.getString("link"), item.optString("subscription"), item.optBoolean("removedFromSubscription"))
        },
        selectedId = preferences.getString("selected", "").orEmpty(),
        subscriptions = readList("subscriptions") { item ->
            Subscription(item.getString("id"), item.getString("name"), item.getString("url"),
                item.optLong("lastAttemptMillis"), item.optLong("lastSuccessMillis"), item.optBoolean("refreshFailed"),
                item.optBoolean("autoRefresh", true))
        },
    )

    fun update(transform: (Profiles) -> Profiles): Boolean {
        val previous = read()
        val updated = transform(previous)
        if (updated == previous) return false
        val profiles = JSONArray(updated.entries.map { profile ->
            JSONObject().put("id", profile.id).put("name", profile.name)
                .put("protocol", profile.protocol.name).put("link", profile.link)
                .put("subscription", profile.subscription).put("removedFromSubscription", profile.removedFromSubscription)
        })
        val sources = JSONArray(updated.subscriptions.map {
            JSONObject().put("id", it.id).put("name", it.name).put("url", it.url)
                .put("lastAttemptMillis", it.lastAttemptMillis).put("lastSuccessMillis", it.lastSuccessMillis)
                .put("refreshFailed", it.refreshFailed).put("autoRefresh", it.autoRefresh)
        })
        preferences.edit().putString("items", profiles.toString()).putString("selected", updated.selectedId)
            .putString("subscriptions", sources.toString()).apply()
        return true
    }

    fun bypassPackages(): Set<String> = preferences.getStringSet("bypassApps", emptySet()).orEmpty().toSet()

    fun setBypassPackages(packages: Set<String>) {
        preferences.edit().putStringSet("bypassApps", packages.toSet()).apply()
    }

    private fun <T> readList(key: String, decode: (JSONObject) -> T): List<T> = try {
        val list = JSONArray(preferences.getString(key, "[]"))
        List(list.length()) { decode(list.getJSONObject(it)) }
    } catch (_: JSONException) {
        emptyList()
    }
}
