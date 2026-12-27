package ru.bergen.amadeus

import android.content.SharedPreferences
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
internal fun WorkJournal(turn: Turn, owner: String, switching: Boolean) {
    val context = LocalContext.current
    val actions = remember(owner) { context.getSharedPreferences("actions-$owner", 0) }
    val id = turn.runId
    val running = turn.status == RunStatus.running
    var events by remember(owner, id, switching, running) {
        mutableStateOf(actions.getString(id, null) ?: if (owner.isBlank()) null else
            context.getSharedPreferences("sync-$owner", 0).getString("events:$id", null))
    }
    if (running) DisposableEffect(actions, id, switching) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            if (key == id) events = prefs.getString(id, null)
        }
        actions.registerOnSharedPreferenceChangeListener(listener)
        events = actions.getString(id, events)
        onDispose { actions.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var expanded by rememberSaveable(owner, id) { mutableStateOf(true) }
    val status = when (turn.status) {
        RunStatus.running -> if (turn.answer.isEmpty()) "Ожидание ответа…" else "Получаю ответ…"
        RunStatus.done -> "Ответ получен"
        RunStatus.cancelled -> "Генерация остановлена"
        RunStatus.error -> "Ошибка генерации"
        RunStatus.interrupted -> "Генерация прервана"
    }
    Column(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(if (expanded) "Журнал работы ▴" else "Журнал работы ▾",
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        if (expanded) {
            events?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
