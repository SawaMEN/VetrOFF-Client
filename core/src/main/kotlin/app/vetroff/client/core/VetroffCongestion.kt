package app.vetroff.client.core

import org.json.JSONArray

/** Local sender choices. A global setting must also work when auto-balance changes links. */
object VetroffCongestion {
    private val tcp = setOf("auto", "bbr", "bbr3", "cubic", "reno", "vegas", "westwood", "htcp")
    private val common = setOf("auto", "newreno", "bbr", "bbr-conservative", "bbr-aggressive", "vegas")
    private val neqo = setOf("cubic", "cubic-hystart", "cubic-search", "newreno-hystart", "newreno-search")
    private val rate = Regex("brutal(?:-fixed)?:([1-9][0-9]{0,3}|10000)")

    fun tcp(value: String?) = value?.takeIf { it in tcp } ?: "auto"
    fun quic(value: String?) = value?.takeIf { it in common || it in neqo || rate.matches(it) } ?: "auto"

    data class Choice(val id: String, val transport: String, val title: String, val description: String,
                      val tip: String, val available: Boolean, val requiresRate: Boolean)

    // The local AAR probes TCP support. Prague requires ECN on an unwrapped socket.
    fun choices(json: String, go: Boolean): List<Choice> {
        val entries = JSONArray(json)
        return List(entries.length()) { index ->
            val item = entries.getJSONObject(index)
            val id = item.getString("id")
            val kind = item.getString("transport")
            val supported = kind == "tcp" || (id != "prague" && !(go && id in neqo))
            Choice(id, kind, item.getString("name"), item.getString("description"),
                item.getString("recommendation"), supported && item.optBoolean("available"),
                item.optBoolean("requires_mbps"))
        }
    }

    data class Selection(val tcp: String = "auto", val quic: String = "auto", val unavailable: Boolean = false)

    fun resolve(fields: ProfileForm.VetroffFields?, tcp: String, quic: String, choices: List<Choice>): Selection {
        if (fields == null) return Selection(unavailable = tcp != "auto" || quic != "auto")
        val h3 = fields.transport in setOf("h3-connect", "h3-post")
        val reality = fields.security == "reality" || fields.realityJson.isNotBlank()
        val h2Fallback = fields.h3Fallback == "h2" ||
            (fields.h3Fallback.isEmpty() && !reality && fields.tlsBackend != "go")
        var unavailable = false
        fun resolveOne(kind: String, value: String): String {
            if (value == "auto") return value
            if (choices.any { it.transport == kind && it.id == value.substringBefore(':') && it.available }) return value
            unavailable = true
            return "auto"
        }
        val localTCP = if (!h3 || h2Fallback) resolveOne("tcp", tcp(tcp)) else "auto"
        val localQUIC = if (h3 || fields.transport == "vat") resolveOne("quic", quic(quic)) else "auto"
        return Selection(localTCP, localQUIC, unavailable)
    }
}
