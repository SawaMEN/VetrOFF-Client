package app.vetroff.client.core

import java.util.UUID

data class Profile(
    val id: String,
    val name: String,
    val protocol: Protocol,
    val link: String,
    val subscription: String = "",
)

data class Subscription(val id: String, val name: String, val url: String)

data class Profiles(
    val entries: List<Profile> = emptyList(),
    val selectedId: String = "",
    val subscriptions: List<Subscription> = emptyList(),
) {
    val selected: Profile? get() = entries.firstOrNull { it.id == selectedId }

    fun save(id: String?, name: String, protocol: Protocol, link: String): Profiles {
        val updated = Profile(id ?: UUID.randomUUID().toString(), name, protocol, link)
        val index = entries.indexOfFirst { it.id == updated.id }
        val profiles = if (index < 0) entries + updated else entries.toMutableList().apply { set(index, updated) }
        return copy(entries = profiles, selectedId = updated.id)
    }

    fun delete(id: String): Profiles = withSelection(entries.filterNot { it.id == id })

    fun importEntries(imported: List<SubscriptionImport.Entry>): Profiles {
        val seen = entries.mapTo(mutableSetOf()) { it.link }
        return withSelection(entries + imported.filter { seen.add(it.link) }.map {
            Profile(UUID.randomUUID().toString(), it.name, it.protocol, it.link)
        })
    }

    fun update(subscription: Subscription, imported: List<SubscriptionImport.Entry>): Profiles {
        val previous = entries.filter { it.subscription == subscription.id }.associateBy { it.link }
        val refreshed = imported.distinctBy { it.link }.map {
            val id = previous[it.link]?.id ?: UUID.randomUUID().toString()
            Profile(id, it.name, it.protocol, it.link, subscription.id)
        }
        return withSelection(entries.filterNot { it.subscription == subscription.id } + refreshed)
            .copy(subscriptions = subscriptions.filterNot { it.id == subscription.id } + subscription)
    }

    fun deleteSubscription(id: String): Profiles =
        withSelection(entries.filterNot { it.subscription == id })
            .copy(subscriptions = subscriptions.filterNot { it.id == id })

    private fun withSelection(profiles: List<Profile>): Profiles = copy(
        entries = profiles,
        selectedId = profiles.firstOrNull { it.id == selectedId }?.id ?: profiles.firstOrNull()?.id.orEmpty(),
    )
}
