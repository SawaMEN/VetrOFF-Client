package app.vetroff.client.core

import java.io.IOException

/** Transport is explicit and supplied by the owning session; no system-DNS or direct fallback. */
fun interface DnsExchange {
    @Throws(IOException::class)
    fun exchange(packet: ByteArray): ByteArray
}

/**
 * Standalone DNS policy handler. Not attached to the Android TUN yet.
 * All non-blocked DNS goes to the supplied tunnel transport, including DIRECT rules.
 */
class DnsHandler(private val upstream: DnsExchange,
                 private val policy: DomainPolicy = DomainPolicy.parse(""),
                 val observations: DnsObservationCache = DnsObservationCache()) {
    @Throws(IOException::class)
    fun handle(packet: ByteArray, lockdown: Boolean = false): ByteArray {
        val request = packet.copyOf()
        val query = DnsWire.query(request) ?: throw IOException("Unsupported or malformed DNS query")
        if (policy.decide(query.question.name, lockdown) == DomainAction.BLOCK) {
            observations.observe(DnsWire.Answer(query.question, emptyList()))
            return DnsWire.refused(request, query)
        }
        val response = upstream.exchange(request.copyOf())
        val answer = DnsWire.answer(query, response) ?: throw IOException("Invalid DNS response")
        observations.observe(answer)
        return response
    }
}
