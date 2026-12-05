package app.vetroff.client.core

import java.net.InetAddress

fun udpDnsRegression() {
    val payload = ByteArray(12)
    val ipv4 = ByteArray(28 + payload.size).apply {
        this[0] = 0x45; this[3] = size.toByte(); this[9] = 17
        byteArrayOf(10, 0, 0, 1, 9, 9, 9, 9).copyInto(this, 12)
        this[20] = 0x12; this[21] = 0x34; this[23] = 53; this[25] = 20
        payload.copyInto(this, 28)
    }
    val resolvers = setOf(InetAddress.getByName("9.9.9.9"))
    val request = checkNotNull(UdpDnsPacket.parse(ipv4, ipv4.size, resolvers))
    val answer = checkNotNull(request.reply(payload, 1500))
    check(answer.copyOfRange(12, 16).contentEquals(byteArrayOf(9,9,9,9)))
    check(answer.copyOfRange(16, 20).contentEquals(byteArrayOf(10,0,0,1)))
    check(answer.copyOfRange(20, 24).contentEquals(byteArrayOf(0,53,0x12,0x34)))
    check(answer.copyOfRange(28, answer.size).contentEquals(payload))
    fun sum(data: ByteArray): Int {
        var sum = 0
        for (i in data.indices step 2) sum += ((data[i].toInt() and 255) shl 8) or
            (if (i + 1 < data.size) data[i + 1].toInt() and 255 else 0)
        while (sum > 65535) sum = (sum and 65535) + (sum ushr 16)
        return sum
    }
    check(sum(answer.copyOfRange(0,20)) == 65535)
    check(sum(answer.copyOfRange(12,20) + byteArrayOf(0,17,0,20) + answer.copyOfRange(20,answer.size)) == 65535)
    check(request.reply(ByteArray(1500), 1500) == null)
    check(UdpDnsPacket.parse(ipv4, ipv4.size, emptySet()) == null)
    check(UdpDnsPacket.parse(ipv4.copyOf().apply { this[6] = 0x20 }, ipv4.size, resolvers) == null)
    check(UdpDnsPacket.parse(ipv4, ipv4.size - 1, resolvers) == null)
    val src6 = InetAddress.getByName("2001:db8::1").address
    val dst6 = InetAddress.getByName("2620:fe::fe")
    val ipv6 = ByteArray(48 + payload.size).apply {
        this[0] = 0x60; this[5] = 20; this[6] = 17
        src6.copyInto(this,8); dst6.address.copyInto(this,24)
        this[40] = 0x12; this[41] = 0x34; this[43] = 53; this[45] = 20
        payload.copyInto(this,48)
    }
    val request6 = checkNotNull(UdpDnsPacket.parse(ipv6, ipv6.size, setOf(dst6)))
    val answer6 = checkNotNull(request6.reply(payload, 1500))
    check(answer6.copyOfRange(8,24).contentEquals(dst6.address))
    check(answer6.copyOfRange(24,40).contentEquals(src6))
    check(sum(answer6.copyOfRange(8,40) + byteArrayOf(0,0,0,20,0,0,0,17) + answer6.copyOfRange(40,answer6.size)) == 65535)
    check(DnsFilterPolicy.rules("example.org\n*.example.org\nexample.org") == "example.org\n*.example.org")
    check(DnsFilterPolicy.create("*.example.org").decide("test.example.org") == DomainAction.BLOCK)
    check(runCatching { DnsFilterPolicy.rules("DIRECT example.org") }.isFailure)
    check(Protocol.entries.count(DnsFilterPolicy::supported) == 3)
    println("UDP DNS regression checks passed")
}
