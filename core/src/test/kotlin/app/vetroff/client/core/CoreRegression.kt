package app.vetroff.client.core

fun main() {
    congestionRegression()
    connectionInfoRegression()
    foregroundPingRegression()
    probeQueueRegression()
    networkAuditRegression()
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
    check(DnsAddress.valid("9.9.9.9", false))
    check(DnsAddress.valid("2620:fe::fe", true))
    check(listOf("localhost", "127.0.0.1", "0.0.0.0", "224.0.0.1", "169.254.1.1", "1.2.3", "01.2.3.4", "256.0.0.1").none { DnsAddress.valid(it, false) })
    check(listOf("::", "::1", "fe80::1", "ff02::1", "::ffff:9.9.9.9", "fe80::1%wlan0", "example.com", "9.9.9.9").none { DnsAddress.valid(it, true) })
    val custom = one.copy(dns4Override = "1.1.1.1", dns6Override = "2606:4700:4700::1111")
    check(custom.effectiveDns("9.9.9.9", "2620:fe::fe") == ("1.1.1.1" to "2606:4700:4700::1111"))
    check(two.effectiveDns("9.9.9.9", "2620:fe::fe") == ("9.9.9.9" to "2620:fe::fe"))
    check(ProfileBackup.decode(ProfileBackup.encode(Profiles(listOf(custom), custom.id)).toString(Charsets.UTF_8)).selected == custom)
    check(runCatching { two.copy(dns4Override = "1.1.1.1") }.isFailure)
    check(runCatching { custom.copy(dns4Override = "example.com") }.isFailure)
    val changed = Profiles(listOf(custom), custom.id).editManualProfile(custom, custom.name, Protocol.NAIVE, two.link).selected!!
    check(changed.dns4Override == null && changed.dns6Override == null)
    val subscribed = custom.copy(subscription = source.id)
    val updated = Profiles(listOf(subscribed), subscribed.id, listOf(source))
        .refreshSubscription(source, listOf(SubscriptionImport.Entry(protocol = subscribed.protocol, link = subscribed.link, name = "Updated")), 1000, null)
    check(updated.entries.single().dns4Override == custom.dns4Override)
    check(updated.entries.single().dns6Override == custom.dns6Override)
    val invalidDns = ProfileJson.writeProfiles(listOf(custom))
    invalidDns.getJSONObject(0).put("dns4Override", "example.com")
    check(runCatching { ProfileJson.readProfiles(invalidDns, strict = true) }.isFailure)
    check(ProfileJson.readProfiles(invalidDns).single().dns4Override == null)
    check(fastestServer(profiles, emptyMap()) == null)
    check(fastestServer(profiles, mapOf(one to ServerProbeResult.Failed, two to ServerProbeResult.Success(20), three to ServerProbeResult.Success(10))) == three)
    check(fastestServer(profiles, mapOf(one to ServerProbeResult.Success(10), two to ServerProbeResult.Success(10))) == one)
    check(fastestServer(profiles, mapOf(one to ServerProbeResult.Success(0), three to ServerProbeResult.Running)) == null)
    val removed = one.copy(removedFromSubscription = true)
    check(fastestServer(listOf(removed, two), mapOf(removed to ServerProbeResult.Success(1), two to ServerProbeResult.Success(100))) == two)
    val pin = "ab".repeat(32)
    check(HysteriaTls.validSni("vpn.example.com"))
    check(!HysteriaTls.validSni("bad host") && !HysteriaTls.validSni("127.0.0.1"))
    check(HysteriaTls.validPin(pin) && HysteriaTls.validPin(pin.chunked(2).joinToString(":")))
    check(!HysteriaTls.validPin("1234"))
    val tlsProfile = one.copy(link = "hy2://pass@example.com?insecure=1&sni=old.example.com&obfs=salamander#name", tlsSni = "new.example.com", tlsPin = pin)
    val effective = HysteriaTls.effectiveLink(tlsProfile)
    check(effective == "hy2://pass@example.com?insecure=1&obfs=salamander&sni=new.example.com&pinSHA256=$pin#name")
    check(HysteriaTls.effectiveLink(one) == one.link)
    check(org.json.JSONObject(ProxyConfig.create(tlsProfile, 1080, "test")).getString("server") == effective.substringBefore('#'))
    check(ProfileBackup.decode(ProfileBackup.encode(Profiles(listOf(tlsProfile), tlsProfile.id)).toString(Charsets.UTF_8)).selected == tlsProfile)
    check(runCatching { two.copy(tlsSni = "example.com") }.isFailure)
    check(HysteriaTls.effectiveLink(tlsProfile.copy(link = "hy2://example.com?%73ni=old&sni=another&x=1")) == "hy2://example.com?x=1&sni=new.example.com&pinSHA256=$pin")
    check(IpRange.parse("192.168.1.23/24").toString() == "192.168.1.0/24")
    check(IpRange.parse("example.com/24") == null)
    check(IpRange.parse("0.0.0.0/0") == null && IpRange.parse("::/0") == null)
    check(IpRange.parse("1.2.3.4/33") == null && IpRange.parse("2001:db8::1/129") == null)
    check(IpRange.parse("::ffff:192.168.1.1/128") == null)
    check(runCatching { RouteExclusions.parse("198.19.0.0/16") }.isFailure)
    check(runCatching { RouteExclusions.parse("fd00:1822::/64") }.isFailure)
    check(runCatching { RouteExclusions.parse("128.0.0.0/1") }.isFailure)
    val ranges = RouteExclusions.parse("192.168.1.5/24\n192.168.1.0/24\n2001:db8::/32\n9.9.9.0/24")
    check(ranges.size == 3)
    check(RouteExclusions.effective(ranges, false, listOf("9.9.9.9"), true, false).size == 1)
    check(RouteExclusions.effective(ranges, true, listOf("9.9.9.9"), true, false).size == 2)
    check(RouteExclusions.effective(ranges, true, listOf("9.9.9.9"), false, false).isEmpty())
    check(RouteExclusions.effective(ranges, true, listOf("9.9.9.9"), true, true).isEmpty())
    check(runCatching { RouteExclusions.parse(List(129) { "10.0.0.0/8" }.joinToString("\n")) }.isFailure)
    val routePlan = RouteExclusions.plan(RouteExclusions.parse("10.0.0.0/8\n10.1.0.0/16\n9.9.9.0/24\n2001:db8::/32"),
        false, listOf("9.9.9.9"), true, false)
    check(routePlan.accepted.map { it.toString() } == listOf("10.0.0.0/8"))
    check(routePlan.rejected.map { it.reason }.toSet() == setOf(RouteExclusions.Rejection.REDUNDANT,
        RouteExclusions.Rejection.DNS_CONFLICT, RouteExclusions.Rejection.IPV6_DISABLED))
    check(RouteExclusions.plan(ranges, true, listOf("9.9.9.9"), false, true).rejected.all { it.reason == RouteExclusions.Rejection.LOCKDOWN })
    check(RouteExclusions.plan(ranges, true, listOf("9.9.9.9"), false, false).rejected.all { it.reason == RouteExclusions.Rejection.UNSUPPORTED_ANDROID })
    check(TunnelRoutePlan.create(Protocol.VETROFF, false, "9.9.9.9", "2620:fe::fe", emptyList(), true, false).ipv6)
    check(TunnelRoutePlan.create(Protocol.NAIVE, true, "9.9.9.9", "2620:fe::fe", emptyList(), true, false).dns == listOf(TunnelRoutePlan.NAIVE_DNS))
    check(listOf(Protocol.SUDOKU, Protocol.HYSTERIA, Protocol.MIERU).all {
        TunnelRoutePlan.create(it, false, "9.9.9.9", "2620:fe::fe", emptyList(), true, false).dns == listOf("9.9.9.9")
    })
    val domain = DomainPolicy.parse("DIRECT *.example.org\nBLOCK bad.example.org\nTUNNEL *.private.example.org\nDIRECT bücher.example")
    check(domain.decide("www.Example.ORG.") == DomainAction.DIRECT)
    check(domain.decide("example.org") == DomainAction.TUNNEL)
    check(domain.decide("notexample.org") == DomainAction.TUNNEL)
    check(domain.decide("bad.example.org") == DomainAction.BLOCK)
    check(domain.decide("a.private.example.org") == DomainAction.TUNNEL)
    check(domain.decide("www.example.org", lockdown = true) == DomainAction.TUNNEL)
    check(domain.decide("bad.example.org", lockdown = true) == DomainAction.BLOCK)
    check(domain.decide("xn--bcher-kva.example") == DomainAction.DIRECT)
    check(domain.decide("192.0.2.1") == DomainAction.TUNNEL)
    check(runCatching { DomainPolicy.parse("DIRECT example.org\nBLOCK EXAMPLE.org") }.isFailure)
    check(runCatching { DomainPolicy.parse("DIRECT https://example.org") }.isFailure)
    check(runCatching { DomainPolicy.parse("DIRECT *") }.isFailure)
    check(runCatching { DomainPolicy.parse(List(257) { "DIRECT example.org" }.joinToString("\n")) }.isFailure)
    check(VetroffTraffic.totals("""{"tcp4":{"tx":10,"rx":20},"tcp6":{"tx":1,"rx":2},"udp4":{"tx":3,"rx":4},""" +
        """"udp6":{"tx":0,"rx":0},"dns53":{"tx":100,"rx":100},"udp443":{"tx":5,"rx":5}}""") == (26L to 14L))
    check(VetroffTraffic.totals("{}") == null)
    val rawUsage = """{"udp4":{"tx":20,"rx":10},"udp_oversize_drops":{"ipv4":4294967296,"ipv6":2}}"""
    val usage = checkNotNull(VetroffTraffic.snapshot(rawUsage))
    check(usage.totals == (10L to 20L) && usage.oversize == (4294967296L to 2L))
    check(checkNotNull(VetroffTraffic.snapshot(rawUsage.replace("4294967296", "-1"))).oversize == null)
    check(checkNotNull(VetroffTraffic.snapshot("""{"udp6":{"tx":1,"rx":2}}""")).oversize == null)
    check(VetroffTraffic.totals("") == null)
    check(VetroffTraffic.totals("not json") == null)
    check(VetroffTraffic.totals("""{"tcp4":{"tx":-1,"rx":2}}""") == null)
    check(VetroffTraffic.totals("""{"tcp4":{"tx":9223372036854775807,"rx":0},"tcp6":{"tx":1,"rx":0}}""") == null)
    check(ReleaseVersion.parse("v0.7.32") == listOf(0, 7, 32))
    check(ReleaseVersion.parse("0.7") == listOf(0, 7))
    check(ReleaseVersion.parse("0.7.32-beta") == null)
    check(ReleaseVersion.parse("") == null)
    check(ReleaseVersion.compare(listOf(0, 7, 32), listOf(0, 7, 31)) > 0)
    check(ReleaseVersion.compare(listOf(0, 8), listOf(0, 7, 99)) > 0)
    check(ReleaseVersion.compare(listOf(1, 0), listOf(1, 0, 0)) == 0)
    val release = ReleaseVersion.latest("""{"tag_name":"v0.7.33","html_url":"https://github.com/SawaMEN/VetrOFF-Client/releases/tag/v0.7.33"}""")
    check(release == ClientRelease("0.7.33", "https://github.com/SawaMEN/VetrOFF-Client/releases/tag/v0.7.33"))
    check(ReleaseVersion.newer("0.7.32", release) == release)
    check(ReleaseVersion.newer("0.7.33", release) == null)
    check(ReleaseVersion.newer("0.8.0", release) == null)
    check(ReleaseVersion.latest("""{"tag_name":"v0.7.33","html_url":"https://github.com/x","prerelease":true}""") == null)
    check(ReleaseVersion.latest("""{"tag_name":"v0.7.33","html_url":"http://example.com/x"}""") == null)
    check(ReleaseVersion.latest("""{"tag_name":"nightly","html_url":"https://github.com/x"}""") == null)
    check(ReleaseVersion.latest("{") == null)
    val releaseListJson = """[
        {"tag_name":"v0.8.0-rc1","html_url":"https://github.com/SawaMEN/VetrOFF-Client/releases/tag/v0.8.0-rc1","prerelease":true},
        {"tag_name":"v0.7.33","html_url":"https://github.com/SawaMEN/VetrOFF-Client/releases/tag/v0.7.33","prerelease":false}
    ]"""
    check(ReleaseVersion.latestFromList(releaseListJson, ReleaseChannel.STABLE)?.version == "0.7.33")
    check(ReleaseVersion.latestFromList(releaseListJson, ReleaseChannel.PRERELEASE)?.version == "0.8.0-rc1")
    check(ReleaseVersion.newer("0.8.0-rc1", ClientRelease("0.8.0", "https://github.com/x")) != null)

    // ChainConfig tests
    val sudokuPayload = java.util.Base64.getUrlEncoder().withoutPadding()
        .encodeToString("""{"h":"exit.example.com","p":8443,"k":"secret","e":"chacha20-poly1305"}""".toByteArray())
    val sudokuExit = Profile("s1", "Sudoku Exit", Protocol.SUDOKU, "sudoku://$sudokuPayload")
    val hy2Entry = Profile("h1", "DE Frankfurt", Protocol.HYSTERIA, "hysteria2://pass@entry.example.com:443?sni=entry.example.com",
        hysteriaUpMbps = 50, hysteriaDownMbps = 200)
    val mieruExit = Profile("m1", "Mieru Exit", Protocol.MIERU,
        """{"profiles":[{"profileName":"p1","user":{"name":"u","password":"p"},"servers":[{"ipAddress":"198.51.100.10","portBindings":[{"port":9000,"protocol":"TCP"}]}]}],"activeProfile":"p1"}""")
    val vetroffNode = Profile("v1", "Vetroff", Protocol.VETROFF, "vetroff://abc@example.com:443")
    check(ChainConfig.canChain(hy2Entry, sudokuExit))
    check(ChainConfig.canChain(hy2Entry, mieruExit))
    check(!ChainConfig.canChain(vetroffNode, sudokuExit))
    check(!ChainConfig.canChain(hy2Entry, hy2Entry))
    check(!ChainConfig.canChain(hy2Entry, vetroffNode))
    check(ChainConfig.extractExitTarget(sudokuExit) == ChainConfig.ExitTarget("exit.example.com", 8443))
    check(ChainConfig.extractExitTarget(mieruExit) == ChainConfig.ExitTarget("198.51.100.10", 9000))
    val sudokuChainJson = org.json.JSONObject(ChainConfig.createExitProxyConfig(sudokuExit, 20001, "pw", 20002))
    check(sudokuChainJson.getString("serverOverride") == "127.0.0.1:20002")
    val mieruChainJson = org.json.JSONObject(ChainConfig.createExitProxyConfig(mieruExit, 20001, "pw", 20002))
    check(mieruChainJson.getJSONArray("profiles").getJSONObject(0).getJSONArray("servers").getJSONObject(0).getString("ipAddress") == "127.0.0.1")
    val hy2Cfg = org.json.JSONObject(ProxyConfig.create(hy2Entry, 12345, "pw"))
    check(hy2Cfg.getJSONObject("bandwidth").getString("up") == "50 mbps")
    check(hy2Cfg.getJSONObject("bandwidth").getString("down") == "200 mbps")

    // LanProxyConfig tests
    val lan = LanProxyConfig(enabled = true, port = 10808, username = "vetroff", password = "secret").validated()
    check(lan.socksUrl("192.168.43.1") == "socks5://vetroff:secret@192.168.43.1:10808")
    check(lan.httpUrl("192.168.43.1") == "http://vetroff:secret@192.168.43.1:10808")
    check(LanProxyConfig.isPrivateIpv4("192.168.43.1"))
    check(LanProxyConfig.isPrivateIpv4("10.0.0.5"))
    check(!LanProxyConfig.isPrivateIpv4("8.8.8.8"))
    check(LanProxyConfig.isLocalOnly("127.0.0.1"))
    check(runCatching { LanProxyConfig(port = 80).validated() }.isFailure)

    // TrafficFilterState tests
    val filters = TrafficFilterState(blockAds = true, blockTelemetry = true, blockMalware = true, customRules = "ads.example.com")
    check(filters.anyActive && filters.ruleCount() > 50 && filters.ruleCount() <= DomainPolicy.LIMIT)
    check(DnsFilterPolicy.create(filters.effectiveRules()).decide("sub.doubleclick.net", false) == DomainAction.BLOCK)

    // ServerRegionDetector tests
    check(ServerRegionDetector.detect("🇩🇪 Frankfurt 1")?.code == "DE")
    check(ServerRegionDetector.detect("Netherlands - AMS")?.code == "NL")
    check(ServerRegionDetector.detect("[US] New York")?.code == "US")
    check(ServerRegionDetector.detect("Local Server") == null)

    // ProfileForm tests
    val hy2Parsed = checkNotNull(ProfileForm.parseHysteria("hysteria2://myauth@hy.example.com:8443?sni=sni.example.com&obfs=gecko&obfs-password=op&ech=QUJDRA&mport=20000-50000&insecure=1#MyHy2"))
    check(hy2Parsed.host == "hy.example.com" && hy2Parsed.port == 8443 && hy2Parsed.auth == "myauth" && hy2Parsed.sni == "sni.example.com" && hy2Parsed.obfs == "gecko" && hy2Parsed.ech == "QUJDRA" && hy2Parsed.mport == "20000-50000" && hy2Parsed.insecure)
    val hy2Built = ProfileForm.buildHysteria(hy2Parsed, "MyHy2")
    check(Protocol.HYSTERIA.accepts(hy2Built) && "mport=20000-50000" in hy2Built && "ech=QUJDRA" in hy2Built)
    val hy2AuthHop = checkNotNull(ProfileForm.parseHysteria("hy2://pass@hop.example.com:20000-50000?sni=hop.example.com"))
    check(hy2AuthHop.host == "hop.example.com" && hy2AuthHop.port == 20000 && hy2AuthHop.mport == "20000-50000")
    val naiveParsed = checkNotNull(ProfileForm.parseNaive("naive+https://u:p@naive.example.com:443#N"))
    check(naiveParsed.scheme == "naive+https" && naiveParsed.username == "u" && naiveParsed.password == "p")
    check(Protocol.NAIVE.accepts(ProfileForm.buildNaive(naiveParsed, "N")))
    check(ProfileForm.endpointSummary(sudokuExit)?.startsWith("exit.example.com:8443") == true)

    // Latest protocol settings (Hysteria2 v2.14.1, NaiveProxy v154, Sudoku v0.5.2-2, Mieru v3.41.0, VetroffProxy v0.1.7)
    val hy2Advanced = hy2Entry.copy(
        link = "hysteria2://pass@entry.example.com:443?sni=entry.example.com&mport=20000-50000",
        hysteriaFastOpen = true,
        hysteriaLazy = true,
        hysteriaHopIntervalSec = 30,
        hysteriaDisablePmtud = true,
        hysteriaCongestion = "bbr",
        hysteriaBbrProfile = "aggressive",
        hysteriaDisableChromeParrot = true,
        hysteriaDisableLossComp = true,
    )
    val hy2AdvJson = org.json.JSONObject(ProxyConfig.create(hy2Advanced, 12346, "pw"))
    check(hy2AdvJson.getString("server") == "hysteria2://pass@entry.example.com:20000-50000?sni=entry.example.com")
    check(hy2AdvJson.getBoolean("fastOpen"))
    check(hy2AdvJson.getBoolean("lazy"))
    check(hy2AdvJson.getJSONObject("transport").getJSONObject("udp").getString("hopInterval") == "30s")
    check(hy2AdvJson.getJSONObject("quic").getBoolean("disablePathMTUDiscovery"))
    check(hy2AdvJson.getJSONObject("quic").getBoolean("disableChromeParrot"))
    check(hy2AdvJson.getJSONObject("bandwidth").getBoolean("disableLossCompensation"))
    check(hy2AdvJson.getJSONObject("congestion").getString("type") == "bbr")
    check(hy2AdvJson.getJSONObject("congestion").getString("bbrProfile") == "aggressive")
    check(ProfileBackup.decode(ProfileBackup.encode(Profiles(listOf(hy2Advanced), hy2Advanced.id)).toString(Charsets.UTF_8)).selected == hy2Advanced)
    check(runCatching { hy2Entry.copy(hysteriaHopIntervalSec = 2) }.isFailure)
    check(runCatching { hy2Entry.copy(hysteriaCongestion = "cubic") }.isFailure)

    val naiveAdvanced = two.copy(
        naiveConcurrency = 3,
        naiveNoPostQuantum = true,
        naiveExtraHeaders = "X-Test: one\nX-Second: two",
        naiveHostResolverRules = "MAP example.com 198.51.100.1",
        naiveTunnelTimeoutSec = 900,
        naiveIdleTimeoutSec = 420,
    )
    val naiveAdvJson = org.json.JSONObject(ProxyConfig.create(naiveAdvanced, 12347, "pw"))
    check(naiveAdvJson.getInt("insecure-concurrency") == 3)
    check(naiveAdvJson.getBoolean("no-post-quantum"))
    check(naiveAdvJson.getString("extra-headers") == "X-Test: one\r\nX-Second: two")
    check(naiveAdvJson.getString("host-resolver-rules") == "MAP example.com 198.51.100.1")
    check(naiveAdvJson.getInt("tunnel-timeout") == 900)
    check(naiveAdvJson.getInt("idle-timeout") == 420)
    val naiveRestored = ProfileBackup.decode(ProfileBackup.encode(Profiles(listOf(naiveAdvanced), naiveAdvanced.id)).toString(Charsets.UTF_8)).selected!!
    check(naiveRestored.naiveConcurrency == 3 && naiveRestored.naiveNoPostQuantum && naiveRestored.naiveExtraHeaders == "X-Test: one\r\nX-Second: two" &&
        naiveRestored.naiveHostResolverRules == "MAP example.com 198.51.100.1" && naiveRestored.naiveTunnelTimeoutSec == 900 && naiveRestored.naiveIdleTimeoutSec == 420)
    check(runCatching { two.copy(naiveConcurrency = 5) }.isFailure)
    check(runCatching { two.copy(naiveExtraHeaders = "BadHeaderWithoutColon") }.isFailure)
    check(runCatching { two.copy(naiveTunnelTimeoutSec = 10) }.isFailure)

    val sudokuBuilt = ProfileForm.buildSudoku(
        ProfileForm.SudokuFields(
            host = "sudoku.example.com",
            port = 8443,
            key = "0123456789abcdef",
            aead = "aes-128-gcm",
            ascii = "up_ascii_down_entropy",
            packedDownlink = true,
            httpMaskMode = "ws",
            httpMaskTls = true,
            httpMaskHost = "cdn.example.com",
            httpMaskMux = "on",
            httpMaskPath = "api",
            customTable = "xpxvvpvv",
            customTables = listOf("xpxvvpvv", "vpxvpvxv"),
        ),
        "Sudoku WS",
    )
    check(Protocol.SUDOKU.accepts(sudokuBuilt))
    val sudokuParsed = checkNotNull(ProfileForm.parseSudoku(sudokuBuilt))
    check(sudokuParsed.host == "sudoku.example.com" && sudokuParsed.aead == "aes-128-gcm" && sudokuParsed.packedDownlink &&
        sudokuParsed.httpMaskMode == "ws" && sudokuParsed.httpMaskTls && sudokuParsed.httpMaskMux == "on" &&
        sudokuParsed.httpMaskPath == "api" && sudokuParsed.customTable == "xpxvvpvv" && sudokuParsed.customTables == listOf("xpxvvpvv", "vpxvpvxv"))

    val mieruBuilt = ProfileForm.buildMieru(
        ProfileForm.MieruFields(
            profileName = "prod",
            host = "mieru.example.com",
            isDomain = true,
            portRange = "2012-2022",
            transport = "TCP",
            username = "alice",
            password = "secret",
            mtu = 1380,
            multiplexing = "MULTIPLEXING_HIGH",
            handshakeMode = "HANDSHAKE_NO_WAIT",
            tcpFragment = true,
            tcpFragmentTarget = "TCP_FRAGMENT_TARGET_FIRST_WRITE",
            lowEntropyMode = "LOW_ENTROPY_MODE_32",
            nonceType = "NONCE_TYPE_PRINTABLE",
        )
    )
    check(Protocol.MIERU.accepts(mieruBuilt))
    val mieruParsed = checkNotNull(ProfileForm.parseMieru(mieruBuilt))
    check(mieruParsed.host == "mieru.example.com" && mieruParsed.isDomain && mieruParsed.portRange == "2012-2022" &&
        mieruParsed.multiplexing == "MULTIPLEXING_HIGH" && mieruParsed.handshakeMode == "HANDSHAKE_NO_WAIT" &&
        mieruParsed.tcpFragment && mieruParsed.tcpFragmentTarget == "TCP_FRAGMENT_TARGET_FIRST_WRITE" &&
        mieruParsed.lowEntropyMode == "LOW_ENTROPY_MODE_32" && mieruParsed.nonceType == "NONCE_TYPE_PRINTABLE")
    val mieruOverridden = mieruExit.copy(
        mieruMultiplexing = "MULTIPLEXING_HIGH",
        mieruHandshakeMode = "HANDSHAKE_NO_WAIT",
        mieruTcpFragment = true,
        mieruTcpFragmentTarget = "TCP_FRAGMENT_TARGET_FIRST_WRITE",
        mieruLowEntropyMode = "LOW_ENTROPY_MODE_48",
        mieruNonceType = "NONCE_TYPE_PRINTABLE_SUBSET",
    )
    val mieruCfg = org.json.JSONObject(ProxyConfig.create(mieruOverridden, 12348, "pw"))
    check(mieruCfg.getJSONObject("advancedSettings").getBoolean("noCheckUpdate"))
    val mieruActive = mieruCfg.getJSONArray("profiles").getJSONObject(0)
    check(mieruActive.getJSONObject("multiplexing").getString("level") == "MULTIPLEXING_HIGH")
    check(mieruActive.getString("handshakeMode") == "HANDSHAKE_NO_WAIT")
    val mieruPattern = mieruActive.getJSONObject("trafficPattern")
    check(mieruPattern.getJSONObject("tcpFragment").getBoolean("enable"))
    check(mieruPattern.getJSONObject("tcpFragment").getString("target") == "TCP_FRAGMENT_TARGET_FIRST_WRITE")
    check(mieruPattern.getJSONObject("lowEntropy").getString("mode") == "LOW_ENTROPY_MODE_48")
    check(mieruPattern.getJSONObject("nonce").getString("type") == "NONCE_TYPE_PRINTABLE_SUBSET")
    check(ProfileBackup.decode(ProfileBackup.encode(Profiles(listOf(mieruOverridden), mieruOverridden.id)).toString(Charsets.UTF_8)).selected == mieruOverridden)

    val vetroffVatLink = ProfileForm.buildVetroff(
        ProfileForm.VetroffFields(
            servers = listOf("https://vpn.example.com:8443"),
            username = "alice",
            password = "secret",
            transport = "vat",
            bond = true,
            discover = true,
        )
    )
    check(Protocol.VETROFF.accepts(vetroffVatLink))
    val vetroffVatParsed = checkNotNull(ProfileForm.parseVetroff(vetroffVatLink))
    check(vetroffVatParsed.servers == listOf("https://vpn.example.com:8443") && vetroffVatParsed.transport == "vat" && vetroffVatParsed.bond && vetroffVatParsed.discover)
    check(!vetroffVatParsed.bondUdp)
    val udpVat = vetroffVatParsed.copy(bondUdp = true)
    val udpLink = ProfileForm.buildVetroff(udpVat)
    check(ProfileForm.parseVetroff(udpLink)?.bondUdp == true)
    check("Bond UDP" in checkNotNull(ProfileForm.inspectVetroff(udpLink)).flags)
    for (invalid in listOf(
        udpVat.copy(protocolPolicy = "strict"),
        udpVat.copy(h3Fallback = "none"),
        udpVat.copy(security = "reality"),
        udpVat.copy(adaptivePadding = true),
    )) check(runCatching { ProfileForm.buildVetroff(invalid) }.isFailure)
    val realityVat = udpVat.copy(discover = false, security = "reality", realityJson = """{"server_name":"private.example"}""")
    val kept = checkNotNull(ProfileForm.parseVetroff(ProfileForm.buildVetroff(realityVat)))
    check(kept.version == 2 && kept.security == "reality" && kept.bondUdp)
    check(org.json.JSONObject(kept.realityJson).getString("server_name") == "private.example")
    val vetroffVatSummary = checkNotNull(ProfileForm.inspectVetroff(vetroffVatLink))
    check(vetroffVatSummary.endpoint == "vpn.example.com:8443" && vetroffVatSummary.transport == "vat" && "VAT H3↔H2" in vetroffVatSummary.flags && "Bond" in vetroffVatSummary.flags && "Discover" in vetroffVatSummary.flags)

    val vetroffBondLink = ProfileForm.buildVetroff(
        ProfileForm.VetroffFields(
            servers = listOf("https://a.example.com:443", "https://b.example.com:443"),
            username = "alice",
            password = "secret",
            transport = "h3-connect",
            bond = true,
            bondUdp = true,
            h3Fallback = "h2",
            padding = true,
            adaptivePadding = true,
            trafficShaping = true,
        )
    )
    val vetroffBondSummary = checkNotNull(ProfileForm.inspectVetroff(vetroffBondLink))
    check(vetroffBondSummary.endpoint == "a.example.com:443 (+1)" && "Bond UDP" in vetroffBondSummary.flags && "Adaptive Padding" in vetroffBondSummary.flags && "H3→h2" in vetroffBondSummary.flags && "Traffic Shaping" in vetroffBondSummary.flags)

    val vetroffFirefoxLink = ProfileForm.buildVetroff(
        ProfileForm.VetroffFields(
            servers = listOf("https://edge.example.org:49109"),
            username = "fixture",
            password = "secret",
            transport = "h2-connect",
            browserProfile = "firefox-162",
            sni = "web.example.org",
        )
    )
    val vetroffFirefoxParsed = checkNotNull(ProfileForm.parseVetroff(vetroffFirefoxLink))
    check(vetroffFirefoxParsed.version == 2 && vetroffFirefoxParsed.security == "tls" && vetroffFirefoxParsed.browserProfile == "firefox-162")
    val vetroffFirefoxSummary = checkNotNull(ProfileForm.inspectVetroff(vetroffFirefoxLink))
    check("v2" in vetroffFirefoxSummary.flags && "Profile:firefox-162" in vetroffFirefoxSummary.flags && "SNI web.example.org" in vetroffFirefoxSummary.flags)

    // SettingsTransfer tests
    val settingsSnap = AppSettingsSnapshot(theme = 3, accent = "BLUE", language = "EN", mtu = 1420,
        blockAds = true, lanEnabled = true, lanPassword = "topsecret", releaseChannel = ReleaseChannel.PRERELEASE)
    val anonDecoded = SettingsTransfer.decode(String(SettingsTransfer.encode(settingsSnap, includeSecrets = false)))
    check(anonDecoded.theme == 3 && anonDecoded.accent == "BLUE" && anonDecoded.lanPassword.isEmpty())
    val fullDecoded = SettingsTransfer.decode(String(SettingsTransfer.encode(settingsSnap, includeSecrets = true)))
    check(fullDecoded.lanPassword == "topsecret" && fullDecoded.releaseChannel == ReleaseChannel.PRERELEASE)

    protocolRegression()
    latencyRegression()
    dnsRegression()
    udpDnsRegression()
    println("Core regression checks passed")
}
