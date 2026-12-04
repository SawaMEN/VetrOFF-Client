package app.vetroff.client

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.vetroff.client.core.ServerProbeResult

internal object ConnectionDiagnostics {
    fun network(context: Context): String {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val active = connectivity.activeNetwork ?: return "Сеть недоступна"
        val capabilities = connectivity.getNetworkCapabilities(active) ?: return "Сеть меняется"
        val transport = when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Мобильная сеть"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Другая сеть"
        }
        val access = if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
            "Интернет подтверждён Android" else "Интернет не подтверждён Android"
        return "$transport · $access"
    }

    fun probe(result: ServerProbeResult?): String = when (result) {
        null -> "Проверка не запускалась"
        ServerProbeResult.Running -> "Проверка выполняется…"
        ServerProbeResult.Failed -> "Не получен ожидаемый ответ"
        is ServerProbeResult.Success -> "${result.millis} мс · HTTPS 204"
    }
}
