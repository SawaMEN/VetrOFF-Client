package app.vetroff.client.core

import org.json.JSONObject

/**
 * Aggregate payload counters published by the VetroffProxy TUN AAR (Session.trafficJSON, v0.1.6+).
 * Only the four disjoint transport families are summed; dns53 and udp443 are subsets and are ignored.
 */
object VetroffTraffic {
    private val families = listOf("tcp4", "tcp6", "udp4", "udp6")

    /** Returns (received, sent) bytes, or null when the document is missing or malformed. */
    fun totals(json: String?): Pair<Long, Long>? {
        if (json.isNullOrBlank() || json.length > 16384) return null
        return runCatching {
            val root = JSONObject(json)
            var received = 0L
            var sent = 0L
            var found = false
            for (family in families) {
                val pair = root.optJSONObject(family) ?: continue
                val rx = pair.optLong("rx", -1)
                val tx = pair.optLong("tx", -1)
                if (rx < 0 || tx < 0) return null
                received = Math.addExact(received, rx)
                sent = Math.addExact(sent, tx)
                found = true
            }
            if (found) received to sent else null
        }.getOrNull()
    }
}
