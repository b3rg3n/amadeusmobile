package ru.bergen.amadeus

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

@Composable
internal fun ColumnScope.Conversation(state: AppState, active: Profile?, model: AmadeusViewModel) {
    val document = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { it?.let(model::attach) }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> uri?.let(model::attach) }
    val draft = state.session?.draft.orEmpty()
    Text("${stringResource(R.string.agent)} · В контексте: ${state.turns.count { it.status == RunStatus.done }}", color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.labelLarge)
    MemoryButton(model, state, compact = true)
    Row {
        ToolsButton(model, state)
        Dictation(model, state)
        if (active != null && active.provider in supported) Money(model, active, state)
    }
    if (state.switching && model.owner.isNotEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (state.turns.isEmpty()) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.primary)
        }
    } else {
        MessageFeed(state.turns, model.owner, state.switching, model, active)
    }
    state.notice?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
    if (state.loadingPhoto) LinearProgressIndicator(Modifier.fillMaxWidth())
    state.photo?.let { pack ->
        androidx.compose.foundation.lazy.LazyRow {
            items(pack.parts.size) { i ->
                val part = pack.parts[i]
                TextButton({ model.detach(i) }, enabled = !state.busy && !state.loadingPhoto) {
                    part.preview?.let { Image(it.asImageBitmap(), null, Modifier.size(44.dp)) }
                    Text("${part.name.take(24)} · ${part.bytes.size / 1024} КБ ×")
                }
            }
        }
    }
    OutlinedTextField(value = draft, onValueChange = model::editDraft, readOnly = state.starting || (state.switching && !state.syncing),
        modifier = Modifier.fillMaxWidth(), placeholder = { Text(stringResource(R.string.message)) },
        shape = MaterialTheme.shapes.extraLarge, maxLines = 4)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(onClick = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
            enabled = !state.switching && !state.busy && !state.loadingPhoto) { Text(stringResource(R.string.photo)) }
        TextButton({ document.launch(arrayOf("application/pdf", "image/*", "text/*", "application/json")) },
            enabled = !state.busy && !state.switching && !state.loadingPhoto) { Text("Файл") }
        if (state.busy) Button(onClick = model::stop) { Text(stringResource(R.string.stop)) }
        else Button(onClick = { active?.let(model::send) }, enabled = !state.switching && !active?.model.isNullOrBlank() &&
            !state.loadingPhoto && (draft.isNotBlank() || state.photo != null)) {
            Text(stringResource(R.string.send))
        }
    }
}
