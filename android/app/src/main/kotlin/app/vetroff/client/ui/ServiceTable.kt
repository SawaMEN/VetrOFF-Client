package app.vetroff.client.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.vetroff.client.core.AuditSite
import app.vetroff.client.core.ServiceMeasurement

@Composable
internal fun ServiceTable(
    targets: List<AuditSite>,
    direct: Map<String, ServiceMeasurement>,
    vpn: Map<String, ServiceMeasurement>,
    checkingDirect: Boolean,
    checkingVpn: Boolean,
    ru: Boolean,
) {
    var expanded by remember { mutableStateOf<String?>(null) }
    val colors = MaterialTheme.colorScheme
    val directTitle = if (ru) "Напрямую" else "Direct"
    val header = MaterialTheme.typography.labelMedium
    fun summary(name: String, data: Map<String, ServiceMeasurement>): String =
        if (data.isEmpty()) name else "$name\n${data.values.count { it.complete }}/${targets.size}"

    Column(Modifier.fillMaxWidth()) {
        Surface(color = colors.surfaceContainerHigh, shape = MaterialTheme.shapes.small) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 9.dp, horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (ru) "Сервис" else "Service", Modifier.weight(1.14f), style = header)
                Text(summary(directTitle, direct), Modifier.weight(1f), textAlign = TextAlign.Center, style = header)
                Text(summary("VPN", vpn), Modifier.weight(1f), textAlign = TextAlign.Center, style = header)
            }
        }
        for (site in targets) {
            val a = direct[site.host]
            val b = vpn[site.host]
            val opened = expanded == site.host
            Column(
                Modifier.fillMaxWidth().clickable(enabled = a != null || b != null) {
                    expanded = if (opened) null else site.host
                }.padding(horizontal = 4.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (ru) site.russian else site.name, Modifier.weight(1.14f),
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    ResultCell(a, checkingDirect, ru)
                    ResultCell(b, checkingVpn, ru)
                }
                if (opened) {
                    Text(site.host, style = header, color = colors.onSurfaceVariant)
                    if (a != null) ResultDetails(directTitle, a, ru)
                    if (b != null) ResultDetails("VPN", b, ru)
                    Spacer(Modifier.height(10.dp))
                }
            }
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.6f))
        }
    }
}

@Composable
private fun RowScope.ResultCell(value: ServiceMeasurement?, pending: Boolean, ru: Boolean) {
    val colors = MaterialTheme.colorScheme
    val last = value?.samples?.lastOrNull()
    val ms = value?.medianMillis
    val label = when {
        value == null -> if (pending) "…" else "—"
        value.partial -> if (ru) "Есть сбои" else "Unstable"
        last == null || !last.responded -> if (ru) "Нет ответа" else "No reply"
        !last.available -> "HTTP ${last.code}"
        ms == null -> if (ru) "Есть ответ" else "Responded"
        else -> if (ru) "✓ $ms мс" else "✓ $ms ms"
    }
    val tint = when {
        value == null -> colors.onSurfaceVariant
        value.complete -> colors.primary
        value.partial || last?.responded == true -> colors.tertiary
        else -> colors.error
    }
    Surface(
        modifier = Modifier.weight(1f),
        color = if (value == null) colors.surfaceContainerLow else tint.copy(alpha = .09f),
        shape = MaterialTheme.shapes.small,
    ) {
        Text(label, Modifier.padding(vertical = 6.dp, horizontal = 1.dp),
            color = tint, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"))
    }
}

@Composable
private fun ResultDetails(route: String, value: ServiceMeasurement, ru: Boolean) {
    val ms = if (ru) "мс" else "ms"
    val samples = value.samples.joinToString("  ·  ") {
        when {
            !it.responded -> if (ru) "нет ответа" else "no response"
            it.millis > 0 -> "HTTP ${it.code} (${it.millis} $ms)"
            else -> "HTTP ${it.code}"
        }
    }
    val detail = when {
        value.partial -> if (ru) "Не все запросы прошли" else "Some requests failed"
        value.complete && value.samples.any { it.code >= 300 } -> if (ru) "Сайт перенаправляет" else "Redirect received"
        value.complete -> if (ru) "Сайт ответил" else "Site responded"
        value.samples.any { it.code >= 500 } -> if (ru) "Ошибка сервера" else "Server error"
        value.samples.any { it.responded } -> if (ru) "Сайт отклонил запрос" else "Request rejected"
        else -> if (ru) "Нет ответа HTTPS" else "No HTTPS response"
    }
    Text("$route · $detail\n$samples", Modifier.padding(top = 5.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
