package app.vetroff.client.core

object RecoveryPolicy {
    const val MAX_RETRIES = 4
    fun delayMillis(attempts: Int): Long = 2000L shl attempts.coerceIn(0, MAX_RETRIES - 1)
    fun canReset(stableMillis: Long): Boolean = stableMillis >= 60_000L
}
