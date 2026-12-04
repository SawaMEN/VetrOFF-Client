package app.vetroff.client.core

data class TrafficCounters(val receivedBytes: Long, val sentBytes: Long, val elapsedMillis: Long) {
    fun sample(previous: TrafficCounters?): TrafficSample {
        val totals = TrafficSample(receivedBytes, sentBytes, null, null)
        if (previous == null || elapsedMillis <= previous.elapsedMillis ||
            receivedBytes < previous.receivedBytes || sentBytes < previous.sentBytes) return totals
        val elapsed = elapsedMillis - previous.elapsedMillis
        return totals.copy(
            receivedPerSecond = rate(receivedBytes - previous.receivedBytes, elapsed),
            sentPerSecond = rate(sentBytes - previous.sentBytes, elapsed),
        )
    }

    private fun rate(delta: Long, elapsedMillis: Long): Long = (delta.toDouble() * 1000 / elapsedMillis).toLong()
}

data class TrafficSample(
    val receivedBytes: Long,
    val sentBytes: Long,
    val receivedPerSecond: Long?,
    val sentPerSecond: Long?,
)
