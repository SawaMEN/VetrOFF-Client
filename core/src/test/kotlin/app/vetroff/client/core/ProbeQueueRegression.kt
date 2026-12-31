package app.vetroff.client.core

internal fun probeQueueRegression() {
    val servers = (1..5).map { Profile("$it", "server $it", Protocol.HYSTERIA, "hy2://$it.example") }
    val (a, b, c, d, e) = servers
    val inFlight = mutableMapOf<Profile, (ServerProbeResult) -> Unit>()
    val queue = ProbeQueue({ profile, done ->
        check(inFlight.put(profile, done) == null)
        check(inFlight.size <= ProbeQueue.LIMIT)
        val cancel: () -> Unit = { inFlight.remove(profile) }
        cancel
    }, {})
    fun finish(p: Profile, ms: Long) = inFlight.remove(p)!!(ServerProbeResult.Success(ms))

    queue.batch(servers)
    check(inFlight.keys == setOf(a, b))
    var single: ServerProbeResult? = null
    queue.test(e) { single = it }
    queue.test(e) { error("duplicate request") }
    check(inFlight.keys == setOf(a, b, e))
    finish(e, 27)
    check(single == ServerProbeResult.Success(27) && queue.completed == 1 && queue.total == 5)
    var best: Profile? = null
    queue.batch(servers) { best = it }
    finish(b, 61)
    finish(a, 100)
    finish(c, 34)
    finish(d, 99)
    check(best == e && !queue.testingBatch && inFlight.isEmpty())

    queue.refresh(a)
    check(queue.results[a] == ServerProbeResult.Success(100))
    queue.test(a) { single = it }
    queue.batch(servers)
    queue.pauseRefresh()
    queue.cancelBatch()
    check(inFlight.keys == setOf(a) && queue.results[a] == ServerProbeResult.Running)
    finish(a, 42)
    check(single == ServerProbeResult.Success(42))
    queue.test(b) { error("cancelled callback") }
    queue.test(d) { single = it }
    queue.cancelTest(b)
    check(inFlight.keys == setOf(d) && queue.results[b] == ServerProbeResult.Success(61))
    finish(d, 77)
    check(single == ServerProbeResult.Success(77))

    queue.batch(servers) { error("must not switch after a manual selection") }
    queue.cancelSelection()
    queue.test(b) { error("removed profile") }
    val removed = inFlight.getValue(b)
    queue.retain(servers.toSet() - b)
    removed(ServerProbeResult.Success(1))
    check(b !in queue.results && b !in queue.individual)
    val late = inFlight.getValue(a)
    queue.reset()
    queue.test(a) { single = it }
    late(ServerProbeResult.Failed)
    check(queue.results[a] == ServerProbeResult.Running && !queue.testingBatch)
    finish(a, 52)
    check(single == ServerProbeResult.Success(52) && inFlight.isEmpty())
    println("Independent and shared probe checks passed")
}
