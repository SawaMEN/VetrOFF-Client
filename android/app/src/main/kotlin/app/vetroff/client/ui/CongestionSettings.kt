package app.vetroff.client.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.vetroff.client.R
import app.vetroff.client.core.ProfileForm
import app.vetroff.client.core.VetroffCongestion
import app.vetroff.client.core.VetroffCongestion.Choice
import com.vetroff.androidsdk.Androidsdk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun VetroffCongestionSettings(state: VetroffUiState, actions: VetroffActions, ru: Boolean) {
    val settings = state.tunnelSettings
    val link = state.activeOrSelectedProfile?.link
    val go = remember(link) { link != null && ProfileForm.parseVetroff(link)?.tlsBackend == "go" }
    val catalog by produceState<List<Choice>?>(null, ru, go) {
        value = withContext(Dispatchers.IO) {
            runCatching { VetroffCongestion.choices(Androidsdk.congestionProfilesJSON(if (ru) "ru" else "en"), go) }
                .getOrDefault(emptyList())
        }
    }
    var sheet by rememberSaveable { mutableStateOf("") }
    var rateProfile by rememberSaveable { mutableStateOf("") }
    val colors = MaterialTheme.colorScheme
    val unit = if (ru) "Мбит/с" else "Mbps"
    fun current(kind: String) = if (kind == "tcp") settings.vetroffTcpCongestion else settings.vetroffQuicCongestion
    fun label(kind: String): String {
        val raw = current(kind)
        val choice = catalog?.firstOrNull { it.transport == kind && it.id == raw.substringBefore(':') }
        val name = choice?.title ?: return if (catalog == null) "…" else if (ru) "Каталог недоступен" else "Catalog unavailable"
        val rate = if (':' in raw) " · " + raw.substringAfter(':') + " " + unit else ""
        return name + rate + if (choice.available) "" else if (ru) " → Авто" else " → Auto"
    }
    fun save(kind: String, raw: String) {
        if (state.busy) return
        actions.saveTunnelSettings(if (kind == "tcp") settings.copy(vetroffTcpCongestion = raw)
            else settings.copy(vetroffQuicCongestion = raw))
        sheet = ""
        rateProfile = ""
    }
    val enabled = !state.busy && !catalog.isNullOrEmpty()
    NativeSurface(Modifier.fillMaxWidth()) {
        Column {
            Text(if (ru) "VetroffProxy · Управление перегрузкой" else "VetroffProxy · Congestion control",
                Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp), style = MaterialTheme.typography.titleMedium)
            Text(if (ru) "Для отправки с телефона со следующего подключения. Скорость загрузки настраивается на сервере."
                else "Controls upload from the next connection. The server controls download.",
                Modifier.padding(horizontal = 18.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
            NativeSettingsLink("TCP · HTTP/2, WSS, XHTTP", R.drawable.native_inbound_tun,
                { sheet = "tcp" }, label("tcp"), enabled)
            HorizontalDivider(Modifier.padding(start = 74.dp), color = colors.outlineVariant)
            NativeSettingsLink("QUIC · HTTP/3, VAT", R.drawable.native_wifi_signal,
                { sheet = "quic" }, label("quic"), enabled)
        }
    }
    if (!enabled || sheet.isEmpty()) return
    val profiles = catalog.orEmpty().filter { it.transport == sheet }
    val selected = current(sheet).substringBefore(':')
    val pending = profiles.firstOrNull { it.id == rateProfile && it.available }
    if (pending != null) {
        var input by rememberSaveable(rateProfile) { mutableStateOf(current(sheet).substringAfter(':', "")) }
        val raw = pending.id + ":" + input
        val valid = VetroffCongestion.quic(raw) == raw
        AlertDialog(onDismissRequest = { rateProfile = "" }, title = { Text(pending.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (ru) "Выберите скорость ниже устойчивой отдачи. Значение действует на каждое соединение QUIC."
                        else "Stay below sustainable upload speed. This target applies per QUIC connection.")
                    OutlinedTextField(value = input, onValueChange = { input = it },
                        label = { Text("1–10 000 " + unit) }, placeholder = { Text("20") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isError = input.isNotEmpty() && !valid)
                }
            },
            confirmButton = { TextButton(enabled = valid, onClick = { save(sheet, raw) }) {
                Text(if (ru) "Применить" else "Apply")
            } },
            dismissButton = { TextButton(onClick = { rateProfile = "" }) { Text(if (ru) "Назад" else "Back") } })
        return
    }
    NativeModalSheet(onDismissRequest = { sheet = "" }) {
        val protocol = sheet.uppercase()
        Text(if (ru) "Управление перегрузкой " + protocol else protocol + " congestion control",
            Modifier.padding(start = 22.dp, end = 22.dp, bottom = 16.dp), style = MaterialTheme.typography.titleLarge)
        LazyColumn(Modifier.fillMaxWidth().selectableGroup(), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 18.dp)) {
            items(profiles, key = { it.id }) { choice ->
                val checked = choice.id == selected
                val highlighted = checked && choice.available
                Surface(shape = RoundedCornerShape(24.dp),
                    color = if (highlighted) colors.primaryContainer else Color.Transparent,
                    contentColor = if (highlighted) colors.onPrimaryContainer else colors.onSurface) {
                    Row(Modifier.fillMaxWidth().selectable(checked, enabled = choice.available, role = Role.RadioButton) {
                        if (choice.requiresRate) rateProfile = choice.id else save(sheet, choice.id)
                    }.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        val icon = if (sheet == "tcp") R.drawable.native_inbound_tun else R.drawable.native_wifi_signal
                        Icon(painterResource(icon), null, Modifier.size(22.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(choice.title, style = MaterialTheme.typography.titleMedium)
                            Text(choice.description, style = MaterialTheme.typography.bodyMedium)
                            if (choice.available) {
                                Text(choice.tip, style = MaterialTheme.typography.bodyMedium,
                                    color = if (highlighted) colors.onPrimaryContainer else colors.primary)
                            } else {
                                Text(if (ru) "Недоступно на этом устройстве или для выбранного транспорта"
                                    else "Unavailable on this device or transport",
                                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                        }
                        if (highlighted) Icon(painterResource(R.drawable.native_check), null, Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}
