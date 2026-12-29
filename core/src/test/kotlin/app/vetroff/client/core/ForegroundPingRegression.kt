package app.vetroff.client.core

internal fun foregroundPingRegression() {
    val policy = ForegroundPing()
    val active = Profile("1", "A", Protocol.HYSTERIA, "hy2://a.example", "group")
    val other = active.copy(id = "2", link = "hy2://b.example")
    val list = listOf(active.copy(id = "3", removedFromSubscription = true),
        other.copy(subscription = "another"), active, other)
    check(policy.next(active, list, 0, true) == null)
    check(policy.next(active, list, 0, false) == active)
    check(policy.next(active, list, 100, false) == active)
    policy.started(active, 100)
    check(policy.next(active, emptyList(), 101, false) == null)
    check(policy.next(active, list, 101, false) == other)
    policy.started(other, 101)
    check(policy.next(active, list, 60_099, false) == null)
    check(policy.next(active, list, 60_100, false) == active)
    policy.started(active, 60_100)
    check(policy.next(active, list, 60_101, false) == other)
    policy.retain(setOf(other))
    check(policy.next(active, list, 60_102, false) == active)
    policy.started(active, 60_102)
    policy.reset()
    check(policy.next(active, emptyList(), 60_103, false) == active)
    println("Foreground ping checks passed")
}
