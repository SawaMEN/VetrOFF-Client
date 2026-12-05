package app.vetroff.client.core

fun main() {
    val first = TrafficCounters(1000, 2000, 1000)
    val next = TrafficCounters(1500, 3000, 1500)
    check(next.sample(first) == TrafficSample(1500, 3000, 1000, 2000))
    check(first.sample(null).receivedPerSecond == null)
    check(first.sample(next).sentPerSecond == null)
    check(first.sample(first).receivedPerSecond == null)

    val one = Profile("1", "Zulu", Protocol.HYSTERIA, "hy2://example.com", mtuOverride = 1400)
    val two = Profile("2", "Alpha", Protocol.NAIVE, "naive+https://example.com")
    val three = Profile("3", "Beta", Protocol.HYSTERIA, "hy2://other.example.com")
    val profiles = listOf(one, two, three)
    check(listServers(profiles, "", ServerOrder.DEFAULT, emptyMap()) == profiles)
    check(listServers(profiles, "alpha", ServerOrder.NAME, emptyMap()) == listOf(two))
    check(listServers(profiles, "hysteria", ServerOrder.NAME, emptyMap()) == listOf(three, one))
    check(listServers(profiles, "", ServerOrder.LATENCY,
        mapOf(one to ServerProbeResult.Failed, three to ServerProbeResult.Success(10))) == listOf(three, two, one))

    val state = Profiles(profiles, one.id)
    check(ProfileBackup.decode(ProfileBackup.encode(state).toString(Charsets.UTF_8)) == state)
    check(runCatching { one.copy(mtuOverride = 1279) }.isFailure)
    check(runCatching { one.copy(mtuOverride = 1501) }.isFailure)
    val invalid = org.json.JSONArray().put(org.json.JSONObject()
        .put("id", "1").put("name", "a").put("protocol", "HYSTERIA")
        .put("link", "hy2://example.com").put("mtuOverride", "1400"))
    check(runCatching { ProfileJson.readProfiles(invalid, strict = true) }.isFailure)
    check(ProfileJson.readProfiles(invalid).single().mtuOverride == null)

    val source = Subscription("sub", "Example", "https://example.com/sub")
    val existing = one.copy(subscription = source.id)
    val refreshed = Profiles(listOf(existing), existing.id, listOf(source))
        .refreshSubscription(source, listOf(SubscriptionImport.Entry(protocol = existing.protocol, link = existing.link, name = "Updated")), 1000, null)
    check(refreshed.entries.single().id == existing.id)
    check(refreshed.entries.single().mtuOverride == 1400)

    val history = (1L..25L).map {
        ConnectionCheckHistory.Entry(it, Protocol.HYSTERIA, ConnectionCheckHistory.Scope.PROFILE,
            ConnectionCheckHistory.Outcome.SUCCESS, it)
    }
    check(ConnectionCheckHistory.decode(ConnectionCheckHistory.encode(history)) == history.take(20))
    check(ConnectionCheckHistory.decode("invalid").isEmpty())
    check((0 until RecoveryPolicy.MAX_RETRIES).map(RecoveryPolicy::delayMillis) == listOf(2000L, 4000L, 8000L, 16000L))
    check(RecoveryPolicy.delayMillis(-1) == 2000L)
    check(RecoveryPolicy.delayMillis(Int.MAX_VALUE) == 16000L)
    check(!RecoveryPolicy.canReset(59_999L))
    check(RecoveryPolicy.canReset(60_000L))
    println("Core regression checks passed")
}
