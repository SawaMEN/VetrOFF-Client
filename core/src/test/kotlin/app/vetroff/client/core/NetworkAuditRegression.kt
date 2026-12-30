package app.vetroff.client.core

internal fun networkAuditRegression() {
    val opts = AuditOptions(automatic = true, minutes = 30)
    check(!AuditOptions().automatic && AuditOptions.decode(opts.encode()) == opts)
    val none = opts.copy(enabled = false, services = emptySet(), leaks = emptySet(), direct = emptySet())
    check(AuditOptions.decode(none.encode()) == none && !none.canCheck)
    check(AuditOptions.decode("""{"services":["bad://private"],"minutes":0}""").services.isEmpty())
    check(AuditSites.hosts.size == AuditSites.services.size)
    val fail = SiteReply(0, 0)
    val ok = SiteReply(200, 30)
    val missing = opts.direct.associateWith { fail }
    val blocked = missing + opts.domestic.take(2).associate { it.host to ok }
    val other = missing + opts.domestic.drop(1).associate { it.host to ok }
    val opens = blocked + (opts.foreign.first().host to SiteReply(403, 55))
    check(AccessPolicy.evaluate(opts, missing) == AccessState.INCONCLUSIVE)
    check(AccessPolicy.evaluate(opts, blocked) == AccessState.CONFIRMING)
    check(AccessPolicy.evaluate(opts, blocked, blocked) == AccessState.RESTRICTED)
    check(AccessPolicy.evaluate(opts, blocked, other) == AccessState.INCONCLUSIVE)
    check(AccessPolicy.evaluate(opts, blocked - opts.foreign.first().host, blocked) == AccessState.INCONCLUSIVE)
    check(AccessPolicy.evaluate(opts, opens, blocked) == AccessState.OPEN)
    check(AccessPolicy.evaluate(opts, blocked, opens) == AccessState.INCONCLUSIVE)
    check(!opts.copy(direct = opts.domestic.map { it.host }.toSet()).canCheck)
    val one = LeakResult.addresses(LeakCheck.IPV4, """{"ip":"203.0.113.1"}""")
    check(one.single() == "203.0.113.1")
    check(LeakResult.addresses(LeakCheck.IPV4, """{"ip":"::1"}""").isEmpty())
    check(LeakResult.addresses(LeakCheck.IPV6, """{"ip":"fd00::1"}""").isEmpty())
    check(LeakResult.addresses(LeakCheck.DNS, """{"ip":{"127.0.0.1":1,"203.0.113.1":3}}""") == one)
    val a = LeakResult.addresses(LeakCheck.IPV6, """{"ip":"2001:db8::1"}""")
    val b = LeakResult.addresses(LeakCheck.IPV6, """{"ip":"2001:db8:0:0:0:0:0:1"}""")
    check(LeakResult(a, b).signal(LeakCheck.IPV6) == LeakSignal.SAME_IP)
    check(LeakResult(one, one).signal(LeakCheck.DNS) == LeakSignal.SHARED_DNS)
    check(LeakResult(one, emptySet()).signal(LeakCheck.IPV4) == LeakSignal.NO_TUNNEL)
    check(LeakResult(emptySet(), one).signal(LeakCheck.IPV4) == LeakSignal.NO_BASELINE)
    check(LeakResult(one, setOf("203.0.113.2")).signal(LeakCheck.IPV4) == LeakSignal.DIFFERENT)
    println("Whitelist, service and leak checks passed")
}
