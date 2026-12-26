package ru.bergen.amadeus

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun ColumnScope.Conversation(state: AppState, active: Profile?, model: AmadeusViewModel) {
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> uri?.let(model::attach) }
    val draft = state.session?.draft.orEmpty()
    Text(stringResource(R.string.agent), color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.labelLarge)
    Text(if (active == null) stringResource(R.string.offline)
        else stringResource(R.string.current_model, active.name, active.model),
        maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
    if (state.turns.isEmpty()) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.primary)
        }
    } else {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), reverseLayout = true,
            contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(state.turns.asReversed(), key = { it.runId }) { turn ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(Modifier.align(Alignment.End).padding(start = 32.dp),
                        color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.large) {
                        SelectionContainer { Text(turn.prompt, Modifier.padding(12.dp)) }
                    }
                    Text(turn.modelId, style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary)
                    if (turn.answer.isNotEmpty()) SelectionContainer { Text(turn.answer) }
                    when (turn.status) {
                        RunStatus.running -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        RunStatus.done -> Unit
                        RunStatus.cancelled -> Text(stringResource(R.string.cancelled))
                        else -> Text(turn.error ?: stringResource(R.string.interrupted),
                            color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
    state.notice?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
    if (state.loadingPhoto) LinearProgressIndicator(Modifier.fillMaxWidth())
    state.photo?.let {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(it.preview.asImageBitmap(), stringResource(R.string.photo), Modifier.size(64.dp))
            Text(stringResource(R.string.vision_note), Modifier.weight(1f).padding(8.dp),
                style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { model.attach(null) }, enabled = !state.busy) {
                Text(stringResource(R.string.detach))
            }
        }
    }
    OutlinedTextField(value = draft, onValueChange = model::editDraft, readOnly = state.starting,
        modifier = Modifier.fillMaxWidth(), placeholder = { Text(stringResource(R.string.message)) },
        shape = MaterialTheme.shapes.extraLarge, maxLines = 4)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(onClick = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
            enabled = !state.busy && !state.loadingPhoto) { Text(stringResource(R.string.photo)) }
        if (state.busy) Button(onClick = model::stop) { Text(stringResource(R.string.stop)) }
        else Button(onClick = { active?.let(model::send) }, enabled = !active?.model.isNullOrBlank() &&
            !state.loadingPhoto && (draft.isNotBlank() || state.photo != null)) {
            Text(stringResource(R.string.send))
        }
    }
}
