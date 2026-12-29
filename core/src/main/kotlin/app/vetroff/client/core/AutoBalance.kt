package app.vetroff.client.core

/** A pool is one subscription, or just the manually imported profiles. */
object AutoBalance {
    const val BATCH_SIZE = 4
    const val NORMAL_DELAY_SECONDS = 60L
    const val RETRY_DELAY_SECONDS = 10L

    fun eligible(profiles: List<Profile>, current: Profile, exit: Profile?, requireDnsFilter: Boolean,
                 requireLan: Boolean, ipv4Only: Boolean): List<Profile> =
        profiles.filter { candidate ->
            !candidate.removedFromSubscription &&
                candidate.subscription == current.subscription &&
                (exit == null || ChainConfig.canChain(candidate, exit)) &&
                (!requireDnsFilter || DnsFilterPolicy.supported(exit?.protocol ?: candidate.protocol)) &&
                (!(requireLan || ipv4Only) || candidate.protocol != Protocol.VETROFF)
        }

    fun candidates(profiles: List<Profile>, current: Profile, exit: Profile?, requireDnsFilter: Boolean,
                   requireLan: Boolean, ipv4Only: Boolean): List<String> =
        eligible(profiles, current, exit, requireDnsFilter, requireLan, ipv4Only)
            .filterNot { it.id == current.id }.map { it.id }

    /** A cold start has no working tunnel to protect, so rank by latency without hysteresis. */
    fun <T : Any> initialOrder(measurements: List<Pair<T, Long?>>): List<T> =
        measurements.sortedBy { (_, ms) -> ms?.takeIf { it in 1..7000 } ?: Long.MAX_VALUE }.map { it.first }

    /** Rotate a bounded batch so large subscriptions do not launch every core every minute. */
    fun batch(ids: List<String>, cursor: Int): List<String> =
        List(minOf(BATCH_SIZE, ids.size)) { ids[(cursor + it) % ids.size] }

    /** A failed route can be replaced immediately. Healthy routes must save at least 25 ms and 20%. */
    fun better(active: Long?, candidate: Long?): Boolean {
        if (candidate == null || candidate <= 0) return false
        if (active == null || active <= 0) return true
        return active - candidate >= maxOf(25L, (active + 4) / 5)
    }

    /** Verify an improvement a second time before interrupting a working session. */
    fun <T : Any> choose(candidates: List<T>, active: Long?, measure: (T) -> Long?,
                         recheckActive: () -> Long?): T? {
        var fastest: T? = null
        var best: Long? = null
        for (candidate in candidates) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val latency = measure(candidate) ?: continue
            if (latency <= 0) continue
            if (active == null) return candidate
            if (best == null || latency < best) {
                best = latency
                fastest = candidate
            }
        }
        val winner = fastest ?: return null
        if (!better(active, best)) return null
        val confirmed = measure(winner) ?: return null
        return winner.takeIf { better(recheckActive(), confirmed) }
    }
}
