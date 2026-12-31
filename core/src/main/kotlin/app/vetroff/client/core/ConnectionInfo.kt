package app.vetroff.client.core

import org.json.JSONObject

/** Only the fields shown to the user. Never persist or export an inspection. */
data class ExitInfo(val ip: String, val country: String?, val city: String?, val network: String?, val asn: Long?) {
    val maskedIp: String get() = if (':' in ip) "••••:••••:••••" else "•••.•••.•••.•••"

    companion object {
        fun parse(json: String?): ExitInfo? = runCatching {
            if (json.isNullOrBlank() || json.length > 16384) return null
            val obj = JSONObject(json)
            val ip = obj.getString("clientIp")
            if (!DnsAddress.valid(ip, ':' in ip) || IpRange.numeric(ip)?.isSiteLocalAddress != false) return null
            fun field(key: String) = (obj.opt(key) as? String)?.trim()?.takeIf {
                it.length in 1..96 && it.none { c -> c.isISOControl() || c.category == CharCategory.FORMAT }
            }
            ExitInfo(ip, field("country")?.takeIf { it.matches(Regex("[A-Z]{2}")) },
                field("city"), field("asOrganization"), obj.optLong("asn").takeIf { it in 1..4294967295L })
        }.getOrNull()
    }
}

enum class Inspection { EXIT, DOWNLOAD, UPLOAD }

data class ConnectionChecks(
    val running: List<Inspection> = emptyList(),
    val failed: Set<Inspection> = emptySet(),
    val exit: ExitInfo? = null,
    val download: Long? = null,
    val upload: Long? = null,
) {
    fun start(kind: Inspection) = if (kind in running) this else
        copy(running = running + kind, failed = failed - kind)

    // The two transfers share one worker to avoid measuring competing transfers.
    fun queued(kind: Inspection) = kind != Inspection.EXIT && kind in running &&
        running.firstOrNull { it != Inspection.EXIT } != kind

    fun finish(kind: Inspection, raw: String?): ConnectionChecks {
        if (kind !in running) return this
        val rate = raw?.toLongOrNull()?.takeIf { it > 0 }
        val value = when (kind) {
            Inspection.EXIT -> copy(exit = ExitInfo.parse(raw))
            Inspection.DOWNLOAD -> copy(download = rate)
            Inspection.UPLOAD -> copy(upload = rate)
        }
        val success = if (kind == Inspection.EXIT) value.exit != null else rate != null
        return value.copy(running = running - kind, failed = if (success) failed - kind else failed + kind)
    }
}

/** A sliding minute of actual samples, timestamped by the VPN worker, in bytes/s. */
data class RatePoint(val elapsed: Long, val down: Long, val up: Long)

fun List<RatePoint>.appendSample(now: Long, sample: TrafficSample): List<RatePoint> {
    val down = sample.receivedPerSecond ?: return emptyList()
    val up = sample.sentPerSecond ?: return emptyList()
    val last = lastOrNull()?.elapsed
    val recent = if (last == null || now <= last || now - last > 4000) emptyList()
        else dropWhile { now - it.elapsed >= 60000 }.takeLast(59)
    return recent + RatePoint(now, down, up)
}
