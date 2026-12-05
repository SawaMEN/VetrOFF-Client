package app.vetroff.client.core

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

object ProfileBackup {
    const val MAX_BYTES = 16 * 1024 * 1024
    private const val FORMAT = "vetroff-client-profiles"
    private const val VERSION = 1

    fun encode(profiles: Profiles): ByteArray {
        val state = profiles.pruneRemovedProfiles()
        val document = JSONObject().put("format", FORMAT).put("version", VERSION)
            .put("selected", state.selectedId)
            .put("items", ProfileJson.writeProfiles(state.entries))
            .put("subscriptions", ProfileJson.writeSubscriptions(state.subscriptions))
            .toString().toByteArray(Charsets.UTF_8)
        require(document.size <= MAX_BYTES) { "Profile backup is too large" }
        return document
    }

    fun decode(document: String): Profiles {
        val backup = JSONObject(document.removePrefix("\uFEFF"))
        if (backup.getString("format") != FORMAT || backup.get("version") != VERSION) {
            throw JSONException("Unsupported profile backup format")
        }
        val profiles = ProfileJson.readProfiles(backup.getJSONArray("items"), strict = true)
        val subscriptions = ProfileJson.readSubscriptions(backup.getJSONArray("subscriptions"))
        val selected = backup.getString("selected")
        val profileIds = profiles.mapTo(mutableSetOf()) { it.id }
        val subscriptionIds = subscriptions.mapTo(mutableSetOf()) { it.id }
        if (profileIds.size != profiles.size || subscriptionIds.size != subscriptions.size ||
            subscriptions.any { it.id.isEmpty() || !SubscriptionImport.acceptsUrl(it.url) } ||
            profiles.any { it.id.isEmpty() || !it.protocol.accepts(it.link) ||
                (it.subscription.isNotEmpty() && it.subscription !in subscriptionIds) } ||
            (selected.isNotEmpty() && selected !in profileIds)
        ) {
            throw JSONException("Invalid profiles or subscriptions in backup")
        }
        return Profiles(profiles, selected, subscriptions).pruneRemovedProfiles()
    }
}

object ProfileJson {
    fun readProfiles(items: JSONArray, strict: Boolean = false): List<Profile> = read(items) { item ->
        val protocolName = item.optString("protocol")
        val protocol = if (strict) {
            Protocol.entries.firstOrNull { it.name == protocolName } ?: throw JSONException("Unknown protocol")
        } else {
            Protocol.stored(protocolName)
        }
        val rawMtu = item.opt("mtuOverride")
        val mtu = if (rawMtu is Int && rawMtu in 1280..1500) rawMtu else null
        if (strict && rawMtu != null && rawMtu != JSONObject.NULL && mtu == null) {
            throw JSONException("Invalid profile MTU")
        }
        Profile(item.getString("id"), item.getString("name"), protocol, item.getString("link"),
            item.optString("subscription"), item.optBoolean("removedFromSubscription"), mtu)
    }

    fun readSubscriptions(items: JSONArray): List<Subscription> = read(items) { item ->
        val usage = item.optJSONObject("usage")?.let {
            SubscriptionUsage.of(it.optLong("upload", -1), it.optLong("download", -1),
                it.optLong("total", -1), it.optLong("expire", -1))
        }
        Subscription(item.getString("id"), item.getString("name"), item.getString("url"),
            item.optLong("lastAttemptMillis"), item.optLong("lastSuccessMillis"), item.optBoolean("refreshFailed"),
            item.optBoolean("autoRefresh", true), usage, SubscriptionInterval.fromHours(item.optInt("intervalHours")))
    }

    fun writeProfiles(items: List<Profile>): JSONArray = JSONArray(items.map {
        JSONObject().put("id", it.id).put("name", it.name).put("protocol", it.protocol.name)
            .put("link", it.link).put("subscription", it.subscription)
            .put("removedFromSubscription", it.removedFromSubscription)
            .put("mtuOverride", it.mtuOverride)
    })

    fun writeSubscriptions(items: List<Subscription>): JSONArray = JSONArray(items.map {
        JSONObject().put("id", it.id).put("name", it.name).put("url", it.url).put("autoRefresh", it.autoRefresh)
            .put("lastAttemptMillis", it.lastAttemptMillis).put("lastSuccessMillis", it.lastSuccessMillis)
            .put("refreshFailed", it.refreshFailed).put("intervalHours", it.interval.hours)
            .put("usage", it.usage?.let { usage ->
                JSONObject().put("upload", usage.uploadBytes).put("download", usage.downloadBytes)
                    .put("total", usage.totalBytes).put("expire", usage.expiresAtSeconds)
            })
    })

    private fun <T> read(items: JSONArray, decode: (JSONObject) -> T): List<T> =
        List(items.length()) { decode(items.getJSONObject(it)) }
}
