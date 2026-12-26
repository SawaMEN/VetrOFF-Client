package app.vetroff.client.core

import java.util.Locale

/** Offline region/country badge extraction from server names (flags, ISO codes, or common names). */
data class ServerRegion(val code: String, val flag: String)

object ServerRegionDetector {
    private val known = mapOf(
        "DE" to listOf("germany", "frankfurt", "berlin", "munich", "германия", "франкфурт"),
        "NL" to listOf("netherlands", "amsterdam", "holland", "нидерланды", "амстердам", "голландия"),
        "US" to listOf("united states", "usa", "america", "new york", "dallas", "miami", "los angeles", "seattle", "ashburn", "сша", "америка"),
        "FI" to listOf("finland", "helsinki", "финляндия", "хельсинки"),
        "GB" to listOf("united kingdom", "london", "britain", "uk", "великобритания", "лондон", "англия"),
        "FR" to listOf("france", "paris", "марсель", "франция", "париж"),
        "SE" to listOf("sweden", "stockholm", "швеция", "стокгольм"),
        "CH" to listOf("switzerland", "zurich", "швейцария", "цюрих"),
        "AT" to listOf("austria", "vienna", "австрия", "вена"),
        "PL" to listOf("poland", "warsaw", "польша", "варшава"),
        "CZ" to listOf("czech", "prague", "чехия", "прага"),
        "LV" to listOf("latvia", "riga", "латвия", "рига"),
        "LT" to listOf("lithuania", "vilnius", "литва", "вильнюс"),
        "EE" to listOf("estonia", "tallinn", "эстония", "таллин"),
        "TR" to listOf("turkey", "istanbul", "турция", "стамбул"),
        "KZ" to listOf("kazakhstan", "almaty", "astana", "казахстан", "алматы"),
        "SG" to listOf("singapore", "сингапур"),
        "JP" to listOf("japan", "tokyo", "osaka", "япония", "токио"),
        "HK" to listOf("hong kong", "hongkong", "гонконг"),
        "KR" to listOf("korea", "seoul", "корея", "сеул"),
        "CA" to listOf("canada", "toronto", "montreal", "канада", "торонто"),
        "IT" to listOf("italy", "milan", "rome", "италия", "милан"),
        "ES" to listOf("spain", "madrid", "испания", "мадрид"),
        "NO" to listOf("norway", "oslo", "норвегия", "осло"),
        "UA" to listOf("ukraine", "kyiv", "украина", "киев"),
        "RU" to listOf("russia", "moscow", "spb", "россия", "москва"),
        "AE" to listOf("uae", "dubai", "оаэ", "дубай"),
        "IL" to listOf("israel", "tel aviv", "израиль"),
        "AU" to listOf("australia", "sydney", "австралия", "сидней"),
        "BR" to listOf("brazil", "sao paulo", "бразилия"),
        "IN" to listOf("india", "mumbai", "индия"),
    )

    private val codeToken = Regex("(?:^|[\\s\\[\\(\\-_|/])([A-Z]{2})(?=$|[\\s\\]\\)\\-_|/0-9])")

    fun detect(name: String): ServerRegion? {
        extractEmojiFlag(name)?.let { return it }
        val lower = name.lowercase(Locale.ROOT)
        for ((code, keywords) in known) {
            if (keywords.any { lower.contains(it) }) return ServerRegion(code, flagEmoji(code))
        }
        val match = codeToken.find(name)
        if (match != null) {
            val raw = match.groupValues[1]
            val normalized = if (raw == "UK") "GB" else raw
            if (normalized in known) return ServerRegion(normalized, flagEmoji(normalized))
        }
        return null
    }

    private fun extractEmojiFlag(text: String): ServerRegion? {
        var i = 0
        while (i < text.length) {
            val first = Character.codePointAt(text, i)
            val step = Character.charCount(first)
            if (first in 0x1F1E6..0x1F1FF && i + step < text.length) {
                val second = Character.codePointAt(text, i + step)
                if (second in 0x1F1E6..0x1F1FF) {
                    val c1 = ('A'.code + (first - 0x1F1E6)).toChar()
                    val c2 = ('A'.code + (second - 0x1F1E6)).toChar()
                    val code = "$c1$c2"
                    return ServerRegion(code, flagEmoji(code))
                }
            }
            i += step
        }
        return null
    }

    fun flagEmoji(iso2: String): String {
        val upper = iso2.uppercase(Locale.ROOT)
        if (upper.length != 2 || upper.any { it !in 'A'..'Z' }) return ""
        return buildString {
            appendCodePoint(0x1F1E6 + (upper[0] - 'A'))
            appendCodePoint(0x1F1E6 + (upper[1] - 'A'))
        }
    }
}
