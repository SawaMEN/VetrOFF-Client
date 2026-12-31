package app.vetroff.client.core

import java.util.UUID
import java.util.concurrent.TimeUnit

object ProtocolOptions {
    val VETROFF_TRANSPORTS = listOf(
        "h2-connect",
        "h2-post",
        "h3-connect",
        "h3-post",
        "vat",
        "wss",
        "xhttp-stream-one",
        "xhttp-stream-up",
        "xhttp-packet-up",
    )
    val VETROFF_TLS_BACKENDS = listOf("auto", "go", "nss")
    val VETROFF_BROWSER_PROFILES = listOf("", "firefox-158", "firefox-162")
    val VETROFF_BALANCES = listOf("failover", "round-robin", "least-active", "adaptive")
    val VETROFF_PIPELINES = listOf("auto", "4", "8")
    val HYSTERIA_OBFS = listOf("", "salamander", "gecko")
    val HYSTERIA_CONGESTION = listOf("bbr", "reno")
    val HYSTERIA_BBR_PROFILES = listOf("standard", "conservative", "aggressive")
    val MIERU_MULTIPLEXING = listOf(
        "MULTIPLEXING_OFF",
        "MULTIPLEXING_LOW",
        "MULTIPLEXING_MIDDLE",
        "MULTIPLEXING_HIGH",
    )
    val MIERU_HANDSHAKE_MODES = listOf(
        "HANDSHAKE_STANDARD",
        "HANDSHAKE_NO_WAIT",
    )
    val MIERU_TCP_FRAGMENT_TARGETS = listOf(
        "TCP_FRAGMENT_TARGET_SESSION",
        "TCP_FRAGMENT_TARGET_FIRST_WRITE",
    )
    val MIERU_LOW_ENTROPY_MODES = listOf(
        "LOW_ENTROPY_MODE_OFF",
        "LOW_ENTROPY_MODE_32",
        "LOW_ENTROPY_MODE_40",
        "LOW_ENTROPY_MODE_48",
        "LOW_ENTROPY_MODE_56",
    )
    val MIERU_NONCE_TYPES = listOf(
        "NONCE_TYPE_RANDOM",
        "NONCE_TYPE_PRINTABLE",
        "NONCE_TYPE_PRINTABLE_SUBSET",
    )
    val SUDOKU_AEAD = listOf("chacha20-poly1305", "aes-128-gcm", "none")
    val SUDOKU_ASCII = listOf("entropy", "ascii", "up_ascii_down_entropy", "up_entropy_down_ascii")
    val SUDOKU_HTTPMASK_MODES = listOf("ws", "auto", "stream", "poll")
    val SUDOKU_HTTPMASK_MUX = listOf("", "auto", "on")

    private val headerNameRegex = Regex("^[A-Za-z0-9!#$%&'*+\\-.^_`|~]{1,64}$")

    fun normalizeNaiveHeaders(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')
            .map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        return lines.joinToString("\r\n")
    }

    fun validNaiveHeaders(raw: String): Boolean {
        val normalized = normalizeNaiveHeaders(raw) ?: return false
        if (normalized.length > 1024) return false
        return normalized.split("\r\n").all { line ->
            val colon = line.indexOf(':')
            if (colon <= 0) return@all false
            val name = line.substring(0, colon).trim()
            val value = line.substring(colon + 1).trim()
            headerNameRegex.matches(name) && value.none { it.code < 0x20 || it.code == 0x7f }
        }
    }

    fun validNaiveHostResolverRules(raw: String): Boolean {
        val trimmed = raw.trim()
        return trimmed.isNotEmpty() && trimmed.length <= 512 && trimmed.none { it.code < 0x20 || it.code == 0x7f }
    }
}

data class Profile(
    val id: String,
    val name: String,
    val protocol: Protocol,
    val link: String,
    val subscription: String = "",
    val removedFromSubscription: Boolean = false,
    val mtuOverride: Int? = null,
    val dns4Override: String? = null,
    val dns6Override: String? = null,
    val tlsSni: String? = null,
    val tlsPin: String? = null,
    val hysteriaUpMbps: Int? = null,
    val hysteriaDownMbps: Int? = null,
    val hysteriaFastOpen: Boolean = false,
    val hysteriaLazy: Boolean = false,
    val hysteriaHopIntervalSec: Int? = null,
    val hysteriaDisablePmtud: Boolean = false,
    val hysteriaCongestion: String? = null,
    val hysteriaBbrProfile: String? = null,
    val hysteriaDisableChromeParrot: Boolean = false,
    val hysteriaDisableLossComp: Boolean = false,
    val naiveConcurrency: Int? = null,
    val naiveNoPostQuantum: Boolean = false,
    val naiveExtraHeaders: String? = null,
    val naiveHostResolverRules: String? = null,
    val naiveTunnelTimeoutSec: Int? = null,
    val naiveIdleTimeoutSec: Int? = null,
    val mieruMultiplexing: String? = null,
    val mieruHandshakeMode: String? = null,
    val mieruTcpFragment: Boolean? = null,
    val mieruTcpFragmentTarget: String? = null,
    val mieruLowEntropyMode: String? = null,
    val mieruNonceType: String? = null,
) {
    init {
        require(mtuOverride == null || mtuOverride in 1280..1500)
        require(dns4Override == null || DnsAddress.valid(dns4Override, false))
        require(dns6Override == null || DnsAddress.valid(dns6Override, true))
        require(protocol != Protocol.NAIVE || (dns4Override == null && dns6Override == null))
        require(tlsSni == null || (protocol == Protocol.HYSTERIA && HysteriaTls.validSni(tlsSni)))
        require(tlsPin == null || (protocol == Protocol.HYSTERIA && HysteriaTls.validPin(tlsPin)))
        require(hysteriaUpMbps == null || (protocol == Protocol.HYSTERIA && hysteriaUpMbps in 1..10000))
        require(hysteriaDownMbps == null || (protocol == Protocol.HYSTERIA && hysteriaDownMbps in 1..10000))
        require(!hysteriaFastOpen || protocol == Protocol.HYSTERIA)
        require(!hysteriaLazy || protocol == Protocol.HYSTERIA)
        require(hysteriaHopIntervalSec == null || (protocol == Protocol.HYSTERIA && hysteriaHopIntervalSec in 5..3600))
        require(!hysteriaDisablePmtud || protocol == Protocol.HYSTERIA)
        require(hysteriaCongestion == null || (protocol == Protocol.HYSTERIA && hysteriaCongestion in ProtocolOptions.HYSTERIA_CONGESTION))
        require(hysteriaBbrProfile == null || (protocol == Protocol.HYSTERIA && hysteriaBbrProfile in ProtocolOptions.HYSTERIA_BBR_PROFILES))
        require(!hysteriaDisableChromeParrot || protocol == Protocol.HYSTERIA)
        require(!hysteriaDisableLossComp || protocol == Protocol.HYSTERIA)
        require(naiveConcurrency == null || (protocol == Protocol.NAIVE && naiveConcurrency in 1..4))
        require(!naiveNoPostQuantum || protocol == Protocol.NAIVE)
        require(naiveExtraHeaders == null || (protocol == Protocol.NAIVE && ProtocolOptions.validNaiveHeaders(naiveExtraHeaders)))
        require(naiveHostResolverRules == null || (protocol == Protocol.NAIVE && ProtocolOptions.validNaiveHostResolverRules(naiveHostResolverRules)))
        require(naiveTunnelTimeoutSec == null || (protocol == Protocol.NAIVE && naiveTunnelTimeoutSec in 60..7200))
        require(naiveIdleTimeoutSec == null || (protocol == Protocol.NAIVE && naiveIdleTimeoutSec in 30..3600))
        require(mieruMultiplexing == null || (protocol == Protocol.MIERU && mieruMultiplexing in ProtocolOptions.MIERU_MULTIPLEXING))
        require(mieruHandshakeMode == null || (protocol == Protocol.MIERU && mieruHandshakeMode in ProtocolOptions.MIERU_HANDSHAKE_MODES))
        require(mieruTcpFragment == null || protocol == Protocol.MIERU)
        require(mieruTcpFragmentTarget == null || (protocol == Protocol.MIERU && mieruTcpFragmentTarget in ProtocolOptions.MIERU_TCP_FRAGMENT_TARGETS))
        require(mieruLowEntropyMode == null || (protocol == Protocol.MIERU && mieruLowEntropyMode in ProtocolOptions.MIERU_LOW_ENTROPY_MODES))
        require(mieruNonceType == null || (protocol == Protocol.MIERU && mieruNonceType in ProtocolOptions.MIERU_NONCE_TYPES))
    }

    fun effectiveDns(global4: String, global6: String): Pair<String, String> =
        (dns4Override ?: global4) to (dns6Override ?: global6)
}

data class Subscription(
    val id: String,
    val name: String,
    val url: String,
    val lastAttemptMillis: Long = 0,
    val lastSuccessMillis: Long = 0,
    val refreshFailed: Boolean = false,
    val autoRefresh: Boolean = true,
    val usage: SubscriptionUsage? = null,
    val interval: SubscriptionInterval = SubscriptionInterval.SIX_HOURS,
) {
    fun shouldAutoRefresh(now: Long): Boolean =
        autoRefresh && (lastAttemptMillis <= 0 || lastAttemptMillis > now ||
            now - lastAttemptMillis >= TimeUnit.HOURS.toMillis(interval.hours.toLong()))
}

enum class SubscriptionInterval(val hours: Int) {
    SIX_HOURS(6), TWELVE_HOURS(12), ONE_DAY(24), TWO_DAYS(48);

    companion object {
        fun fromHours(hours: Int) = entries.firstOrNull { it.hours == hours } ?: SIX_HOURS
    }
}

data class ProfileGroup(val subscription: Subscription?, val profiles: List<Profile>, val serverCount: Int)

data class Profiles(
    val entries: List<Profile> = emptyList(),
    val selectedId: String = "",
    val subscriptions: List<Subscription> = emptyList(),
) {
    val selected: Profile? get() = entries.firstOrNull { it.id == selectedId }

    fun profileGroups(query: String): List<ProfileGroup> {
        val search = query.trim()
        val sources = subscriptions.mapTo(mutableSetOf()) { it.id }
        val bySource = entries.groupBy { it.subscription.takeIf(sources::contains) }
        fun matching(profiles: List<Profile>) = profiles.filter {
            it.name.contains(search, ignoreCase = true) || it.protocol.label.contains(search, ignoreCase = true)
        }
        return buildList {
            val local = matching(bySource[null].orEmpty())
            if (local.isNotEmpty()) add(ProfileGroup(null, local, local.size))
            for (subscription in subscriptions) {
                val profiles = bySource[subscription.id].orEmpty()
                val nameMatches = subscription.name.contains(search, ignoreCase = true)
                val visible = if (nameMatches) profiles else matching(profiles)
                if (nameMatches || visible.isNotEmpty()) {
                    add(ProfileGroup(subscription, visible, profiles.count { !it.removedFromSubscription }))
                }
            }
        }
    }

    fun save(id: String?, name: String, protocol: Protocol, link: String): Profiles {
        val updated = Profile(id ?: UUID.randomUUID().toString(), name, protocol, link)
        val index = entries.indexOfFirst { it.id == updated.id }
        val profiles = if (index < 0) entries + updated else entries.toMutableList().apply { set(index, updated) }
        return copy(entries = profiles, selectedId = updated.id)
    }

    fun delete(id: String): Profiles = withSelection(entries.filterNot { it.id == id })

    fun editManualProfile(original: Profile, name: String, protocol: Protocol, link: String): Profiles {
        if (original.subscription.isNotEmpty() || original !in entries) return this
        val edited = original.copy(name = name, protocol = protocol, link = link,
            dns4Override = original.dns4Override.takeUnless { protocol == Protocol.NAIVE },
            dns6Override = original.dns6Override.takeUnless { protocol == Protocol.NAIVE },
            tlsSni = original.tlsSni.takeIf { protocol == Protocol.HYSTERIA && link == original.link },
            tlsPin = original.tlsPin.takeIf { protocol == Protocol.HYSTERIA && link == original.link },
            hysteriaUpMbps = original.hysteriaUpMbps.takeIf { protocol == Protocol.HYSTERIA },
            hysteriaDownMbps = original.hysteriaDownMbps.takeIf { protocol == Protocol.HYSTERIA },
            hysteriaFastOpen = original.hysteriaFastOpen && protocol == Protocol.HYSTERIA,
            hysteriaLazy = original.hysteriaLazy && protocol == Protocol.HYSTERIA,
            hysteriaHopIntervalSec = original.hysteriaHopIntervalSec.takeIf { protocol == Protocol.HYSTERIA },
            hysteriaDisablePmtud = original.hysteriaDisablePmtud && protocol == Protocol.HYSTERIA,
            hysteriaCongestion = original.hysteriaCongestion.takeIf { protocol == Protocol.HYSTERIA },
            hysteriaBbrProfile = original.hysteriaBbrProfile.takeIf { protocol == Protocol.HYSTERIA },
            hysteriaDisableChromeParrot = original.hysteriaDisableChromeParrot && protocol == Protocol.HYSTERIA,
            hysteriaDisableLossComp = original.hysteriaDisableLossComp && protocol == Protocol.HYSTERIA,
            naiveConcurrency = original.naiveConcurrency.takeIf { protocol == Protocol.NAIVE },
            naiveNoPostQuantum = original.naiveNoPostQuantum && protocol == Protocol.NAIVE,
            naiveExtraHeaders = original.naiveExtraHeaders.takeIf { protocol == Protocol.NAIVE },
            naiveHostResolverRules = original.naiveHostResolverRules.takeIf { protocol == Protocol.NAIVE },
            naiveTunnelTimeoutSec = original.naiveTunnelTimeoutSec.takeIf { protocol == Protocol.NAIVE },
            naiveIdleTimeoutSec = original.naiveIdleTimeoutSec.takeIf { protocol == Protocol.NAIVE },
            mieruMultiplexing = original.mieruMultiplexing.takeIf { protocol == Protocol.MIERU },
            mieruHandshakeMode = original.mieruHandshakeMode.takeIf { protocol == Protocol.MIERU },
            mieruTcpFragment = original.mieruTcpFragment.takeIf { protocol == Protocol.MIERU },
            mieruTcpFragmentTarget = original.mieruTcpFragmentTarget.takeIf { protocol == Protocol.MIERU },
            mieruLowEntropyMode = original.mieruLowEntropyMode.takeIf { protocol == Protocol.MIERU },
            mieruNonceType = original.mieruNonceType.takeIf { protocol == Protocol.MIERU })
        return copy(entries = entries.map { if (it.id == edited.id) edited else it })
    }

    fun newImportEntries(imported: List<SubscriptionImport.Entry>): List<SubscriptionImport.Entry> {
        val seen = entries.filterNot { it.removedFromSubscription }.mapTo(mutableSetOf()) {
            importKey(it.protocol, it.link)
        }
        return imported.filter { seen.add(importKey(it.protocol, it.link)) }
    }

    private fun importKey(protocol: Protocol, link: String): Pair<Protocol, String> =
        protocol to if (protocol == Protocol.NAIVE) protocol.upstreamUrl(link) else link

    fun importEntries(imported: List<SubscriptionImport.Entry>): Profiles {
        val additions = newImportEntries(imported)
        if (additions.isEmpty()) return this
        return withSelection(entries + additions.map {
            Profile(UUID.randomUUID().toString(), it.name, it.protocol, it.link)
        })
    }

    fun refreshSubscription(
        source: Subscription,
        result: List<SubscriptionImport.Entry>?,
        fetchedAtMillis: Long,
        activeProfileId: String?,
        allowNew: Boolean = false,
        usage: SubscriptionUsage? = null,
    ): Profiles {
        val existing = subscriptions.firstOrNull { it.id == source.id }
        if (existing != source && (existing != null || !allowNew)) return this
        if (existing == null && (result.isNullOrEmpty() || subscriptions.any { it.url == source.url })) return this
        val success = !result.isNullOrEmpty()
        val updated = source.copy(
            lastAttemptMillis = fetchedAtMillis,
            lastSuccessMillis = if (success) fetchedAtMillis else source.lastSuccessMillis,
            refreshFailed = !success,
            usage = if (success) usage else source.usage,
        )
        val nextSubscriptions = if (existing == null) subscriptions + updated else subscriptions.map {
            if (it.id == source.id) updated else it
        }
        if (result.isNullOrEmpty()) return copy(subscriptions = nextSubscriptions)

        val previous = entries.filter { it.subscription == source.id }.associateBy { it.link }
        val refreshed = result.distinctBy { it.link }.map {
            val id = previous[it.link]?.id ?: UUID.randomUUID().toString()
            val old = previous[it.link]
            Profile(id, it.name, it.protocol, it.link, source.id,
                mtuOverride = old?.mtuOverride,
                dns4Override = if (it.protocol == Protocol.NAIVE) null else old?.dns4Override,
                dns6Override = if (it.protocol == Protocol.NAIVE) null else old?.dns6Override,
                tlsSni = if (it.protocol == Protocol.HYSTERIA) old?.tlsSni else null,
                tlsPin = if (it.protocol == Protocol.HYSTERIA) old?.tlsPin else null,
                hysteriaUpMbps = if (it.protocol == Protocol.HYSTERIA) old?.hysteriaUpMbps else null,
                hysteriaDownMbps = if (it.protocol == Protocol.HYSTERIA) old?.hysteriaDownMbps else null,
                hysteriaFastOpen = it.protocol == Protocol.HYSTERIA && old?.hysteriaFastOpen == true,
                hysteriaLazy = it.protocol == Protocol.HYSTERIA && old?.hysteriaLazy == true,
                hysteriaHopIntervalSec = if (it.protocol == Protocol.HYSTERIA) old?.hysteriaHopIntervalSec else null,
                hysteriaDisablePmtud = it.protocol == Protocol.HYSTERIA && old?.hysteriaDisablePmtud == true,
                hysteriaCongestion = if (it.protocol == Protocol.HYSTERIA) old?.hysteriaCongestion else null,
                hysteriaBbrProfile = if (it.protocol == Protocol.HYSTERIA) old?.hysteriaBbrProfile else null,
                hysteriaDisableChromeParrot = it.protocol == Protocol.HYSTERIA && old?.hysteriaDisableChromeParrot == true,
                hysteriaDisableLossComp = it.protocol == Protocol.HYSTERIA && old?.hysteriaDisableLossComp == true,
                naiveConcurrency = if (it.protocol == Protocol.NAIVE) old?.naiveConcurrency else null,
                naiveNoPostQuantum = it.protocol == Protocol.NAIVE && old?.naiveNoPostQuantum == true,
                naiveExtraHeaders = if (it.protocol == Protocol.NAIVE) old?.naiveExtraHeaders else null,
                naiveHostResolverRules = if (it.protocol == Protocol.NAIVE) old?.naiveHostResolverRules else null,
                naiveTunnelTimeoutSec = if (it.protocol == Protocol.NAIVE) old?.naiveTunnelTimeoutSec else null,
                naiveIdleTimeoutSec = if (it.protocol == Protocol.NAIVE) old?.naiveIdleTimeoutSec else null,
                mieruMultiplexing = if (it.protocol == Protocol.MIERU) old?.mieruMultiplexing else null,
                mieruHandshakeMode = if (it.protocol == Protocol.MIERU) old?.mieruHandshakeMode else null,
                mieruTcpFragment = if (it.protocol == Protocol.MIERU) old?.mieruTcpFragment else null,
                mieruTcpFragmentTarget = if (it.protocol == Protocol.MIERU) old?.mieruTcpFragmentTarget else null,
                mieruLowEntropyMode = if (it.protocol == Protocol.MIERU) old?.mieruLowEntropyMode else null,
                mieruNonceType = if (it.protocol == Protocol.MIERU) old?.mieruNonceType else null)
        }
        val active = previous.values.firstOrNull { it.id == activeProfileId }
        val kept = if (active != null && refreshed.none { it.id == active.id }) {
            listOf(active.copy(removedFromSubscription = true))
        } else emptyList()
        val next = entries.filterNot { it.subscription == source.id } + refreshed + kept
        return withSelection(next).copy(subscriptions = nextSubscriptions)
    }

    fun pruneRemovedProfiles(): Profiles =
        if (entries.none { it.removedFromSubscription }) this
        else withSelection(entries.filterNot { it.removedFromSubscription })

    fun deleteSubscription(id: String): Profiles =
        withSelection(entries.filterNot { it.subscription == id })
            .copy(subscriptions = subscriptions.filterNot { it.id == id })

    private fun withSelection(profiles: List<Profile>): Profiles = copy(
        entries = profiles,
        selectedId = profiles.firstOrNull { it.id == selectedId }?.id
            ?: selected?.subscription?.takeIf(String::isNotEmpty)?.let { source ->
                profiles.firstOrNull { it.subscription == source }?.id
            } ?: profiles.firstOrNull()?.id.orEmpty(),
    )
}
