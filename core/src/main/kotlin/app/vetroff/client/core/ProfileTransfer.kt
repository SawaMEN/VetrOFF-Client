package app.vetroff.client.core

object ProfileTransfer {
    fun text(profile: Profile): String = when {
        profile.protocol == Protocol.NAIVE && (profile.link.startsWith("https://") || profile.link.startsWith("quic://")) ->
            "naive+${profile.link}"
        else -> profile.link
    }
}
