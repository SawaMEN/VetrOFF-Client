package app.vetroff.client.core

enum class ConnectionStatus {
    IDLE, STARTING, READY, STOPPING, FAILED;

    val isBusy: Boolean get() = this == STARTING || this == STOPPING
    val isActive: Boolean get() = this == READY || isBusy
}
