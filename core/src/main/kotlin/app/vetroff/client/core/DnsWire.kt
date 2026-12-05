package app.vetroff.client.core

import java.net.InetAddress
import java.util.Locale

/** Bounded DNS wire parsing. Does not resolve names or trust authority/additional addresses. */
object DnsWire {
    const val A = 1
    const val AAAA = 28
    private const val CNAME = 5
    private const val IN = 1
    private const val MAX_RECORDS = 256

    data class Question(val name: String, val type: Int, val dnsClass: Int)
    data class Query(val id: Int, val flags: Int, val question: Question, val questionEnd: Int)
    data class Address(val ip: InetAddress, val ttlSeconds: Long)
    data class Answer(val question: Question, val addresses: List<Address>)

    private data class Name(val text: String, val end: Int)
    private data class Record(val owner: String, val type: Int, val dnsClass: Int,
                              val ttl: Long, val start: Int, val end: Int)
    private class Reader(val data: ByteArray) {
        init { require(data.size in 12..65535) }
        fun byte(at: Int): Int {
            require(at in data.indices) { "Truncated DNS packet" }
            return data[at].toInt() and 255
        }
        fun u16(at: Int): Int = (byte(at) shl 8) or byte(at + 1)
        fun u32(at: Int): Long = (u16(at).toLong() shl 16) or u16(at + 2).toLong()
        fun name(start: Int, compressed: Boolean): Name {
            var pos = start
            var end = -1
            var size = 1
            var jumps = 0
            val labels = mutableListOf<String>()
            while (true) {
                val n = byte(pos)
                if (n == 0) return Name(labels.joinToString(".").lowercase(Locale.ROOT),
                    if (end < 0) pos + 1 else end)
                if (n and 0xc0 == 0xc0) {
                    require(compressed && ++jumps <= 32) { "DNS compression limit" }
                    val target = ((n and 63) shl 8) or byte(pos + 1)
                    require(target >= 12 && target < pos) { "Invalid DNS pointer" }
                    if (end < 0) end = pos + 2
                    pos = target
                    continue
                }
                require(n in 1..63 && pos + 1 + n <= data.size)
                size += n + 1
                require(size <= 255)
                val label = buildString {
                    repeat(n) { i ->
                        val c = byte(pos + 1 + i).toChar()
                        require(c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '-' || c == '_')
                        append(c)
                    }
                }
                labels.add(label)
                pos += n + 1
            }
        }
        fun question(at: Int): Pair<Question, Int> {
            val name = name(at, false)
            return Question(name.text, u16(name.end), u16(name.end + 2)) to (name.end + 4)
        }
        fun record(at: Int): Record {
            val name = name(at, true)
            val h = name.end
            val start = h + 10
            val end = start + u16(h + 8)
            require(end <= data.size)
            return Record(name.text, u16(h), u16(h + 2), u32(h + 4), start, end)
        }
    }

    /** Single-question ordinary query, optionally one EDNS OPT record. */
    fun query(packet: ByteArray): Query? = runCatching {
        val r = Reader(packet)
        val flags = r.u16(2)
        require(flags and 0xf800 == 0 && flags and 0x0200 == 0)
        require(r.u16(4) == 1 && r.u16(6) == 0 && r.u16(8) == 0 && r.u16(10) <= 1)
        val (question, end) = r.question(12)
        require(question.name.isNotEmpty() && question.dnsClass == IN && question.type > 0)
        if (r.u16(10) == 1) {
            val opt = r.record(end)
            require(opt.owner.isEmpty() && opt.type == 41 && opt.end == packet.size)
        } else require(end == packet.size)
        Query(r.u16(0), flags, question, end)
    }.getOrNull()

    /** Validate transaction ID and question, then extract only answer-chain A/AAAA records. */
    fun answer(query: Query, packet: ByteArray): Answer? = runCatching {
        val r = Reader(packet)
        val flags = r.u16(2)
        require(r.u16(0) == query.id && flags and 0xf800 == 0x8000 && r.u16(4) == 1)
        val (question, end) = r.question(12)
        require(question == query.question)
        val answers = r.u16(6)
        val total = answers + r.u16(8) + r.u16(10)
        require(total <= MAX_RECORDS)
        var at = end
        val records = ArrayList<Record>(answers)
        var extendedError = false
        repeat(total) { index ->
            val record = r.record(at)
            if (index < answers) records.add(record)
            if (record.type == 41 && record.ttl ushr 24 != 0L) extendedError = true
            at = record.end
        }
        require(at == packet.size)
        // Truncated and error responses can be forwarded, but must never contribute cache entries.
        if (flags and 0x020f != 0 || extendedError || question.type !in listOf(A, AAAA)) {
            return Answer(question, emptyList())
        }
        var name = question.name
        var ttl = Long.MAX_VALUE
        val visited = mutableSetOf<String>()
        while (true) {
            require(visited.add(name) && visited.size <= 16) { "CNAME loop or depth limit" }
            val aliases = records.filter { it.owner == name && it.type == CNAME && it.dnsClass == IN }
            if (aliases.isEmpty()) break
            require(records.none { it.owner == name && it.dnsClass == IN && it.type in listOf(A, AAAA) })
            val targets = aliases.map {
                val target = r.name(it.start, true)
                require(target.end == it.end && target.text.isNotEmpty())
                ttl = minOf(ttl, it.ttl)
                target.text
            }.distinct()
            require(targets.size == 1)
            name = targets.single()
        }
        val addresses = records.filter { it.owner == name && it.type == question.type && it.dnsClass == IN }
            .map {
                val length = if (question.type == A) 4 else 16
                require(it.end - it.start == length)
                val ip = InetAddress.getByAddress(packet.copyOfRange(it.start, it.end))
                require(ip.address.size == length)
                Address(ip, minOf(ttl, it.ttl))
            }
        // A DNS RRset shares the shortest TTL, including aliases.
        val minTtl = addresses.minOfOrNull { it.ttlSeconds } ?: 0L
        Answer(question, addresses.distinctBy { it.ip }.map { it.copy(ttlSeconds = minTtl) })
    }.getOrNull()

    /** Refuse a policy-blocked query without claiming the domain does not exist. */
    fun refused(packet: ByteArray, query: Query): ByteArray = shortReply(packet, query, 0x8005)
    fun failure(packet: ByteArray, query: Query): ByteArray = shortReply(packet, query, 0x8002)
    fun truncated(packet: ByteArray, query: Query): ByteArray = shortReply(packet, query, 0x8200)

    private fun shortReply(packet: ByteArray, query: Query, response: Int): ByteArray = packet.copyOf(query.questionEnd).apply {
        val flags = response or (query.flags and 0x0110)
        this[2] = (flags shr 8).toByte()
        this[3] = flags.toByte()
        for (i in 6..11) this[i] = 0
    }
}
