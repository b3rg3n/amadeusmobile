package ru.bergen.amadeus

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

internal fun ChatSession.withTurn(turn: Turn): ChatSession {
    val next = copy(providerId = turn.providerId, modelId = turn.modelId, updatedAt = System.currentTimeMillis())
    if (titleSource != null) return next
    val text = turn.prompt.trim().replace(Regex("\\s+"), " ")
    val preview = if (text.length <= 64) text else text.take(63).trimEnd { it.isHighSurrogate() || it.isWhitespace() } + "…"
    return next.copy(title = preview.ifBlank { title }, titleSource = "preview")
}

@Composable
internal fun ColumnScope.ChatHistory(state: AppState, model: AmadeusViewModel, default: Profile?, close: () -> Unit) {
    val chats by model.sessions.collectAsStateWithLifecycle(emptyList())
    var rename by remember { mutableStateOf<ChatSession?>(null) }
    var delete by remember { mutableStateOf<ChatSession?>(null) }
    val ready = !state.busy && !state.loadingPhoto && !state.switching
    val navigate = ready && state.photo == null
    Button(onClick = { model.createChat(default); close() }, enabled = navigate,
        modifier = Modifier.fillMaxWidth().padding(12.dp)) { Text(stringResource(R.string.chat)) }
    if (!navigate) Text(stringResource(if (state.photo != null) R.string.photo_lock else R.string.chat_lock),
        style = MaterialTheme.typography.bodySmall)
    LazyColumn(Modifier.weight(1f)) {
        items(chats, key = { it.id }) { chat ->
            val selected = chat.id == state.session?.id
            var menu by remember { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                NavigationDrawerItem(selected = selected,
                    colors = NavigationDrawerItemDefaults.colors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = .16f),
                        unselectedContainerColor = androidx.compose.ui.graphics.Color.Transparent), modifier = Modifier.weight(1f), onClick = {
                    if (navigate && !selected) model.selectChat(chat.id)
                    if (navigate || selected) close()
                }, label = {
                    Column {
                        Text(chat.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (chat.draft.isNotBlank()) Text(stringResource(R.string.draft) + ": " + chat.draft.trimStart(),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary)
                    }
                })
                Box {
                    IconButton(onClick = { menu = true }, enabled = ready) { Text("•••") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.rename_chat)) },
                            onClick = { menu = false; rename = chat })
                        DropdownMenuItem(text = { Text(stringResource(R.string.delete_chat)) }, enabled = navigate || !selected,
                            onClick = { menu = false; delete = chat })
                    }
                }
            }
        }
    }
    rename?.let { target ->
        var title by remember(target.id) { mutableStateOf(target.title) }
        AlertDialog(containerColor = dialogFill(), onDismissRequest = { rename = null }, title = { Text(stringResource(R.string.rename_chat)) },
            text = { OutlinedTextField(title, { if (it.length <= 120) title = it }, singleLine = true) },
            confirmButton = { TextButton(enabled = title.isNotBlank(), onClick = {
                model.renameChat(target.id, title); rename = null
            }) { Text(stringResource(R.string.save_chat)) } },
            dismissButton = { TextButton(onClick = { rename = null }) { Text(stringResource(R.string.cancel_action)) } })
    }
    delete?.let { target ->
        AlertDialog(containerColor = dialogFill(), onDismissRequest = { delete = null }, title = { Text(stringResource(R.string.delete_chat)) },
            text = { Text(stringResource(R.string.delete_question, target.title)) },
            confirmButton = { TextButton(onClick = {
                model.deleteChat(target.id); delete = null
            }) { Text(stringResource(R.string.delete_chat), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { delete = null }) { Text(stringResource(R.string.cancel_action)) } })
    }
}
