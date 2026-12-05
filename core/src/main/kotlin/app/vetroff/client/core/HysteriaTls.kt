package app.vetroff.client.core

import java.net.URLDecoder

/** Override only documented Hysteria2 URI parameters. Do not change verification policy. */
object HysteriaTls {
    private val label = Regex("[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?")
    private val plainPin = Regex("[0-9a-fA-F]{64}")
    private val colonPin = Regex("[0-9a-fA-F]{2}(?::[0-9a-fA-F]{2}){31}")

    fun validSni(value: String): Boolean =
        value.length in 1..253 && value.split('.').all(label::matches) &&
            value.any { it in 'a'..'z' || it in 'A'..'Z' }

    fun validPin(value: String): Boolean = plainPin.matches(value) || colonPin.matches(value)

    fun effectiveLink(profile: Profile): String {
        if (profile.protocol != Protocol.HYSTERIA || (profile.tlsSni == null && profile.tlsPin == null))
            return profile.link
        val link = profile.link.substringBefore('#')
        val fragment = profile.link.substring(link.length)
        val overrides = linkedMapOf<String, String>()
        profile.tlsSni?.let { overrides["sni"] = it }
        profile.tlsPin?.let { overrides["pinSHA256"] = it.replace(":", "").lowercase(java.util.Locale.ROOT) }
        val fields = link.substringAfter('?', "").split('&').filter { field ->
            field.isNotEmpty() && URLDecoder.decode(field.substringBefore('='), "UTF-8") !in overrides
        }
        val query = (fields + overrides.map { (key, value) -> "$key=$value" }).joinToString("&")
        return link.substringBefore('?') + "?" + query + fragment
    }
}
