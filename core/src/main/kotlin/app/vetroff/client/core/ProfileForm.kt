package app.vetroff.client.core

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

// URI user info is not form data. A literal '+' is part of the credential.
internal fun decodeUserInfo(value: String): String = URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")

/** Structured fields and safe summaries for editing and inspecting profiles of all five protocols. */
object ProfileForm {
    data class VetroffFields(
        val servers: List<String>,
        val username: String,
        val password: String,
        val transport: String = "h2-connect",
        val tlsBackend: String = "auto",
        val sni: String = "",
        val pinSha256: String = "",
        val balance: String = "failover",
        val pipeline: String = "auto",
        val bond: Boolean = false,
        val bondUdp: Boolean = false,
        val discover: Boolean = false,
        val h3Fallback: String = "",
        val padding: Boolean = false,
        val adaptivePadding: Boolean = false,
        val adaptiveFragmentation: Boolean = false,
        val trafficShaping: Boolean = false,
        val protocolPolicy: String = "",
        val xhttpPath: String = "",
        val xhttpHost: String = "",
        val timingJitter: String = "",
        val browserProfile: String = "",
        val version: Int = 1,
        val security: String = "",
        val realityJson: String = "",
        val probeKey: String = "",
        val connectTimeout: String = "",
        val attemptTimeout: String = "",
    )

    data class HysteriaFields(
        val host: String,
        val port: Int,
        val auth: String,
        val sni: String = "",
        val obfs: String = "",
        val obfsPassword: String = "",
        val pinSha256: String = "",
        val ech: String = "",
        val insecure: Boolean = false,
        val mport: String = "",
    )

    data class NaiveFields(
        val scheme: String, // "naive+https" or "naive+quic"
        val host: String,
        val port: Int,
        val username: String,
        val password: String,
        val sni: String = "",
    )

    data class SudokuFields(
        val host: String,
        val port: Int,
        val key: String,
        val aead: String = "chacha20-poly1305",
        val ascii: String = "entropy",
        val packedDownlink: Boolean = false,
        val disableHttpMask: Boolean = false,
        val httpMaskMode: String = "ws",
        val httpMaskTls: Boolean = false,
        val httpMaskHost: String = "",
        val httpMaskMux: String = "",
        val httpMaskPath: String = "",
        val customTable: String = "",
        val customTables: List<String> = emptyList(),
    )

    data class MieruFields(
        val profileName: String = "default",
        val host: String,
        val isDomain: Boolean = false,
        val port: Int = 2012,
        val portRange: String = "",
        val transport: String = "TCP",
        val username: String,
        val password: String,
        val mtu: Int = 1400,
        val multiplexing: String = "MULTIPLEXING_LOW",
        val handshakeMode: String = "HANDSHAKE_STANDARD",
        val tcpFragment: Boolean = false,
        val tcpFragmentTarget: String = "",
        val lowEntropyMode: String = "",
        val nonceType: String = "",
    )

    data class VetroffSummary(
        val endpoint: String,
        val transport: String,
        val flags: List<String>,
    )

    fun parseVetroff(link: String): VetroffFields? = runCatching {
        val obj = decodeVetroffJson(link) ?: return null
        val serversArr = obj.optJSONArray("servers") ?: return null
        val servers = (0 until serversArr.length()).mapNotNull { i ->
            serversArr.optString(i).trim().takeIf { it.isNotEmpty() }
        }
        if (servers.isEmpty()) return null
        val username = obj.optString("username")
        val password = obj.optString("password")
        if (username.isEmpty() || password.isEmpty()) return null
        VetroffFields(
            servers = servers,
            username = username,
            password = password,
            transport = obj.optString("transport").ifBlank { "h2-connect" },
            tlsBackend = obj.optString("tls").ifBlank { "auto" },
            sni = obj.optString("sni"),
            pinSha256 = obj.optString("pin_sha256"),
            balance = obj.optString("balance").ifBlank { "failover" },
            pipeline = obj.optString("pipeline").ifBlank { "auto" },
            bond = obj.optBoolean("bond", false),
            bondUdp = obj.optBoolean("bond_udp", false),
            discover = obj.optBoolean("discover", false),
            h3Fallback = obj.optString("h3_fallback"),
            padding = obj.optBoolean("padding", false),
            adaptivePadding = obj.optBoolean("adaptive_padding", false),
            adaptiveFragmentation = obj.optBoolean("adaptive_fragmentation", false),
            trafficShaping = obj.optBoolean("traffic_shaping", false),
            protocolPolicy = obj.optString("protocol_policy"),
            xhttpPath = obj.optString("xhttp_path"),
            xhttpHost = obj.optString("xhttp_host"),
            timingJitter = obj.optString("timing_jitter"),
            browserProfile = obj.optString("browser_profile"),
            version = obj.optInt("v", 1),
            security = obj.optString("security"),
            realityJson = obj.optJSONObject("reality")?.toString().orEmpty(),
            probeKey = obj.optString("probe_key"),
            connectTimeout = obj.optString("connect_timeout"),
            attemptTimeout = obj.optString("attempt_timeout"),
        )
    }.getOrNull()

    fun buildVetroff(fields: VetroffFields): String {
        val servers = fields.servers.map { it.trim() }.filter { it.isNotEmpty() }
        require(servers.size in 1..8) { "VetroffProxy requires 1..8 servers" }
        require(fields.username.isNotBlank() && fields.password.isNotBlank()) { "Credentials required" }
        val transport = fields.transport.trim().takeIf { it in ProtocolOptions.VETROFF_TRANSPORTS } ?: "h2-connect"
        val isVat = transport == "vat"
        val hasReality = fields.realityJson.isNotBlank()
        require(fields.security != "reality" || hasReality) { "Missing REALITY configuration" }
        require(!(isVat || fields.bond) || fields.protocolPolicy != "strict") { "Bond requires standard negotiation" }
        require(!isVat || fields.h3Fallback != "none") { "VAT requires HTTP/2 recovery" }
        require(!isVat || (!fields.padding && !fields.adaptivePadding)) { "VAT does not support padding" }
        val hasBrowser = fields.browserProfile.isNotBlank()
        val version = if (hasReality || hasBrowser) 2 else 1
        val payload = JSONObject().apply {
            put("v", version)
            put("servers", JSONArray(servers))
            put("username", fields.username)
            put("password", fields.password)
            if (transport != "h2-connect") put("transport", transport)
            val tls = fields.tlsBackend.trim().takeIf { it in ProtocolOptions.VETROFF_TLS_BACKENDS } ?: "auto"
            if (tls != "auto") put("tls", tls)
            if (!hasReality) {
                if (fields.sni.isNotBlank()) put("sni", fields.sni.trim())
                if (fields.pinSha256.isNotBlank()) put("pin_sha256", fields.pinSha256.trim())
            }
            val balance = fields.balance.trim().takeIf { it in ProtocolOptions.VETROFF_BALANCES } ?: "failover"
            if (balance != "failover") put("balance", balance)
            val pipeline = fields.pipeline.trim().takeIf { it in ProtocolOptions.VETROFF_PIPELINES } ?: "auto"
            if (pipeline != "auto") put("pipeline", pipeline)
            val bond = fields.bond || isVat
            if (bond) put("bond", true)
            if (fields.bondUdp && bond) put("bond_udp", true)
            if (fields.discover && bond && servers.size == 1) put("discover", true)
            if (fields.h3Fallback == "h2" && (transport == "h3-connect" || transport == "h3-post")) {
                put("h3_fallback", "h2")
            }
            if (!isVat) {
                if (fields.padding) put("padding", true)
                if (fields.adaptivePadding) put("adaptive_padding", true)
                if (fields.adaptiveFragmentation && fields.adaptivePadding) put("adaptive_fragmentation", true)
                if (fields.trafficShaping && fields.adaptivePadding) put("traffic_shaping", true)
                if (fields.timingJitter.isNotBlank() && fields.adaptivePadding) put("timing_jitter", fields.timingJitter.trim())
            }
            if (fields.protocolPolicy == "strict" && !bond) put("protocol_policy", "strict")
            if (fields.xhttpPath.isNotBlank()) put("xhttp_path", fields.xhttpPath.trim())
            if (fields.xhttpHost.isNotBlank()) put("xhttp_host", fields.xhttpHost.trim())
            if (fields.probeKey.isNotBlank()) put("probe_key", fields.probeKey.trim())
            if (fields.connectTimeout.isNotBlank()) put("connect_timeout", fields.connectTimeout.trim())
            if (fields.attemptTimeout.isNotBlank()) put("attempt_timeout", fields.attemptTimeout.trim())
            if (version == 2) {
                if (hasReality) {
                    put("security", "reality")
                    put("reality", JSONObject(fields.realityJson))
                } else {
                    put("security", "tls")
                }
                if (hasBrowser) put("browser_profile", fields.browserProfile.trim())
            }
        }
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(payload.toString().toByteArray(Charsets.UTF_8))
        return "vetroff://$encoded"
    }

    fun parseHysteria(link: String): HysteriaFields? = runCatching {
        val clean = link.substringBefore('#')
        val uri = URI.create(clean)
        if (uri.scheme !in setOf("hysteria2", "hy2")) return null
        val authority = uri.rawAuthority?.takeIf { it.isNotBlank() } ?: return null
        val atIdx = authority.lastIndexOf('@')
        val rawAuth = if (atIdx >= 0) authority.substring(0, atIdx) else ""
        val hostPort = if (atIdx >= 0) authority.substring(atIdx + 1) else authority
        val (host, rawPort) = splitHostPortSpec(hostPort) ?: return null
        val query = parseQuery(uri.rawQuery)
        val isHopInAuthority = rawPort.isNotEmpty() && ('-' in rawPort || ',' in rawPort)
        val port = if (isHopInAuthority) {
            rawPort.substringBefore(',').substringBefore('-').toIntOrNull()?.takeIf { it in 1..65535 } ?: 443
        } else {
            rawPort.toIntOrNull()?.takeIf { it in 1..65535 } ?: 443
        }
        val mport = query["mport"].orEmpty().ifBlank { if (isHopInAuthority) rawPort else "" }
        val auth = if (rawAuth.isNotEmpty()) decodeUserInfo(rawAuth) else ""
        HysteriaFields(
            host = host,
            port = port,
            auth = auth,
            sni = query["sni"].orEmpty(),
            obfs = query["obfs"].orEmpty(),
            obfsPassword = query["obfs-password"].orEmpty(),
            pinSha256 = query["pinSHA256"].orEmpty(),
            ech = query["ech"].orEmpty(),
            insecure = query["insecure"] == "1" || query["insecure"].equals("true", ignoreCase = true),
            mport = mport,
        )
    }.getOrNull()

    fun buildHysteria(fields: HysteriaFields, name: String = ""): String {
        val host = fields.host.trim()
        require(host.isNotEmpty() && fields.port in 1..65535) { "Invalid Hysteria2 host or port" }
        val formattedHost = if (':' in host && !host.startsWith("[")) "[$host]" else host
        val authPart = if (fields.auth.isNotEmpty()) "${encode(fields.auth)}@" else ""
        val params = mutableListOf<String>()
        if (fields.sni.isNotBlank()) params.add("sni=${encode(fields.sni.trim())}")
        if (fields.obfs.isNotBlank()) params.add("obfs=${encode(fields.obfs.trim())}")
        if (fields.obfsPassword.isNotBlank()) params.add("obfs-password=${encode(fields.obfsPassword.trim())}")
        if (fields.pinSha256.isNotBlank()) params.add("pinSHA256=${encode(fields.pinSha256.trim())}")
        if (fields.ech.isNotBlank()) params.add("ech=${encode(fields.ech.trim())}")
        if (fields.mport.isNotBlank()) params.add("mport=${encode(fields.mport.trim())}")
        if (fields.insecure) params.add("insecure=1")
        val query = if (params.isEmpty()) "" else "?" + params.joinToString("&")
        val fragment = if (name.isNotBlank()) "#${encode(name.trim())}" else ""
        return "hysteria2://$authPart$formattedHost:${fields.port}$query$fragment"
    }

    fun parseNaive(link: String): NaiveFields? = runCatching {
        val uri = URI.create(link.substringBefore('#'))
        if (uri.path !in listOf("", "/") || uri.port != -1 && uri.port !in 1..65535 ||
            uri.rawAuthority?.endsWith(':') != false) return null
        val query = parseQuery(uri.rawQuery)
        if (query.keys.any { it !in setOf("sni", "quic", "host", "quic_congestion_control") }) return null
        val quic = when (query["quic"]?.lowercase()) {
            "true", "1" -> true
            "false", "0" -> false
            null -> null
            else -> return null
        }
        val scheme = when (uri.scheme) {
            "naive" -> if (quic == true) "naive+quic" else "naive+https"
            "naive+https", "https" -> if (quic == true) return null else "naive+https"
            "naive+quic", "quic" -> if (quic == false) return null else "naive+quic"
            else -> return null
        }
        val host = uri.host?.takeIf { it.isNotBlank() && '%' !in it } ?: return null
        val sni = query["sni"].orEmpty()
        if (sni.isNotEmpty() && !HysteriaTls.validSni(sni)) return null
        val userInfo = uri.rawUserInfo.orEmpty()
        val user = decodeUserInfo(userInfo.substringBefore(':'))
        val pass = decodeUserInfo(userInfo.substringAfter(':', ""))
        if (user.isEmpty() && pass.isNotEmpty()) return null
        NaiveFields(scheme, host, if (uri.port == -1) 443 else uri.port, user, pass, sni)
    }.getOrNull()

    fun buildNaive(fields: NaiveFields, name: String = ""): String {
        val host = fields.host.trim()
        require(fields.scheme in setOf("naive+https", "naive+quic"))
        require(host.isNotEmpty() && fields.port in 1..65535) { "Invalid NaiveProxy host or port" }
        val formattedHost = if (':' in host && !host.startsWith("[")) "[$host]" else host
        require(fields.username.isNotEmpty() || fields.password.isEmpty())
        require(fields.sni.isEmpty() || HysteriaTls.validSni(fields.sni))
        val query = if (fields.sni.isEmpty()) "" else "?sni=${encode(fields.sni)}"
        val userInfo = when {
            fields.username.isNotEmpty() && fields.password.isNotEmpty() ->
                "${encode(fields.username)}:${encode(fields.password)}@"
            fields.username.isNotEmpty() -> "${encode(fields.username)}@"
            else -> ""
        }
        val fragment = if (name.isNotBlank()) "#${encode(name.trim())}" else ""
        val link = "${fields.scheme}://$userInfo$formattedHost:${fields.port}$query$fragment"
        require(parseNaive(link)?.host == formattedHost)
        return link
    }

    fun parseSudoku(link: String): SudokuFields? = runCatching {
        if (!link.startsWith("sudoku://")) return null
        val raw = Base64.getUrlDecoder().decode(link.removePrefix("sudoku://"))
        val obj = JSONObject(String(raw, Charsets.UTF_8))
        val host = obj.optString("h").trim().takeIf { it.isNotEmpty() } ?: return null
        val port = obj.optInt("p", 0).takeIf { it in 1..65535 } ?: return null
        val key = obj.optString("k").trim().takeIf { it.isNotEmpty() } ?: return null
        val aead = obj.optString("e").ifBlank { "chacha20-poly1305" }
        val ascii = obj.optString("a").ifBlank { "entropy" }
        val mode = obj.optString("hm").ifBlank { "ws" }.let { if (it == "legacy") "ws" else it }
        val tables = obj.optJSONArray("ts")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf(String::isNotEmpty) }
        }.orEmpty()
        SudokuFields(
            host = host,
            port = port,
            key = key,
            aead = aead,
            ascii = ascii,
            packedDownlink = obj.optBoolean("x", false),
            disableHttpMask = obj.optBoolean("hd", false),
            httpMaskMode = mode,
            httpMaskTls = obj.optBoolean("ht", false),
            httpMaskHost = obj.optString("hh"),
            httpMaskMux = obj.optString("hx"),
            httpMaskPath = obj.optString("hy"),
            customTable = obj.optString("t"),
            customTables = tables,
        )
    }.getOrNull()

    fun buildSudoku(fields: SudokuFields, name: String = ""): String {
        val host = fields.host.trim()
        val key = fields.key.trim()
        require(host.isNotEmpty() && fields.port in 1..65535 && key.isNotEmpty()) { "Invalid Sudoku parameters" }
        val payload = JSONObject()
            .put("h", host)
            .put("p", fields.port)
            .put("k", key)
            .put("e", fields.aead.ifBlank { "chacha20-poly1305" })
            .put("a", fields.ascii.ifBlank { "entropy" })
            .put("m", 1080)
        if (name.isNotBlank()) payload.put("n", name.trim())
        if (fields.packedDownlink) payload.put("x", true)
        if (fields.customTable.isNotBlank()) payload.put("t", fields.customTable.trim())
        val cleanedTables = fields.customTables.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleanedTables.isNotEmpty()) payload.put("ts", JSONArray(cleanedTables))
        if (fields.disableHttpMask) {
            payload.put("hd", true)
        } else {
            val mode = fields.httpMaskMode.trim().lowercase().takeIf { it in ProtocolOptions.SUDOKU_HTTPMASK_MODES } ?: "ws"
            payload.put("hm", mode)
            if (fields.httpMaskTls) payload.put("ht", true)
            if (fields.httpMaskHost.isNotBlank()) payload.put("hh", fields.httpMaskHost.trim())
            if (fields.httpMaskMux in setOf("auto", "on")) payload.put("hx", fields.httpMaskMux)
            if (fields.httpMaskPath.isNotBlank()) payload.put("hy", fields.httpMaskPath.trim())
        }
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(payload.toString().toByteArray(Charsets.UTF_8))
        return "sudoku://$encoded"
    }

    fun parseMieru(json: String): MieruFields? = runCatching {
        val root = JSONObject(json)
        val active = root.getString("activeProfile")
        val profiles = root.getJSONArray("profiles")
        val entry = (0 until profiles.length()).asSequence().map { profiles.getJSONObject(it) }
            .firstOrNull { it.optString("profileName") == active } ?: return null
        val user = entry.optJSONObject("user") ?: return null
        val server = entry.optJSONArray("servers")?.optJSONObject(0) ?: return null
        val domain = server.optString("domainName").trim()
        val ip = server.optString("ipAddress").trim()
        val host = domain.ifEmpty { ip }.takeIf { it.isNotEmpty() } ?: return null
        val binding = server.optJSONArray("portBindings")?.optJSONObject(0) ?: return null
        val port = binding.optInt("port", 0)
        val portRange = binding.optString("portRange").trim()
        val transport = binding.optString("protocol").uppercase().takeIf { it in setOf("TCP", "UDP") } ?: "TCP"
        val mtu = entry.optInt("mtu", 1400).coerceIn(1280, 1400)
        val mux = entry.optJSONObject("multiplexing")?.optString("level")
            ?.takeIf { it in ProtocolOptions.MIERU_MULTIPLEXING } ?: "MULTIPLEXING_LOW"
        val handshake = entry.optString("handshakeMode")
            .takeIf { it in ProtocolOptions.MIERU_HANDSHAKE_MODES } ?: "HANDSHAKE_STANDARD"
        val pattern = entry.optJSONObject("trafficPattern")
        val tcpFragObj = pattern?.optJSONObject("tcpFragment")
        val tcpFragment = tcpFragObj?.optBoolean("enable", false) == true
        val tcpFragTarget = tcpFragObj?.optString("target")
            ?.takeIf { it in ProtocolOptions.MIERU_TCP_FRAGMENT_TARGETS }.orEmpty()
        val lowEntropyMode = pattern?.optJSONObject("lowEntropy")?.optString("mode")
            ?.takeIf { it in ProtocolOptions.MIERU_LOW_ENTROPY_MODES }.orEmpty()
        val nonceType = pattern?.optJSONObject("nonce")?.optString("type")
            ?.takeIf { it in ProtocolOptions.MIERU_NONCE_TYPES }.orEmpty()
        MieruFields(
            profileName = active.ifBlank { "default" },
            host = host,
            isDomain = domain.isNotEmpty() && ip.isEmpty(),
            port = if (port in 1..65535) port else 2012,
            portRange = portRange,
            transport = transport,
            username = user.optString("name"),
            password = user.optString("password"),
            mtu = mtu,
            multiplexing = mux,
            handshakeMode = handshake,
            tcpFragment = tcpFragment,
            tcpFragmentTarget = tcpFragTarget,
            lowEntropyMode = lowEntropyMode,
            nonceType = nonceType,
        )
    }.getOrNull()

    fun buildMieru(fields: MieruFields): String {
        val host = fields.host.trim()
        val profileName = fields.profileName.trim().ifEmpty { "default" }
        require(host.isNotEmpty() && fields.username.isNotBlank() && fields.password.isNotBlank()) { "Invalid Mieru parameters" }
        require(fields.mtu in 1280..1400) { "Mieru MTU must be 1280..1400" }
        val binding = JSONObject().put("protocol", if (fields.transport.equals("UDP", true)) "UDP" else "TCP")
        if (fields.portRange.isNotBlank()) {
            binding.put("portRange", fields.portRange.trim())
        } else {
            require(fields.port in 1..65535) { "Invalid Mieru port" }
            binding.put("port", fields.port)
        }
        val server = JSONObject().apply {
            if (fields.isDomain) {
                put("ipAddress", "")
                put("domainName", host)
            } else {
                put("ipAddress", host)
                put("domainName", "")
            }
            put("portBindings", JSONArray().put(binding))
        }
        val profileObj = JSONObject()
            .put("profileName", profileName)
            .put("user", JSONObject().put("name", fields.username).put("password", fields.password))
            .put("servers", JSONArray().put(server))
            .put("mtu", fields.mtu)
            .put("multiplexing", JSONObject().put("level", fields.multiplexing.takeIf { it in ProtocolOptions.MIERU_MULTIPLEXING } ?: "MULTIPLEXING_LOW"))
            .put("handshakeMode", fields.handshakeMode.takeIf { it in ProtocolOptions.MIERU_HANDSHAKE_MODES } ?: "HANDSHAKE_STANDARD")
        val pattern = JSONObject()
        if (fields.tcpFragment || fields.tcpFragmentTarget in ProtocolOptions.MIERU_TCP_FRAGMENT_TARGETS) {
            val frag = JSONObject().put("enable", fields.tcpFragment)
            if (fields.tcpFragmentTarget in ProtocolOptions.MIERU_TCP_FRAGMENT_TARGETS) {
                frag.put("target", fields.tcpFragmentTarget)
            }
            pattern.put("tcpFragment", frag)
        }
        if (fields.lowEntropyMode in ProtocolOptions.MIERU_LOW_ENTROPY_MODES) {
            pattern.put("lowEntropy", JSONObject().put("mode", fields.lowEntropyMode))
        }
        if (fields.nonceType in ProtocolOptions.MIERU_NONCE_TYPES) {
            pattern.put("nonce", JSONObject().put("type", fields.nonceType))
        }
        if (pattern.length() > 0) profileObj.put("trafficPattern", pattern)
        return JSONObject()
            .put("profiles", JSONArray().put(profileObj))
            .put("activeProfile", profileName)
            .toString(2)
    }

    /**
     * Extracts non-secret VetroffProxy v0.1.7 transport & feature metadata from a canonical
     * `vetroff://<base64url JSON>` link (per VetroffProxy `internal/profile/uri.go`).
     */
    fun inspectVetroff(link: String): VetroffSummary? = runCatching {
        val obj = decodeVetroffJson(link) ?: return null
        val serversArr = obj.optJSONArray("servers")
        val servers = if (serversArr != null) {
            (0 until serversArr.length()).mapNotNull { serversArr.optString(it).trim().takeIf(String::isNotEmpty) }
        } else emptyList()
        val firstEndpoint = servers.firstOrNull()?.let { raw ->
            runCatching {
                val u = URI.create(raw)
                val h = u.host?.takeIf { it.isNotBlank() } ?: raw
                if (u.port > 0) "$h:${u.port}" else h
            }.getOrDefault(raw)
        }.orEmpty()
        val endpoint = when {
            firstEndpoint.isEmpty() -> ""
            servers.size > 1 -> "$firstEndpoint (+${servers.size - 1})"
            else -> firstEndpoint
        }
        val transport = obj.optString("transport").ifBlank { "h2-connect" }
        val flags = buildList {
            if (obj.optInt("v", 1) == 2) add("v2")
            if (transport == "vat") add("VAT H3↔H2")
            if (obj.optBoolean("bond", false)) add("Bond")
            if (obj.optBoolean("bond_udp", false)) add("Bond UDP")
            if (obj.optBoolean("discover", false)) add("Discover")
            obj.optString("h3_fallback").takeIf { it.isNotBlank() }?.let { add("H3→$it") }
            if (obj.optBoolean("padding", false)) add("Padding")
            if (obj.optBoolean("adaptive_padding", false)) add("Adaptive Padding")
            if (obj.optBoolean("adaptive_fragmentation", false)) add("Adaptive Frag")
            if (obj.optBoolean("traffic_shaping", false)) add("Traffic Shaping")
            obj.optString("timing_jitter").takeIf { it.isNotBlank() }?.let { add("Jitter $it") }
            if (obj.optString("security") == "reality" || obj.optJSONObject("reality") != null) add("REALITY")
            obj.optString("browser_profile").takeIf { it.isNotBlank() }?.let { add("Profile:$it") }
            obj.optString("protocol_policy").takeIf { it.isNotBlank() && it != "direct" }?.let { add("Policy:$it") }
            obj.optString("balance").takeIf { it.isNotBlank() && it != "failover" }?.let { add("Balance:$it") }
            obj.optString("pipeline").takeIf { it.isNotBlank() && it != "auto" }?.let { add("Pipeline:$it") }
            obj.optString("tls").takeIf { it.isNotBlank() && it != "auto" }?.let { add("TLS:$it") }
            obj.optString("sni").takeIf { it.isNotBlank() }?.let { add("SNI $it") }
            if (obj.optString("pin_sha256").isNotBlank()) add("SPKI Pin")
            obj.optString("xhttp_path").takeIf { it.isNotBlank() }?.let { add("XHTTP $it") }
        }
        if (endpoint.isEmpty() && flags.isEmpty()) return null
        VetroffSummary(endpoint.ifEmpty { "vetroff://" }, transport, flags)
    }.getOrNull()

    private fun decodeVetroffJson(link: String): JSONObject? {
        if (!link.startsWith("vetroff://")) return null
        val encoded = link.removePrefix("vetroff://").substringBefore('#').trim()
        if (encoded.isEmpty() || '@' in encoded || '?' in encoded || '/' in encoded) return null
        return runCatching {
            val raw = Base64.getUrlDecoder().decode(encoded)
            JSONObject(String(raw, Charsets.UTF_8))
        }.getOrNull()
    }

    /** Formats a Mieru JSON configuration nicely with 2-space indentation, or returns null if invalid. */
    fun formatMieruJson(json: String): String? = runCatching {
        if (!Protocol.MIERU.accepts(json)) return null
        JSONObject(json).toString(2)
    }.getOrNull()

    /** Returns a non-secret endpoint summary (host:port / transport) for display in Profile Details. */
    fun endpointSummary(profile: Profile): String? = when (profile.protocol) {
        Protocol.HYSTERIA -> parseHysteria(HysteriaTls.effectiveLink(profile))?.let {
            endpoint(it.host, it.port.toString(), listOfNotNull("QUIC",
                it.obfs.takeIf { mode -> mode in setOf("salamander", "gecko") }, sni(it.sni)))
        }
        Protocol.NAIVE -> parseNaive(profile.link)?.let {
            val proto = if (it.scheme == "naive+quic") "QUIC" else "HTTPS"
            endpoint(it.host, it.port.toString(), listOfNotNull(proto, sni(it.sni)))
        }
        Protocol.SUDOKU -> runCatching {
            val raw = Base64.getUrlDecoder().decode(profile.link.substringBefore('#').removePrefix("sudoku://"))
            val obj = JSONObject(String(raw, Charsets.UTF_8))
            val aead = obj.optString("e").takeIf { it in setOf("chacha20-poly1305", "aes-128-gcm", "aes-256-gcm", "none") }
            endpoint(obj.getString("h"), obj.getInt("p").toString(), listOfNotNull("TCP", aead))
        }.getOrNull()
        Protocol.MIERU -> runCatching {
            val root = JSONObject(profile.link)
            val active = root.getString("activeProfile")
            val profiles = root.getJSONArray("profiles")
            val entry = (0 until profiles.length()).asSequence().map { profiles.getJSONObject(it) }
                .firstOrNull { it.optString("profileName") == active } ?: return null
            val servers = entry.getJSONArray("servers")
            val server = servers.getJSONObject(0)
            val host = server.optString("ipAddress").ifBlank { server.optString("domainName") }
            val bindings = server.getJSONArray("portBindings")
            val binding = bindings.getJSONObject(0)
            val port = binding.optInt("port", 0).takeIf { it > 0 }?.toString() ?: binding.optString("portRange")
            val transport = binding.optString("protocol").takeIf { it in setOf("TCP", "UDP") }
            endpoint(host, port, listOfNotNull(transport, extra(servers.length()), extra(bindings.length())))
        }.getOrNull()
        Protocol.VETROFF -> runCatching {
            // The URI authority is the whole encoded configuration, including credentials.
            val raw = Base64.getUrlDecoder().decode(profile.link.substringBefore('#').removePrefix("vetroff://"))
            val obj = JSONObject(String(raw, Charsets.UTF_8))
            val servers = obj.getJSONArray("servers")
            val uri = URI.create(servers.getString(0))
            val transport = obj.optString("transport").takeIf {
                it in setOf("h2-connect", "h3-connect", "h3-post", "vat", "xhttp", "auto")
            }
            endpoint(uri.host ?: return null, (if (uri.port < 0) 443 else uri.port).toString(),
                listOfNotNull(extra(servers.length()), transport, sni(obj.optString("sni"))))
        }.getOrNull()
    }

    private fun splitHostPortSpec(hostPort: String): Pair<String, String>? {
        if (hostPort.isEmpty()) return null
        return if (hostPort.startsWith("[")) {
            val close = hostPort.indexOf(']')
            if (close <= 1) return null
            val host = hostPort.substring(1, close)
            val rest = hostPort.substring(close + 1)
            val port = if (rest.startsWith(":")) rest.substring(1) else ""
            host to port
        } else {
            val colon = hostPort.indexOf(':')
            if (colon < 0) hostPort to ""
            else hostPort.substring(0, colon) to hostPort.substring(colon + 1)
        }
    }

    private fun extra(count: Int) = if (count > 1) "+${count - 1}" else null
    private fun sni(name: String) = name.takeIf(HysteriaTls::validSni)?.let { "SNI $it" }

    private fun endpoint(host: String, port: String, details: List<String>): String? {
        val raw = host.removeSurrounding("[", "]")
        if (IpRange.numeric(raw) == null && !HysteriaTls.validSni(raw.removeSuffix("."))) return null
        if (!port.matches(Regex("[0-9]{1,5}(-[0-9]{1,5})?")) ||
            port.split('-').any { it.toInt() !in 1..65535 }) return null
        val address = if (':' in raw) "[$raw]:$port" else "$raw:$port"
        return (listOf(address) + details).joinToString(" · ")
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split('&').mapNotNull { pair ->
            if (pair.isEmpty()) return@mapNotNull null
            val eq = pair.indexOf('=')
            if (eq < 0) URLDecoder.decode(pair, "UTF-8") to ""
            else URLDecoder.decode(pair.substring(0, eq), "UTF-8") to URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
        }.toMap()
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
