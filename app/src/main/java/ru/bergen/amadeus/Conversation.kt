package ru.bergen.amadeus

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

@Composable
internal fun ColumnScope.Conversation(state: AppState, active: Profile?, model: AmadeusViewModel) {
    val draft = state.session?.draft.orEmpty()
    if (state.switching && model.owner.isNotEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (state.turns.isEmpty()) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.primary)
        }
    } else {
        MessageFeed(state.turns, model.owner, state.switching, model, active,
            ready = !state.busy && !state.switching && !state.loadingPhoto && state.photo == null)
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
    val look = LocalLook.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    var speech by remember { mutableStateOf(SpeechPhase.Idle) }
    val canSend = speech == SpeechPhase.Idle && !state.switching && !active?.model.isNullOrBlank() && !state.loadingPhoto &&
        (draft.isNotBlank() || state.photo != null)
    ChatPanel(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            AttachmentButton(model, state)
            Dictation(model, state, speech) { speech = it }
            val colors = MaterialTheme.colorScheme
            androidx.compose.foundation.text.BasicTextField(
                value = draft, onValueChange = model::editDraft, maxLines = 4,
                readOnly = state.starting || (state.switching && !state.syncing),
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 10.dp),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(look.accent),
                decorationBox = { field ->
                    Box {
                        if (draft.isEmpty()) Text(stringResource(R.string.message), color = colors.onSurfaceVariant,
                            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        field()
                    }
                })
            FilledIconButton(onClick = {
                if (state.busy) model.stop() else active?.let {
                    keyboard?.hide()
                    focus.clearFocus()
                    model.send(it)
                }
            }, enabled = state.busy || canSend, colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = look.accent, contentColor = look.foreground)) {
                val description = stringResource(if (state.busy) R.string.stop else R.string.send)
                Icon(androidx.compose.ui.res.painterResource(if (state.busy) R.drawable.ic_stop else R.drawable.ic_enter), description)
            }
        }
    }
}
