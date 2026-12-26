package app.vetroff.client.core

enum class ServerOrder {
    DEFAULT, NAME, LATENCY,
}

sealed interface ServerProbeResult {
    data object Running : ServerProbeResult
    data class Success(val millis: Long) : ServerProbeResult
    data object Failed : ServerProbeResult
}

fun listServers(
    profiles: List<Profile>,
    search: String,
    order: ServerOrder,
    results: Map<Profile, ServerProbeResult>,
    protocolFilter: Protocol? = null,
): List<Profile> {
    val term = search.trim()
    val byProtocol = if (protocolFilter == null) profiles else profiles.filter { it.protocol == protocolFilter }
    val matching = if (term.isEmpty()) byProtocol else byProtocol.filter {
        it.name.contains(term, ignoreCase = true) ||
            it.protocol.label.contains(term, ignoreCase = true) ||
            (ServerRegionDetector.detect(it.name)?.code?.equals(term, ignoreCase = true) == true)
    }
    return when (order) {
        ServerOrder.DEFAULT -> matching
        ServerOrder.NAME -> matching.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        ServerOrder.LATENCY -> matching.sortedWith(
            compareBy<Profile> {
                when (results[it]) {
                    is ServerProbeResult.Success -> 0
                    ServerProbeResult.Failed -> 2
                    else -> 1
                }
            }.thenBy { (results[it] as? ServerProbeResult.Success)?.millis ?: Long.MAX_VALUE },
        )
    }
}

/** Choose only successful positive measurements; ties preserve input order. */
fun fastestServer(profiles: List<Profile>, results: Map<Profile, ServerProbeResult>): Profile? =
    profiles.asSequence().filterNot { it.removedFromSubscription }
        .mapNotNull { profile ->
            val millis = (results[profile] as? ServerProbeResult.Success)?.millis
            if (millis != null && millis > 0) profile to millis else null
        }.minByOrNull { it.second }?.first
