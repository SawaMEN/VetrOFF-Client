package app.vetroff.client.core

enum class AppRoutingMode { ALL, INCLUDE, EXCLUDE }

enum class AppPath { VPN, DIRECT, BLOCKED }

data class AppRouting(
    val mode: AppRoutingMode,
    val included: Set<String>,
    val excluded: Set<String>,
) {
    val selection: Set<String> get() = when (mode) {
        AppRoutingMode.ALL -> emptySet()
        AppRoutingMode.INCLUDE -> included
        AppRoutingMode.EXCLUDE -> excluded
    }

    fun withSelection(packages: Set<String>): AppRouting = when (mode) {
        AppRoutingMode.ALL -> this
        AppRoutingMode.INCLUDE -> copy(included = packages)
        AppRoutingMode.EXCLUDE -> copy(excluded = packages)
    }

    /** Whether the saved per-app rule puts this package into Android's VPN. */
    fun usesVpn(pkg: String): Boolean = (pkg in selection) == (mode == AppRoutingMode.INCLUDE)

    /**
     * Change just these apps. Never revive a dormant list or invert every other app.
     * Android cannot express "include none" with an empty allowlist.
     */
    fun assign(packages: Set<String>, viaVpn: Boolean): AppRouting? {
        if (packages.isEmpty()) return this
        return when (mode) {
            AppRoutingMode.ALL -> if (viaVpn) this else copy(mode = AppRoutingMode.EXCLUDE, excluded = packages)
            AppRoutingMode.EXCLUDE -> copy(excluded = if (viaVpn) excluded - packages else excluded + packages)
            AppRoutingMode.INCLUDE -> {
                val next = if (viaVpn) included + packages else included - packages
                if (next.isEmpty()) null else copy(included = next)
            }
        }
    }
}

/** Snapshot of the applications accepted by the VPN builder. Android assigns routes per UID. */
class AppliedAppRoutes(val include: Boolean, uids: IntArray) {
    private val selected = uids.toSet()

    fun path(uid: Int, lockdown: Boolean): AppPath = when {
        (uid in selected) == include -> AppPath.VPN
        lockdown -> AppPath.BLOCKED
        else -> AppPath.DIRECT
    }
}
