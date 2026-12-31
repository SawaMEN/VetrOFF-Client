package app.vetroff.client

import app.vetroff.client.core.AppRouting
import app.vetroff.client.core.AppRoutingMode
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal object AppRoutingBackup {
    const val MAX_BYTES = 1024 * 1024
    private const val FORMAT = "vetroff-client-app-routing"
    private const val VERSION = 1
    private const val MAX_APPS = 4096
    private val packageName = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)*")

    fun encode(routing: AppRouting): ByteArray = JSONObject()
        .put("format", FORMAT)
        .put("version", VERSION)
        .put("mode", routing.mode.name)
        .put("included", writePackages(routing.included))
        .put("excluded", writePackages(routing.excluded))
        .toString().toByteArray(Charsets.UTF_8)
        .also { require(it.size <= MAX_BYTES) { "Routing backup is too large" } }

    fun decode(text: String): AppRouting {
        val document = JSONObject(text.removePrefix("\uFEFF"))
        if (document.getString("format") != FORMAT || document.get("version") != VERSION) {
            throw JSONException("Unsupported routing backup format")
        }
        val mode = AppRoutingMode.entries.firstOrNull { it.name == document.getString("mode") }
            ?: throw JSONException("Unknown routing mode")
        val routing = AppRouting(mode, readPackages(document.getJSONArray("included")), readPackages(document.getJSONArray("excluded")))
        require(mode != AppRoutingMode.INCLUDE || routing.included.isNotEmpty()) { "Empty VPN allowlist" }
        return routing
    }

    private fun writePackages(packages: Set<String>): JSONArray {
        require(packages.size <= MAX_APPS && packages.all(::isPackageName)) { "Invalid routing package list" }
        return JSONArray(packages.sorted())
    }

    private fun readPackages(list: JSONArray): Set<String> {
        if (list.length() > MAX_APPS) throw JSONException("Too many routing packages")
        return buildSet {
            for (index in 0 until list.length()) {
                val value = list.get(index) as? String ?: throw JSONException("Expected a routing package name")
                if (!isPackageName(value)) throw JSONException("Invalid routing package name")
                add(value)
            }
        }
    }

    private fun isPackageName(value: String): Boolean = value.length <= 255 && packageName.matches(value)
}
