package app.vetroff.client.core

internal fun congestionRegression() {
    val cc = VetroffCongestion
    val defaults = AppSettingsSnapshot()
    val settings = defaults.copy(vetroffTcpCongestion = "cubic", vetroffQuicCongestion = "brutal:20")
    fun restore(s: AppSettingsSnapshot) = SettingsTransfer.decode(SettingsTransfer.encode(s, false).decodeToString())
    check(restore(settings).vetroffTcpCongestion == "cubic")
    check(restore(settings).vetroffQuicCongestion == "brutal:20")
    check(restore(settings.copy(vetroffQuicCongestion = "brutal:0")).vetroffQuicCongestion == "auto")
    check(cc.tcp(null) == "auto" && cc.quic(null) == "auto")
    for (invalid in listOf("brutal", "brutal:001", "brutal:-10", "brutal:1.5", "brutal:10001", "bbr:1", "prague")) {
        check(cc.quic(invalid) == "auto")
    }
    for (value in listOf("brutal:1", "brutal-fixed:10000", "vegas", "bbr", "bbr-aggressive", "bbr-conservative")) {
        check(cc.quic(value) == value)
    }
    val raw = """[
        {"transport":"tcp","id":"cubic","name":"CUBIC","description":"","recommendation":"","available":true},
        {"transport":"quic","id":"cubic","name":"CUBIC","description":"","recommendation":"","available":true},
        {"transport":"quic","id":"brutal","name":"Brutal","description":"","recommendation":"","available":true,"requires_mbps":true}
    ]"""
    val h2 = ProfileForm.VetroffFields(listOf("https://unit.test"), "user", "pass")
    val h3 = h2.copy(transport = "h3-connect", h3Fallback = "none")
    fun select(f: ProfileForm.VetroffFields, quic: String = "brutal:20") =
        cc.resolve(f, "cubic", quic, cc.choices(raw, f.tlsBackend == "go"))
    check(select(h2) == VetroffCongestion.Selection("cubic", "auto"))
    check(select(h3) == VetroffCongestion.Selection("auto", "brutal:20"))
    check(select(h3.copy(transport = "vat")) == VetroffCongestion.Selection("cubic", "brutal:20"))
    check(select(h3.copy(h3Fallback = "h2")) == select(h3.copy(transport = "vat")))
    check(select(h3.copy(h3Fallback = "", security = "reality")) == select(h3))
    check(select(h3.copy(tlsBackend = "go"), "cubic").unavailable)
    check(select(h3, "cubic").quic == "cubic")
}
