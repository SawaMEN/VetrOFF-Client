package app.vetroff.client.core

import java.util.UUID
import java.util.concurrent.TimeUnit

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
            hysteriaDownMbps = original.hysteriaDownMbps.takeIf { protocol == Protocol.HYSTERIA })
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
                hysteriaDownMbps = if (it.protocol == Protocol.HYSTERIA) old?.hysteriaDownMbps else null)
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
