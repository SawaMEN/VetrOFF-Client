package app.vetroff.client

internal enum class AppRoutingMode(val title: String) {
    ALL("Все приложения"),
    INCLUDE("Только выбранные через VPN"),
    EXCLUDE("Выбранные вне VPN"),
}

internal data class AppRouting(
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
}
