package ru.bergen.amadeus

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier

@Composable
internal fun BranchActions(vm: AmadeusViewModel, turn: Turn, profile: Profile?) {
    val state by vm.state.collectAsState()
    val ready = !state.busy && !state.switching && !state.loadingPhoto && state.photo == null
    var mode by remember(turn.runId) { mutableStateOf(0) }
    var text by remember(turn.runId) { mutableStateOf(turn.prompt) }
    Row {
        TextButton({ text = turn.prompt; mode = 1 }, enabled = ready) { Text("Изменить") }
        TextButton({ text = turn.prompt; mode = 2 }, enabled = ready && profile != null) { Text("Повторить") }
    }
    if (mode == 0) return
    val parts = vm.files.list(turn.runId)
    var include by remember { mutableStateOf(parts.isNotEmpty()) }
    val valid = parts.size <= 6 && parts.sumOf { it.optLong("size") } <= FILE_LIMIT && parts.all {
        it.optString("contentType") in listOf("image/jpeg", "image/png", "image/webp", "application/pdf", "text/plain")
    }
    AlertDialog({ mode = 0 }, title = { Text("Новая ветка") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Предыдущая переписка копируется как текст. Исходный чат и его черновик останутся в истории.")
            if (mode == 1) OutlinedTextField(text, { text = it }, maxLines = 6)
            else Text(text, maxLines = 5)
            if (parts.isNotEmpty()) {
                Row {
                    Checkbox(include, { include = it })
                    Text("Включить файлы этого сообщения: " + parts.joinToString { it.getString("name") })
                }
                if (!valid) Text("Размер или формат не поддерживается. Снимите отметку для продолжения без файлов.")
            }
            if (mode == 2) Text("Новый запрос: ${profile?.name} · ${profile?.model}. Возможна оплата. Без инструментов.")
        }
    }, confirmButton = {
        TextButton({
            vm.branch(turn, text, include, if (mode == 2) profile else null)
            mode = 0
        }, enabled = ready && (!include || valid) && (include || text.isNotBlank()) && (mode == 1 || profile != null)) {
            Text(if (mode == 1) "В черновик" else "Отправить")
        }
    }, dismissButton = { TextButton({ mode = 0 }) { Text("Отмена") } })
}
