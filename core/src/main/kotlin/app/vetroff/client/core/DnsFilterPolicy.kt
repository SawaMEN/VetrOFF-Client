package app.vetroff.client.core

/** Opt-in DNS filtering supports only the three adapters with a plain SOCKS packet bridge. */
object DnsFilterPolicy {
    fun supported(protocol: Protocol): Boolean =
        protocol in setOf(Protocol.SUDOKU, Protocol.HYSTERIA, Protocol.MIERU)

    fun rules(text: String): String {
        require(text.length <= 32768)
        val lines = text.lineSequence().map(String::trim).filter(String::isNotEmpty).distinct().toList()
        require(lines.size <= DomainPolicy.LIMIT)
        val policy = lines.joinToString("\n") { "BLOCK $it" }
        DomainPolicy.parse(policy)
        return lines.joinToString("\n")
    }

    fun create(text: String): DomainPolicy =
        DomainPolicy.parse(rules(text).lineSequence().filter(String::isNotEmpty).joinToString("\n") { "BLOCK $it" })
}
