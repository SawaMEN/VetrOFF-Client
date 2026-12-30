package app.vetroff.client.core

import org.json.JSONArray
import org.json.JSONObject

/** The UI selects public HTTPS origins, never a URL from a profile or subscription. */
data class AuditSite(val host: String, val name: String, val russian: String = name)

object AuditSites {
    private val google = AuditSite("www.google.com", "Google")
    val domestic = listOf(
        AuditSite("ya.ru", "Yandex", "Яндекс"), AuditSite("www.ozon.ru", "Ozon"),
        AuditSite("www.wildberries.ru", "Wildberries"), AuditSite("vk.com", "VK"),
        AuditSite("mail.ru", "Mail.ru"), AuditSite("www.avito.ru", "Avito", "Авито"),
        AuditSite("rutube.ru", "Rutube"), AuditSite("www.gosuslugi.ru", "Gosuslugi", "Госуслуги"),
    )
    val foreign = listOf(
        AuditSite("www.apple.com", "Apple"), AuditSite("www.microsoft.com", "Microsoft"),
        google, AuditSite("www.wikipedia.org", "Wikipedia", "Википедия"),
        AuditSite("github.com", "GitHub"), AuditSite("www.mozilla.org", "Mozilla"),
        AuditSite("www.cloudflare.com", "Cloudflare"), AuditSite("www.amazon.com", "Amazon"),
    )
    val services = listOf(
        google, AuditSite("www.youtube.com", "YouTube"), AuditSite("telegram.org", "Telegram"),
        AuditSite("www.whatsapp.com", "WhatsApp"), AuditSite("discord.com", "Discord"),
        AuditSite("chatgpt.com", "ChatGPT"), AuditSite("gemini.google.com", "Gemini"),
        AuditSite("www.instagram.com", "Instagram"), AuditSite("www.facebook.com", "Facebook"),
        AuditSite("x.com", "X"), AuditSite("www.tiktok.com", "TikTok"),
        AuditSite("www.netflix.com", "Netflix"), AuditSite("open.spotify.com", "Spotify"),
        AuditSite("www.twitch.tv", "Twitch"), AuditSite("store.steampowered.com", "Steam"),
        AuditSite("www.reddit.com", "Reddit"), AuditSite("www.speedtest.net", "Speedtest"),
    ) + (foreign - google) + domestic
    val hosts = services.map { it.host }.toSet()
    val intervals = listOf(5, 15, 30, 60)
}

enum class LeakCheck { IPV4, IPV6, DNS }

data class AuditOptions(
    val enabled: Boolean = true,
    val automatic: Boolean = false,
    val notify: Boolean = true,
    val minutes: Int = 15,
    val direct: Set<String> = (AuditSites.domestic.take(3) + AuditSites.foreign.take(4)).map { it.host }.toSet(),
    val services: Set<String> = (AuditSites.services.take(7) + AuditSites.foreign.take(4)).map { it.host }.toSet(),
    val leaks: Set<LeakCheck> = LeakCheck.entries.toSet(),
) {
    val domestic get() = AuditSites.domestic.filter { it.host in direct }
    val foreign get() = AuditSites.foreign.filter { it.host in direct }
    val canCheck get() = enabled && domestic.size >= 2 && foreign.size >= 3

    fun encode(): String = JSONObject()
        .put("enabled", enabled).put("automatic", automatic).put("notify", notify)
        .put("minutes", minutes).put("direct", JSONArray(direct.toList()))
        .put("services", JSONArray(services.toList())).put("leaks", JSONArray(leaks.map { it.name }))
        .toString()

    companion object {
        const val KEY = "networkAudit"
        fun decode(raw: String?): AuditOptions {
            val defaults = AuditOptions()
            if (raw.isNullOrBlank() || raw.length > 8192) return defaults
            return runCatching {
                val json = JSONObject(raw)
                fun values(key: String, fallback: Set<String>): Set<String> {
                    val array = json.optJSONArray(key) ?: return fallback
                    return (0 until array.length()).map { array.getString(it) }.toSet()
                }
                val leaks = values("leaks", defaults.leaks.map { it.name }.toSet())
                AuditOptions(
                    enabled = json.optBoolean("enabled", true),
                    automatic = json.optBoolean("automatic", false),
                    notify = json.optBoolean("notify", true),
                    minutes = json.optInt("minutes").takeIf { it in AuditSites.intervals } ?: defaults.minutes,
                    direct = values("direct", defaults.direct).intersect((AuditSites.domestic + AuditSites.foreign).map { it.host }.toSet()),
                    services = values("services", defaults.services).intersect(AuditSites.hosts),
                    leaks = LeakCheck.entries.filter { it.name in leaks }.toSet(),
                )
            }.getOrDefault(defaults)
        }
    }
}

enum class AccessState { IDLE, RUNNING, CONFIRMING, OPEN, RESTRICTED, INCONCLUSIVE, NO_NETWORK, PORTAL }

data class SiteReply(val code: Int, val millis: Long) {
    val responded get() = code in 200..599
    val available get() = code in 200..399

    companion object {
        fun decode(raw: String?): SiteReply {
            val fields = raw?.split(',', limit = 2)
            val code = fields?.getOrNull(0)?.toIntOrNull()?.takeIf { it in 200..599 } ?: return SiteReply(0, 0)
            val millis = fields.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0 } ?: 0L
            return SiteReply(code, millis)
        }
    }
}

/** Don't report a single lucky response or a failed attempt as a median. */
data class ServiceMeasurement(val samples: List<SiteReply>) {
    val complete get() = samples.size == COUNT && samples.all { it.available }
    val medianMillis: Long? get() = if (complete && samples.all { it.millis > 0 })
        samples.map { it.millis }.sorted()[COUNT / 2] else null
    val partial get() = !complete && samples.any { it.available }

    companion object { const val COUNT = 3 }
}

object AccessPolicy {
    // An HTTP rejection behind verified TLS still proves that the foreign host answered.
    fun evaluate(options: AuditOptions, replies: Map<String, SiteReply>, previous: Map<String, SiteReply>? = null): AccessState {
        if (!options.canCheck || !replies.keys.containsAll(options.direct)) return AccessState.INCONCLUSIVE
        if (options.foreign.any { replies[it.host]?.responded == true }) return AccessState.OPEN
        val required = maxOf(2, (options.domestic.size + 1) / 2)
        // A refusal (including Wildberries' 498) confirms that the HTTPS endpoint answered.
        // Require at least one usable control too, so a group of errors cannot trigger an alert.
        val reachable = options.domestic.filter { replies[it.host]?.responded == true }
        if (reachable.size < required || reachable.none { replies[it.host]?.available == true }) return AccessState.INCONCLUSIVE
        if (previous == null) return AccessState.CONFIRMING
        val repeated = reachable.filter { previous[it.host]?.responded == true }
        return if (previous.keys.containsAll(options.direct) &&
            options.foreign.none { previous[it.host]?.responded == true } &&
            repeated.size >= required &&
            repeated.any { previous[it.host]?.available == true && replies[it.host]?.available == true }
        ) AccessState.RESTRICTED else AccessState.INCONCLUSIVE
    }
}

enum class LeakSignal { DIFFERENT, SAME_IP, SHARED_DNS, NO_BASELINE, NO_TUNNEL }

data class LeakResult(val direct: Set<String>, val tunnel: Set<String>) {
    fun signal(kind: LeakCheck): LeakSignal = when {
        tunnel.isEmpty() -> LeakSignal.NO_TUNNEL
        direct.isEmpty() -> LeakSignal.NO_BASELINE
        direct.none { it in tunnel } -> LeakSignal.DIFFERENT
        kind == LeakCheck.DNS -> LeakSignal.SHARED_DNS
        else -> LeakSignal.SAME_IP
    }

    companion object {
        /** Compare normalized addresses, never pass arbitrary remote text into the UI. */
        fun addresses(kind: LeakCheck, json: String?): Set<String> = runCatching {
            if (json.isNullOrEmpty() || json.length > 16384) return emptySet()
            val obj = JSONObject(json)
            val ips = if (kind == LeakCheck.DNS) obj.getJSONObject("ip").keys().asSequence().take(24)
                else sequenceOf(obj.getString("ip"))
            ips.mapNotNull { ip ->
                val v6 = ':' in ip
                if (kind != LeakCheck.DNS && (kind == LeakCheck.IPV6) != v6) return@mapNotNull null
                if (!DnsAddress.valid(ip, v6)) return@mapNotNull null
                val addr = IpRange.numeric(ip) ?: return@mapNotNull null
                if (addr.isSiteLocalAddress || (v6 && (addr.address[0].toInt() and 0xfe) == 0xfc)) null
                else addr.hostAddress
            }.toSet()
        }.getOrDefault(emptySet())
    }
}
