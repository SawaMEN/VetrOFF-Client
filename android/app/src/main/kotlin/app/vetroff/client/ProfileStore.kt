package app.vetroff.client

import android.content.Context
import app.vetroff.client.core.AppRouting
import app.vetroff.client.core.AppRoutingMode
import app.vetroff.client.core.ProfileJson
import app.vetroff.client.core.Profiles
import org.json.JSONArray
import org.json.JSONException

internal class ProfileStore(context: Context) {
    private val preferences = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)

    fun read(): Profiles = Profiles(
        entries = readList("items") { ProfileJson.readProfiles(it) },
        selectedId = preferences.getString("selected", "").orEmpty(),
        subscriptions = readList("subscriptions", ProfileJson::readSubscriptions),
    )

    fun update(transform: (Profiles) -> Profiles): Boolean {
        val previous = read()
        val updated = transform(previous)
        if (updated == previous) return false
        val profiles = ProfileJson.writeProfiles(updated.entries)
        val sources = ProfileJson.writeSubscriptions(updated.subscriptions)
        preferences.edit().putString("items", profiles.toString()).putString("selected", updated.selectedId)
            .putString("subscriptions", sources.toString()).apply()
        return true
    }

    fun appRouting(): AppRouting {
        val excluded = preferences.getStringSet("bypassApps", emptySet()).orEmpty().toSet()
        val included = preferences.getStringSet("vpnApps", emptySet()).orEmpty().toSet()
        val savedMode = preferences.getString("appRoutingMode", null)
        val mode = AppRoutingMode.entries.firstOrNull { it.name == savedMode }
            ?: if (excluded.isEmpty()) AppRoutingMode.ALL else AppRoutingMode.EXCLUDE
        return AppRouting(mode, included, excluded)
    }

    fun setAppRouting(routing: AppRouting) {
        preferences.edit().putString("appRoutingMode", routing.mode.name)
            .putStringSet("vpnApps", routing.included.toSet())
            .putStringSet("bypassApps", routing.excluded.toSet()).apply()
    }

    private fun <T> readList(key: String, decode: (JSONArray) -> List<T>): List<T> = try {
        decode(JSONArray(preferences.getString(key, "[]")))
    } catch (_: JSONException) {
        emptyList()
    }
}
