package app.vetroff.client.core

/**
 * Single-owner queue. A launch returns a cancellation function and posts completion
 * to the owner thread. A profile can serve a tap, a list check and a refresh at once.
 */
class ProbeQueue(
    private val launch: (Profile, (ServerProbeResult) -> Unit) -> (() -> Unit),
    private val onChange: () -> Unit,
) {
    companion object {
        // Leave one slot for a tap even when a large subscription is being checked.
        const val LIMIT = 3
    }

    private class Run { lateinit var cancel: () -> Unit }
    private val active = mutableMapOf<Profile, Run>()
    private val singles = linkedMapOf<Profile, (ServerProbeResult) -> Unit>()
    private val values = mutableMapOf<Profile, ServerProbeResult>()
    private var refresh: Profile? = null
    private var targets = emptyList<Profile>()
    private val remaining = linkedSetOf<Profile>()
    private val measured = mutableMapOf<Profile, ServerProbeResult>()
    private var select: ((Profile?) -> Unit)? = null

    val total get() = targets.size
    val completed get() = total - remaining.size
    val testingBatch get() = remaining.isNotEmpty()
    val choosingFastest get() = select != null
    val individual get() = singles.keys.toSet()
    val results get() = values.toMutableMap().apply {
        for (p in active.keys) if (p != refresh || p !in this || p in remaining) put(p, ServerProbeResult.Running)
        for (p in singles.keys) put(p, ServerProbeResult.Running)
    }

    fun sample(profile: Profile, value: ServerProbeResult) {
        if (profile !in active) values[profile] = value
    }

    fun test(profile: Profile, onResult: (ServerProbeResult) -> Unit) {
        if (profile in singles) return
        singles[profile] = onResult
        pump()
    }

    fun cancelTest(profile: Profile) {
        if (singles.remove(profile) != null) pump()
    }

    fun batch(profiles: List<Profile>, onFastest: ((Profile?) -> Unit)? = null) {
        val next = profiles.distinct().filterNot { it.removedFromSubscription }
        if (next.isEmpty()) {
            onFastest?.invoke(null)
            return
        }
        // Switching an existing scan to "Fastest" uses results from that scan only.
        targets = next
        measured.keys.retainAll(next.toSet())
        remaining.clear()
        remaining.addAll(next.filterNot { it in measured })
        select = onFastest
        pump()
    }

    fun cancelSelection() { select = null }

    fun cancelBatch() {
        clearBatch()
        pump()
    }

    fun refresh(profile: Profile) {
        if (refresh != null || active.size >= LIMIT - 1 || profile in active) return
        refresh = profile
        pump()
    }

    fun pauseRefresh() {
        if (refresh == null) return
        refresh = null
        pump()
    }

    fun retain(profiles: Set<Profile>) {
        values.keys.retainAll(profiles)
        if (refresh != null && refresh !in profiles) refresh = null
        singles.keys.retainAll(profiles)
        if (targets.any { it !in profiles }) {
            targets = targets.filter { it in profiles }
            remaining.retainAll(profiles)
            measured.keys.retainAll(profiles)
            // A subscription changed under a pending selection. Never switch on stale input.
            select = null
        }
        if (active.keys.any { it !in profiles } || (targets.isNotEmpty() && remaining.isEmpty())) pump()
    }

    fun reset() {
        val old = active.values.toList()
        active.clear()
        old.forEach { it.cancel() }
        singles.clear()
        refresh = null
        values.clear()
        clearBatch()
    }

    private fun clearBatch() {
        targets = emptyList()
        remaining.clear()
        measured.clear()
        select = null
    }

    private fun pump() {
        for (p in active.keys.toList()) {
            if (p !in singles && p !in remaining && p != refresh) active.remove(p)?.cancel?.invoke()
        }
        while (active.size < LIMIT) {
            val p = singles.keys.firstOrNull { it !in active } ?: run {
                if (active.size >= LIMIT - 1) return@run null
                remaining.firstOrNull { it !in active } ?: refresh?.takeIf { it !in active }
            } ?: break
            val run = Run()
            active[p] = run
            run.cancel = launch(p) { result ->
                // A cancelled or superseded worker can still post a late answer.
                if (active[p] === run) {
                    active.remove(p)
                    values[p] = result
                    if (p == refresh) refresh = null
                    if (remaining.remove(p)) measured[p] = result
                    singles.remove(p)?.invoke(result)
                    pump()
                }
            }
        }
        if (targets.isNotEmpty() && remaining.isEmpty()) {
            val callback = select
            val best = if (callback != null) fastestServer(targets, measured) else null
            clearBatch()
            callback?.invoke(best)
        }
        onChange()
    }
}
