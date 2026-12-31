package app.vetroff.client.core

import java.util.Base64
import org.json.JSONObject

fun protocolRegression() {
    val naive = "naive://u+ser%40mail:p+ass%3A%40@192.0.2.4:8443?quic=1&sni=tls.example.org&quic_congestion_control=bbr#Node%201"
    val mieru = "mierus://a+b:c%2Bd@[2001:db8::1]?profile=p&port=7000&port=8000-8100&protocol=TCP&protocol=UDP" +
        "&mtu=1400&multiplexing=MULTIPLEXING_LOW&handshake-mode=HANDSHAKE_STANDARD#Mieru"
    val payload = Base64.getUrlEncoder().withoutPadding().encodeToString(
        """{"h":"example.org","p":443,"k":"fixture"}""".toByteArray())
    val links = listOf(naive, "naive+https://user:p%2Bss@node.example#A", "naive+quic://node.example",
        "hy2://p+ss@node.example:443#Hy", "sudoku://$payload#Sudoku", mieru, "vetroff://abc")
    val batch = SubscriptionImport.parse(links.joinToString("\n"))
    check(batch.size == links.size && batch.map { it.protocol }.toSet() == Protocol.entries.toSet())
    check(SubscriptionImport.parse(Base64.getEncoder().encodeToString(links.joinToString("\n").toByteArray())) == batch)
    val profiles = Profiles().importEntries(batch).entries
    val first = profiles.first()
    check(first.name == "Node 1")
    val fields = checkNotNull(ProfileForm.parseNaive(naive))
    check(fields.username == "u+ser@mail" && fields.password == "p+ass:@" && fields.sni == "tls.example.org")
    check(ProfileForm.parseNaive(ProfileForm.buildNaive(fields)) == fields)
    val cfg = JSONObject(ProxyConfig.create(first, 1081, "pw"))
    check(cfg.getString("proxy") == "quic://u%2Bser%40mail:p%2Bass%3A%40@tls.example.org:8443")
    check(cfg.getString("host-resolver-rules") == "MAP tls.example.org 192.0.2.4")
    check(cfg.getString("listen") == "socks://vetroff:pw@127.0.0.1:1081")
    check(JSONObject(ProxyConfig.create(profiles[1], 1081, "pw")).getString("proxy") == "https://user:p%2Bss@node.example:443")
    check(Protocol.NAIVE.upstreamUrl("naive://example.org?quic=0") == "https://example.org:443")
    check(Protocol.NAIVE.upstreamUrl("naive+quic://[2001:db8::1]:444") == "quic://[2001:db8::1]:444")
    check(listOf("naive+https://a:0", "naive://a:65536", "naive://a?sni=bad%20name",
        "naive://a?quic=2", "naive+https://a?quic=1", "naive://a?insecure=1",
        "naive://a/path").none(Protocol.NAIVE::accepts))
    check(SubscriptionImport.parse("https://example.org/list").isEmpty())
    check(ProfileForm.parseHysteria(profiles[3].link)?.auth == "p+ss")
    check(ChainConfig.canChain(first, profiles[4]))
    check(JSONObject(ProxyConfig.create(profiles[4], 1081, "pw")).getString("share") == "sudoku://$payload")
    val mc = JSONObject(ProxyConfig.create(profiles[5], 1081, "pw"))
    val mp = mc.getJSONArray("profiles").getJSONObject(0)
    check(mp.getJSONObject("user").getString("name") == "a+b")
    check(mp.getJSONObject("user").getString("password") == "c+d")
    check(mp.getString("handshakeMode") == "HANDSHAKE_STANDARD")
    val server = mp.getJSONArray("servers").getJSONObject(0)
    check(server.getString("ipAddress") == "2001:db8::1")
    check(server.getJSONArray("portBindings").getJSONObject(1).getString("portRange") == "8000-8100")
    check(!mc.getBoolean("socks5ListenLAN") && mc.getInt("socks5Port") == 1081)
    check(MieruLink.toJson(mieru.replace("&protocol=UDP", "")) == null)
    check(MieruLink.toJson(mieru.replace("8000-8100", "8100-8000")) == null)
    check(!Protocol.MIERU.accepts("""{"profiles":[{"profileName":"a"}],"activeProfile":"wrong"}"""))

    val current = first.copy(subscription = "a")
    val other = profiles[1].copy(subscription = "a")
    val exit = profiles[4].copy(subscription = "a")
    val vetroff = profiles.last().copy(subscription = "a")
    val pool = listOf(current, other, exit, vetroff, profiles[3], profiles[5].copy(subscription = "a", removedFromSubscription = true))
    check(AutoBalance.eligible(pool, current, null, false, false, false) == listOf(current, other, exit, vetroff))
    check(AutoBalance.eligible(pool, vetroff, exit, true, true, true) == listOf(current, other))
    check(AutoBalance.eligible(listOf(vetroff, profiles[3]), vetroff, null, false, true, false).isEmpty())
    check(AutoBalance.initialOrder(listOf("a" to null, "b" to 21L, "c" to 12L, "d" to 12L)) == listOf("c", "d", "b", "a"))
    check(AutoBalance.initialOrder(listOf("a" to 0L, "b" to -1L, "c" to 7001L)) == listOf("a", "b", "c"))
    check(AutoBalance.candidates(pool, current, null, false, false, false) == listOf(other.id, exit.id, vetroff.id))
    check(AutoBalance.candidates(pool, current, exit, true, false, false) == listOf(other.id))
    check(AutoBalance.candidates(pool, current, null, true, false, false) == listOf(exit.id))
    check(AutoBalance.candidates(pool, current, null, false, true, false) == listOf(other.id, exit.id))
    check(AutoBalance.candidates(pool, current, null, false, false, true) == listOf(other.id, exit.id))
    check(AutoBalance.candidates(pool, profiles[3], null, false, false, false).isEmpty())
    check(AutoBalance.batch(emptyList(), 3).isEmpty())
    check(AutoBalance.batch(listOf("a", "b", "c", "d", "e"), 4) == listOf("e", "a", "b", "c"))
    check(AutoBalance.better(200, 160) && !AutoBalance.better(200, 161))
    check(AutoBalance.better(80, 55) && !AutoBalance.better(80, 56))
    val candidates = listOf(70L, 0L, 45L, 85L)
    check(AutoBalance.choose(candidates, 110L, { it }, { 90L }) == 45L)
    check(AutoBalance.choose(candidates, 110L, { it }, { 51L }) == null)
    check(AutoBalance.choose(candidates, null, { null }, { null }) == null)
    check(AutoBalance.choose(candidates, null, { it }, { null }) == 70L)
    var count = 0
    check(AutoBalance.choose(listOf("test"), 120L, { if (++count == 1) 30L else null }, { 110L }) == null)
    val backup = SettingsTransfer.encode(AppSettingsSnapshot(autoBalance = true), false).decodeToString()
    check(SettingsTransfer.decode(backup).autoBalance)
    check(!SettingsTransfer.decode(JSONObject(backup).apply { remove("autoBalance") }.toString()).autoBalance)
    println("Protocol and automatic selection checks passed")
}
