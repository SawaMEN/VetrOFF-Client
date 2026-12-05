package app.vetroff.client.core

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.InetAddress

private fun packet(name: String = "example.org", type: Int = 1, flags: Int = 0x0100,
                   answers: Int = 0, additional: Int = 0,
                   append: DataOutputStream.() -> Unit = {}): ByteArray {
    val bytes = ByteArrayOutputStream()
    DataOutputStream(bytes).use {
        it.writeShort(0x1234)
        it.writeShort(flags)
        it.writeShort(1)
        it.writeShort(answers)
        it.writeShort(0)
        it.writeShort(additional)
        for (label in name.split('.')) {
            it.writeByte(label.length)
            it.writeBytes(label)
        }
        it.writeByte(0)
        it.writeShort(type)
        it.writeShort(1)
        it.append()
    }
    return bytes.toByteArray()
}

private fun DataOutputStream.rr(type: Int, ttl: Int, data: ByteArray, owner: Int = 0xc00c) {
    writeShort(owner); writeShort(type); writeShort(1); writeInt(ttl)
    writeShort(data.size); write(data)
}

fun dnsRegression() {
    val request = packet()
    val query = checkNotNull(DnsWire.query(request))
    val ip = byteArrayOf(1, 2, 3, 4)
    val address = InetAddress.getByAddress(ip)
    val response = packet(flags = 0x8180, answers = 1) { rr(1, 60, ip) }
    val answer = checkNotNull(DnsWire.answer(query, response))
    check(answer.addresses.single().ip == address && answer.addresses.single().ttlSeconds == 60L)
    check(DnsWire.answer(query, response.copyOf().apply { this[1] = 0 }) == null)
    check(DnsWire.answer(query, packet("other.org", flags = 0x8180)) == null)
    check(DnsWire.answer(query, response.copyOf(response.size - 1)) == null)
    check(DnsWire.query(request.copyOf(11)) == null)
    check(DnsWire.query(response) == null)
    check(DnsWire.answer(query, packet(flags = 0x8380, answers = 1) { rr(1, 60, ip) })!!.addresses.isEmpty())
    check(DnsWire.answer(query, packet(flags = 0x8183))!!.addresses.isEmpty())
    check(DnsWire.answer(query, packet(flags = 0x8180, additional = 1) { rr(1, 60, ip) })!!.addresses.isEmpty())
    check(DnsWire.answer(query, packet(flags = 0x8180, answers = 1) { rr(1, 60, ip, 0xc0ff) }) == null)
    val cname = packet(flags = 0x8180, answers = 2) {
        // CNAME target alias.example.org, using a pointer to the original question.
        val target = byteArrayOf(5, 97, 108, 105, 97, 115, 0xc0.toByte(), 0x0c)
        rr(5, 10, target)
        // Target starts at question length + 12-byte RR header.
        rr(1, 60, ip, 0xc000 or (request.size + 12))
    }
    check(DnsWire.answer(query, cname)!!.addresses.single().ttlSeconds == 10L)
    check(DnsWire.answer(query, packet(flags = 0x8180, answers = 1) { rr(5, 10, byteArrayOf(0xc0.toByte(), 0x0c)) }) == null)
    val v6 = ByteArray(16).apply { this[0] = 0x20; this[1] = 1; this[15] = 1 }
    val query6 = DnsWire.query(packet(type = 28))!!
    check(DnsWire.answer(query6, packet(type = 28, flags = 0x8180, answers = 1) { rr(28, 20, v6) })!!.addresses.single().ip.address.size == 16)
    var now = 0L
    val cache = DnsObservationCache(capacity = 2, maxTtlSeconds = 30, nowMillis = { now })
    cache.observe(answer)
    check(cache.names(address) == setOf("example.org"))
    now = 29_999
    check(cache.size() == 1)
    now = 30_000
    check(cache.names(address).isEmpty())
    cache.observe(answer)
    cache.observe(answer.copy(question = answer.question.copy(name = "cdn.example")))
    check(cache.names(address).size == 2)
    cache.observe(answer.copy(question = answer.question.copy(name = "third.example")))
    check(cache.size() == 2 && "example.org" !in cache.names(address))
    cache.observe(answer.copy(question = answer.question.copy(name = "third.example"), addresses = emptyList()))
    check(cache.size() == 1)
    cache.observe(answer.copy(addresses = listOf(DnsWire.Address(address, 0))))
    check(cache.size() == 1)
    cache.clear()
    check(cache.size() == 0)
    var exchanges = 0
    val handler = DnsHandler(DnsExchange { exchanges++; response },
        DomainPolicy.parse("BLOCK blocked.example\nDIRECT example.org"), cache)
    check(handler.handle(request).contentEquals(response) && exchanges == 1)
    check(cache.names(address) == setOf("example.org"))
    val blocked = handler.handle(packet("blocked.example"))
    check((blocked[3].toInt() and 15) == 5 && exchanges == 1)
    check(runCatching { handler.handle(packet("other.example")) }.isFailure)
    check(runCatching { handler.handle(byteArrayOf(1)) }.isFailure && exchanges == 2)
    check(runCatching { SocksDnsExchange(1080, "test", "test", "resolver.example") }.isFailure)
    println("DNS regression checks passed")
}
