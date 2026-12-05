package app.vetroff.client

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.vetroff.client.core.ServerProbeResult

internal sealed interface ActiveInternetResult {
    data object Running : ActiveInternetResult
    data object Failed : ActiveInternetResult
    data object Unavailable : ActiveInternetResult
    data class Success(val millis: Long) : ActiveInternetResult
}

internal object ConnectionDiagnostics {
    fun network(context: Context): String {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val active = connectivity.activeNetwork ?: return "Android не сообщает активную сеть"
        val capabilities = connectivity.getNetworkCapabilities(active) ?: return "Сеть меняется"
        val transport = when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Мобильная сеть"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Другая сеть"
        }
        val access = if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
            "Интернет подтверждён Android" else "Проверка Android не подтвердила доступ"
        return "$transport · $access"
    }

    fun internet(result: ActiveInternetResult?): String = when (result) {
        null -> "Проверка не запускалась"
        ActiveInternetResult.Running -> "Проверка выполняется…"
        ActiveInternetResult.Failed -> "Контрольные HTTPS-запросы не прошли"
        ActiveInternetResult.Unavailable -> "Результат недоступен. Повторите проверку."
        is ActiveInternetResult.Success -> "Интернет доступен через ядро VPN · ${result.millis} мс"
    }

    fun probe(result: ServerProbeResult?): String = when (result) {
        null -> "Проверка не запускалась"
        ServerProbeResult.Running -> "Проверка выполняется…"
        ServerProbeResult.Failed -> "Проверка не прошла"
        is ServerProbeResult.Success -> "${result.millis} мс · HTTPS 204"
    }
}
