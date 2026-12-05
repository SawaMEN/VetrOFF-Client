package app.vetroff.client.core

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

object ConnectionCheckHistory {
    const val LIMIT = 20
    enum class Scope { ACTIVE, PROFILE }
    enum class Outcome { SUCCESS, FAILED, UNAVAILABLE }

    data class Entry(
        val timestamp: Long,
        val protocol: Protocol,
        val scope: Scope,
        val outcome: Outcome,
        val millis: Long? = null,
    )

    fun decode(value: String): List<Entry> {
        val rows = try {
            JSONArray(value)
        } catch (_: JSONException) {
            return emptyList()
        }
        return (0 until minOf(rows.length(), LIMIT)).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val protocol = Protocol.entries.firstOrNull { it.name == row.optString("protocol") } ?: return@mapNotNull null
            val scope = Scope.entries.firstOrNull { it.name == row.optString("scope") } ?: return@mapNotNull null
            val outcome = Outcome.entries.firstOrNull { it.name == row.optString("outcome") } ?: return@mapNotNull null
            val timestamp = row.optLong("time").takeIf { it > 0 } ?: return@mapNotNull null
            val millis = row.optLong("millis").takeIf { it > 0 && outcome == Outcome.SUCCESS }
            if (outcome == Outcome.SUCCESS && millis == null) return@mapNotNull null
            Entry(timestamp, protocol, scope, outcome, millis)
        }
    }

    fun encode(entries: List<Entry>): String = JSONArray().apply {
        entries.take(LIMIT).forEach {
            put(JSONObject().put("time", it.timestamp).put("protocol", it.protocol.name)
                .put("scope", it.scope.name).put("outcome", it.outcome.name).put("millis", it.millis))
        }
    }.toString()
}
