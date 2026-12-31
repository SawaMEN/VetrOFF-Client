package app.vetroff.client.core

import java.util.Base64

internal fun connectionInfoRegression() {
    val valid = """{"clientIp":"203.0.113.1","country":"FR","asn":1234,"city":"Paris","asOrganization":"Example"}"""
    check(ExitInfo.parse(valid) == ExitInfo("203.0.113.1", "FR", "Paris", "Example", 1234))
    listOf("127.0.0.1", "10.0.0.1", "::1", "fe80::a", "foo.example", "8.8.8.8:53").forEach {
        check(ExitInfo.parse(valid.replace("203.0.113.1", it)) == null)
    }
    val ipv6 = checkNotNull(ExitInfo.parse(valid.replace("203.0.113.1", "2001:db8::1").replace("Paris", "a\\nb")))
    check(ipv6.city == null && "2001" !in ipv6.maskedIp)
    val checks = ConnectionChecks().start(Inspection.EXIT).finish(Inspection.EXIT, valid)
        .start(Inspection.DOWNLOAD).finish(Inspection.DOWNLOAD, "4096")
        .start(Inspection.UPLOAD).finish(Inspection.UPLOAD, "-1")
    check(checks.failed == setOf(Inspection.UPLOAD) && checks.download == 4096L && checks.upload == null && checks.exit != null)
    check(checks.finish(Inspection.EXIT, null) == checks)
    check(checks.start(Inspection.EXIT).finish(Inspection.EXIT, "invalid").exit == null)

    val parallel = ConnectionChecks().start(Inspection.DOWNLOAD).start(Inspection.EXIT)
        .start(Inspection.UPLOAD).start(Inspection.EXIT)
    check(parallel.running.size == 3 && parallel.queued(Inspection.UPLOAD))
    check(!parallel.queued(Inspection.EXIT) && !parallel.queued(Inspection.DOWNLOAD))
    val doneExit = parallel.finish(Inspection.EXIT, valid)
    check(doneExit.exit != null && doneExit.running == listOf(Inspection.DOWNLOAD, Inspection.UPLOAD))
    val doneDownload = doneExit.finish(Inspection.DOWNLOAD, null)
    check(!doneDownload.queued(Inspection.UPLOAD) && doneDownload.running == listOf(Inspection.UPLOAD))
    val failed = doneDownload.finish(Inspection.UPLOAD, null)
    check(failed.failed == setOf(Inspection.DOWNLOAD, Inspection.UPLOAD) && failed.exit == doneExit.exit)
    val retried = failed.start(Inspection.DOWNLOAD).finish(Inspection.DOWNLOAD, "8192")
    check(retried.failed == setOf(Inspection.UPLOAD) && retried.download == 8192L)

    var window = emptyList<RatePoint>()
    val sample = TrafficSample(300, 100, 30, 10)
    repeat(75) { window = window.appendSample(it * 1000L, sample) }
    check(window.size == 60 && window.first() == RatePoint(15000, 30, 10))
    check(window.appendSample(100000, sample).size == 1)
    check(window.appendSample(76000, sample.copy(sentPerSecond = null)).isEmpty())

    val conf = """{"servers":["https://user:password@edge.example:8443/path?key=secret"],"sni":"front.example","transport":"h2-connect","password":"secret"}"""
    fun encoded(s: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(s.toByteArray())
    fun endpoint(p: Protocol, link: String) = ProfileForm.endpointSummary(Profile("id", "test", p, link))
    check(endpoint(Protocol.VETROFF, "vetroff://${encoded(conf)}#test") == "edge.example:8443 · h2-connect · SNI front.example")
    check(endpoint(Protocol.VETROFF, "vetroff://secret") == null)
    check(endpoint(Protocol.HYSTERIA, "hy2://password@edge.example?sni=name.example") == "edge.example:443 · QUIC · SNI name.example")
    check(endpoint(Protocol.NAIVE, "naive://u:p@[2001:db8::1]?quic=1") == "[2001:db8::1]:443 · QUIC")
    val malicious = """{"h":"user:secret@evil.com","p":443}"""
    check(endpoint(Protocol.SUDOKU, "sudoku://${encoded(malicious)}") == null)
    val mieru = """{"activeProfile":"a","profiles":[{"profileName":"a","servers":[{"domainName":"exit.test","portBindings":[{"portRange":"2000-2100","protocol":"TCP"}]}]}]}"""
    check(endpoint(Protocol.MIERU, mieru) == "exit.test:2000-2100 · TCP")
}
