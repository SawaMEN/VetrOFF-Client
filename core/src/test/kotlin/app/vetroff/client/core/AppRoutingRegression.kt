package app.vetroff.client.core

internal fun appRoutingRegression() {
    val ozon = "ru.ozon.app.android"
    val player = "com.google.android.youtube"
    val music = "com.google.android.apps.youtube.music"
    val browser = "com.android.chrome"
    val group = setOf(player, music)
    val all = AppRouting(AppRoutingMode.ALL, setOf(ozon), setOf(browser))
    val exceptOzon = checkNotNull(all.assign(setOf(ozon), false))
    check(exceptOzon.excluded == setOf(ozon) && exceptOzon.usesVpn(browser))
    check(exceptOzon.assign(group, true) == exceptOzon)
    val toggled = checkNotNull(exceptOzon.assign(group, false))
    check(!toggled.usesVpn(ozon) && !toggled.usesVpn(player) && toggled.usesVpn(browser))
    check(toggled.assign(group, true) == exceptOzon)
    val only = all.copy(mode = AppRoutingMode.INCLUDE, included = setOf(ozon, player))
    val withoutOzon = checkNotNull(only.assign(setOf(ozon), false))
    check(withoutOzon.mode == AppRoutingMode.INCLUDE && withoutOzon.included == setOf(player))
    check(!withoutOzon.usesVpn(browser) && withoutOzon.assign(group, false) == null)
    val blocked = AppliedAppRoutes(false, intArrayOf(1234))
    check(blocked.path(1234, false) == AppPath.DIRECT)
    check(blocked.path(1234, true) == AppPath.BLOCKED)
    check(blocked.path(2345, true) == AppPath.VPN)
    check(AppliedAppRoutes(true, intArrayOf(1234)).path(1234, true) == AppPath.VPN)
    check(AppliedAppRoutes(true, intArrayOf(1234)).path(2345, false) == AppPath.DIRECT)

    // Exercise every possible selection, inactive list, mode and group for four packages.
    val pkgs = listOf(ozon, player, music, browser)
    val sets = (0..15).map { mask -> pkgs.filterIndexed { i, _ -> mask and (1 shl i) != 0 }.toSet() }
    for (mode in AppRoutingMode.entries) for (included in sets) for (excluded in sets) {
        if (mode == AppRoutingMode.INCLUDE && included.isEmpty()) continue
        val before = AppRouting(mode, included, excluded)
        for (targets in sets) for (vpn in listOf(false, true)) {
            val after = before.assign(targets, vpn)
            if (after == null) {
                check(!vpn && mode == AppRoutingMode.INCLUDE && targets.containsAll(included))
                continue
            }
            for (p in pkgs) check(after.usesVpn(p) == if (p in targets) vpn else before.usesVpn(p))
            check(after.assign(targets, vpn) == after)
        }
    }
    println("Per-app routing, Ozon, group edits and lockdown checks passed")
}
