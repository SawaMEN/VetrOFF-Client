package app.vetroff.client.core

import java.net.InetAddress

/**
 * Per-session observations, not proof of a connection's original host.
 * No DNS responses are replayed; the caller must clear this on session changes.
 */
class DnsObservationCache(private val capacity: Int = 256,
                          private val maxTtlSeconds: Long = 300,
                          private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L }) {
    init { require(capacity in 1..4096 && maxTtlSeconds in 1..86400) }

    private data class Entry(val addresses: Set<InetAddress>, val inserted: Long, val ttlMillis: Long)
    private val entries = LinkedHashMap<DnsWire.Question, Entry>(16, .75f, true)
    private fun prune(now: Long) {
        entries.entries.removeAll { (_, entry) ->
            val elapsed = now - entry.inserted
            elapsed < 0 || elapsed >= entry.ttlMillis
        }
    }

    @Synchronized fun observe(answer: DnsWire.Answer) {
        val now = nowMillis()
        prune(now)
        entries.remove(answer.question)
        if (answer.addresses.isEmpty() || answer.addresses.size > 64) return
        val ttl = answer.addresses.minOf { it.ttlSeconds }.coerceAtMost(maxTtlSeconds)
        if (ttl <= 0) return
        entries[answer.question] = Entry(answer.addresses.mapTo(mutableSetOf()) { it.ip }, now, ttl * 1000)
        while (entries.size > capacity) entries.remove(entries.keys.first())
    }

    /** Multiple names for one IP are intentionally retained (shared hosting/CDN). */
    @Synchronized fun names(address: InetAddress): Set<String> {
        prune(nowMillis())
        return entries.entries.filter { address in it.value.addresses }.mapTo(linkedSetOf()) { it.key.name }
    }

    @Synchronized fun clear() { entries.clear() }
    @Synchronized fun size(): Int { prune(nowMillis()); return entries.size }
}
