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
    val smart by vm.smartMemory.collectAsStateWithLifecycle()
    if (compact && smart && memory.enabled && id !in memory.excluded) {
        val suggestions by vm.suggestions.collectAsStateWithLifecycle()
        suggestions[id]?.let { proposal ->
            val edit = proposal.edit
            var reviewing by remember(proposal) { mutableStateOf(false) }
            val editable = ready && !state.loadingPhoto && state.photo == null && memory.status == "Загружено"
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(when {
                    proposal.failed -> "Не удалось проверить сообщение для памяти"
                    edit == null -> "Проверяю сообщение для памяти…"
                    edit.original == null -> "Запомнить: ${edit.proposedName}?"
                    else -> "Обновить: ${edit.original}?"
                }, Modifier.weight(1f), maxLines = 2, style = MaterialTheme.typography.labelLarge)
                if (edit != null) TextButton({ reviewing = true }, enabled = editable) { Text("Проверить") }
                TextButton({ vm.dismissProposal(id) }) { Text(if (edit == null) "Закрыть" else "Отклонить") }
            }
            if (reviewing && edit != null) FactDialog(edit, editable, vm) { reviewing = false }
        }
    }
    if (!show) return
    AlertDialog(containerColor = dialogFill(), onDismissRequest = { show = false }, title = { Text("Общая память") },
        confirmButton = { TextButton({ show = false }) { Text("Готово") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${memory.status} · Фактов: ${memory.facts.size}")
                Text("Включённые данные будут отправляться выбранному провайдеру с каждым сообщением во всех чатах этого аккаунта на телефоне. Настройки ПК не меняются.")
                Toggle("Все факты", memory.enabled, ready) { vm.configureMemory(enabled = it) }
                Toggle("Системный промпт", memory.usePrompt, ready) { vm.configureMemory(prompt = it) }
                Toggle("Предлагать запомнить", smart, ready && (memory.enabled || smart)) { vm.setSmartMemory(it) }
                Text("При включённых фактах после ответа фоновая модель провайдера из аккаунта (если не задана — модель чата; при ошибке загрузки настроек анализ пропускается) получит отдельный, возможно платный запрос: текст вашего сообщения (до 4096 символов) и названия фактов, без фото. Пока есть предложение в чате, новых запросов для памяти не будет. Сохранение только с подтверждением.", style = MaterialTheme.typography.bodySmall)
                Toggle("Отключить профиль в этом чате", id in memory.excluded, ready) {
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
                    val editable = ready && !state.loadingPhoto && state.photo == null && memory.status == "Загружено"
                    var editing by remember { mutableStateOf<FactEdit?>(null) }
                    editing?.let { edit ->
                        FactDialog(edit, editable, vm) { editing = null }
                    }
                    Text("Изменения фактов сохраняются в аккаунте для всех устройств.")
                    OutlinedButton({ editing = FactEdit(memory.facts) }, enabled = editable && memory.facts.size < 500) {
                        Text(if (memory.facts.size >= 500) "Лимит: 500 фактов" else "Добавить факт")
                    }
                    if (memory.facts.isNotEmpty()) {
                        TextButton({ editing = FactEdit(memory.facts, clear = true) }, enabled = editable) {
                            Text("Удалить все факты", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    var query by remember { mutableStateOf("") }
                    OutlinedTextField(query, { query = it }, label = { Text("Найти факт") }, singleLine = true)
                    for ((key, value) in memory.facts) {
                        if (!key.contains(query, true) && !value.contains(query, true)) continue
                        Text(key, style = MaterialTheme.typography.titleSmall)
                        Text(value)
                        Row {
                            TextButton({ editing = FactEdit(memory.facts, key) }, enabled = editable) { Text("Изменить") }
                            TextButton({ editing = FactEdit(memory.facts, key, delete = true) }, enabled = editable) {
                                Text("Удалить")
                            }
                        }
                    }
                }
            }
        })
}

@Composable
private fun FactDialog(edit: FactEdit, ready: Boolean, vm: AmadeusViewModel, close: () -> Unit) {
    val old = edit.original
    var name by remember(edit) { mutableStateOf(edit.proposedName ?: old.orEmpty()) }
    var value by remember(edit) { mutableStateOf(edit.proposedValue ?: edit.snapshot[old].orEmpty()) }
    val saved by edit.saved.collectAsStateWithLifecycle()
    val error by edit.error.collectAsStateWithLifecycle()
    LaunchedEffect(saved) { if (saved) close() }
    val removing = edit.clear || edit.delete
    val key = if (name == old) name else name.trim()
    val duplicate = key != old && key in edit.snapshot
    val valid = removing || (!duplicate && key.isNotBlank() && key.length <= 256 &&
        value.isNotBlank() && value.length <= 8192)
    AlertDialog(
        containerColor = dialogFill(),
        onDismissRequest = { if (ready) close() },
        title = { Text(when {
            edit.clear -> "Очистить общую память?"
            edit.delete -> "Удалить факт?"
            old == null -> "Новый факт"
            else -> "Изменить факт"
        }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    edit.clear -> Text("Из аккаунта будут удалены все факты (${edit.snapshot.size}), включая скрытые поиском. Отменить это нельзя. Промпт и чаты останутся.")
                    edit.delete -> Text("Факт «$old» будет удалён из аккаунта на всех устройствах.\n\n$value")
                    else -> {
                        if (edit.proposedName != null) {
                            Text("Предложение модели. Проверьте перед сохранением в общую память аккаунта.")
                            if (old != null) Text("Будет заменён факт «$old»: ${edit.snapshot[old]}")
                        }
                        OutlinedTextField(name, { name = it }, enabled = ready, singleLine = true,
                            label = { Text("Название") }, isError = duplicate || key.length > 256,
                            supportingText = { Text(if (duplicate) "Название уже занято" else "${key.length}/256") })
                        OutlinedTextField(value, { value = it }, enabled = ready, minLines = 3, maxLines = 8,
                            label = { Text("Факт") }, isError = value.length > 8192,
                            supportingText = { Text("${value.length}/8192") })
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton({ vm.saveFact(edit, key, value) }, enabled = ready && valid && !saved) {
                Text(if (removing) "Удалить" else "Сохранить")
            }
        },
        dismissButton = { TextButton(close, enabled = ready) { Text("Отмена") } }
    )
}

@Composable
private fun Toggle(label: String, checked: Boolean, ready: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, change, enabled = ready)
    }
}
