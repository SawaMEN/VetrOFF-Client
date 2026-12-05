package app.vetroff.client.core

import java.net.IDN
import java.util.Locale

/** Offline domain-policy model; not an active packet router or DNS resolver. */
enum class DomainAction { TUNNEL, DIRECT, BLOCK }

class DomainPolicy private constructor(private val rules: List<Rule>) {
    private data class Rule(val name: String, val subdomains: Boolean, val action: DomainAction)

    fun decide(host: String, lockdown: Boolean = false): DomainAction {
        val name = normalize(host) ?: return DomainAction.TUNNEL
        val match = rules.firstOrNull {
            if (it.subdomains) name.endsWith("." + it.name) else name == it.name
        }
        val action = match?.action ?: DomainAction.TUNNEL
        return if (lockdown && action == DomainAction.DIRECT) DomainAction.TUNNEL else action
    }

    companion object {
        const val LIMIT = 256

        /** Each nonempty line: TUNNEL|DIRECT|BLOCK followed by example.org or *.example.org. */
        fun parse(text: String): DomainPolicy {
            require(text.length <= 65536) { "Too many rule characters" }
            val lines = text.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
            require(lines.size <= LIMIT) { "Too many domain rules" }
            val byPattern = linkedMapOf<Pair<String, Boolean>, Rule>()
            for (line in lines) {
                val parts = line.split(Regex("\\s+"))
                require(parts.size == 2) { "Expected action and domain" }
                val action = DomainAction.entries.firstOrNull { it.name == parts[0].uppercase(Locale.ROOT) }
                    ?: throw IllegalArgumentException("Unknown domain action")
                val subdomains = parts[1].startsWith("*.")
                val name = requireNotNull(normalize(parts[1].removePrefix("*."))) { "Invalid domain" }
                val key = name to subdomains
                val rule = Rule(name, subdomains, action)
                require(byPattern[key]?.action?.let { it == action } != false) { "Conflicting duplicate rule" }
                byPattern[key] = rule
            }
            val ordered = byPattern.values.sortedWith(
                compareByDescending<Rule> { it.name.count { c -> c == '.' } }
                    .thenBy { it.subdomains }
                    .thenByDescending { it.name.length }
            )
            return DomainPolicy(ordered)
        }

        private fun normalize(value: String): String? {
            if (value.length !in 1..254 || value.any { it.isWhitespace() || it in ":/\\@?#*%" }) return null
            return runCatching {
                val name = IDN.toASCII(value.removeSuffix("."), IDN.USE_STD3_ASCII_RULES).lowercase(Locale.ROOT)
                val labels = name.split('.')
                name.takeIf {
                    it.length in 1..253 && labels.size >= 2 &&
                        labels.all { label -> label.length in 1..63 } &&
                        labels.last().any { c -> c in 'a'..'z' } &&
                        IpRange.numeric(it) == null
                }
            }.getOrNull()
        }
    }
}
