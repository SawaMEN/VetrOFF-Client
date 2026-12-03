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
                item.getString("link"), item.optString("subscription"))
        },
        selectedId = preferences.getString("selected", "").orEmpty(),
        subscriptions = readList("subscriptions") { item ->
            Subscription(item.getString("id"), item.getString("name"), item.getString("url"))
        },
    )

    fun update(transform: (Profiles) -> Profiles) {
        val updated = transform(read())
        val profiles = JSONArray(updated.entries.map { profile ->
            JSONObject().put("id", profile.id).put("name", profile.name)
                .put("protocol", profile.protocol.name).put("link", profile.link)
                .put("subscription", profile.subscription)
        })
        val sources = JSONArray(updated.subscriptions.map {
            JSONObject().put("id", it.id).put("name", it.name).put("url", it.url)
        })
        preferences.edit().putString("items", profiles.toString()).putString("selected", updated.selectedId)
            .putString("subscriptions", sources.toString()).apply()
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
