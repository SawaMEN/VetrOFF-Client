package app.vetroff.client

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.vetroff.client.core.ServerProbeResult

internal sealed interface ActiveInternetResult {
    data object Failed : ActiveInternetResult
    data object Unavailable : ActiveInternetResult
    data class Success(val millis: Long) : ActiveInternetResult
}

internal object ConnectionDiagnostics {
    fun network(context: Context): String {
        fun text(ru: String, en: String) = AppLocale.tr(context, ru, en)
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val active = connectivity.activeNetwork ?: return text("Нет активной сети", "No active network")
        val capabilities = connectivity.getNetworkCapabilities(active) ?: return text("Сеть меняется", "Network changing")
        val transport = when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> text("Мобильная сеть", "Cellular")
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> text("Другая сеть", "Other")
        }
        val access = if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
            text("Интернет подтверждён Android", "Validated by Android")
        else text("Android не подтвердил доступ", "Not validated by Android")
        return "$transport · $access"
    }

    fun probe(result: ServerProbeResult?, ru: Boolean): String = when (result) {
        null -> if (ru) "Проверка не запускалась" else "Not tested yet"
        ServerProbeResult.Running -> if (ru) "Проверка выполняется…" else "Testing…"
        ServerProbeResult.Failed -> if (ru) "Нет ответа HTTPS 204" else "HTTPS 204 check failed"
        is ServerProbeResult.Success -> if (ru) "${result.millis} мс · HTTPS 204" else "${result.millis} ms · HTTPS 204"
    }
}
