package ru.bergen.amadeus

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
internal fun MemoryButton(vm: AmadeusViewModel, state: AppState, compact: Boolean = false) {
    if (vm.owner.isEmpty()) return
    val id = state.session?.id ?: return
    val memory by vm.memory.collectAsStateWithLifecycle()
    val ready = !state.switching && !state.busy
    var show by remember(id) { mutableStateOf(false) }
    val label = if (compact) memory.label(id) else "Общая память · ${memory.status} · Фактов: ${memory.facts.size}"
    Text("$label ▾", color = MaterialTheme.colorScheme.primary,
        style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
        modifier = Modifier.clickable { show = true }.padding(vertical = if (compact) 4.dp else 12.dp))
    if (!show) return
    AlertDialog(onDismissRequest = { show = false }, title = { Text("Общая память") },
        confirmButton = { TextButton({ show = false }) { Text("Готово") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${memory.status} · Фактов: ${memory.facts.size}")
                Text("Включённые данные будут отправляться выбранному провайдеру с каждым сообщением во всех чатах этого аккаунта на телефоне. Настройки ПК не меняются.")
                Toggle("Все факты", memory.enabled, ready) { vm.configureMemory(enabled = it) }
                Toggle("Системный промпт", memory.usePrompt, ready) { vm.configureMemory(prompt = it) }
                Toggle("Отключить оба в этом чате", id in memory.excluded, ready) {
                    vm.configureMemory(excluded = if (it) memory.excluded + id else memory.excluded - id)
                }
                OutlinedButton(vm::refreshMemory, enabled = ready && !state.loadingPhoto && state.photo == null) {
                    Text(if (state.switching) "Загрузка…" else "Обновить из аккаунта")
                }
                var preview by remember { mutableStateOf(false) }
                TextButton({ preview = !preview }) { Text(if (preview) "Скрыть данные" else "Посмотреть данные") }
                if (preview) {
                    Text("Системный промпт", style = MaterialTheme.typography.titleSmall)
                    Text(memory.prompt.ifBlank { "Не задан" })
                    var query by remember { mutableStateOf("") }
                    OutlinedTextField(query, { query = it }, label = { Text("Найти факт") }, singleLine = true)
                    for ((key, value) in memory.facts) {
                        if (!key.contains(query, true) && !value.contains(query, true)) continue
                        Text(key, style = MaterialTheme.typography.titleSmall)
                        Text(value)
                    }
                }
            }
        })
}

@Composable
private fun Toggle(label: String, checked: Boolean, ready: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, change, enabled = ready)
    }
}
