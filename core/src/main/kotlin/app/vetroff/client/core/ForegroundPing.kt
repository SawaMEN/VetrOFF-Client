package app.vetroff.client.core

/** UI thread only. Monotonic time, one schedule per route. */
class ForegroundPing {
    private val last = mutableMapOf<Profile, Long>()

    fun reset() = last.clear()
    fun retain(profiles: Set<Profile>) { last.keys.retainAll(profiles) }
    fun started(profile: Profile, now: Long) { last[profile] = now }

    fun next(active: Profile, visible: List<Profile>, now: Long, automatic: Boolean): Profile? {
        // The VPN service already samples the active route and rotates through alternatives in Auto.
        if (automatic) return null
        fun due(profile: Profile) = last[profile]?.let { now - it >= 60_000L } ?: true
        if (due(active)) return active
        return visible.asSequence().filter {
            !it.removedFromSubscription && it.subscription == active.subscription && due(it)
        }.minByOrNull { last[it] ?: Long.MIN_VALUE }
    }
}
