package ru.bergen.amadeus

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.core.content.FileProvider
import android.widget.Toast
import java.io.File
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

class CameraProvider : FileProvider()

@Composable
private fun PhotoButton(model: AmadeusViewModel, state: AppState) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    var chat by rememberSaveable { mutableStateOf<String?>(null) }
    var shot by rememberSaveable { mutableStateOf<String?>(null) }
    val dir = File(context.cacheDir, "camera")
    fun uri(file: File) = FileProvider.getUriForFile(context, "${context.packageName}.camera", file)
    val camera = rememberLauncherForActivityResult(TakePicture()) { ok ->
        val name = shot ?: return@rememberLauncherForActivityResult
        shot = null
        val file = File(dir, name)
        if (ok) model.attach(uri(file), chat, file) else file.delete()
    }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { result ->
        result?.let { model.attach(it, chat) }
    }
    Box {
        TextButton({ chat = state.session?.id; expanded = true },
            enabled = !state.switching && !state.busy && !state.loadingPhoto && shot == null) {
            Text(stringResource(R.string.photo))
        }
        DropdownMenu(expanded, { expanded = false }) {
            DropdownMenuItem(text = { Text("Сфотографировать") }, onClick = {
                expanded = false
                try {
                    dir.mkdirs()
                    val file = File.createTempFile("shot-", ".jpg", dir)
                    shot = file.name
                    camera.launch(uri(file))
                } catch (_: Exception) {
                    shot?.let { File(dir, it).delete() }
                    shot = null
                    Toast.makeText(context, "Не удалось открыть камеру", Toast.LENGTH_LONG).show()
                }
            })
            DropdownMenuItem(text = { Text("Выбрать из галереи") }, onClick = {
                expanded = false
                picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
            })
        }
    }
}

@Composable
internal fun ColumnScope.Conversation(state: AppState, active: Profile?, model: AmadeusViewModel) {
    val document = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri -> uri?.let { model.attach(it) } }
    val draft = state.session?.draft.orEmpty()
    MemoryButton(model, state, compact = true)
    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        ToolsButton(model, state)
        Dictation(model, state)
        if (active != null && active.provider in supported) Money(model, active, state)
        Text("${stringResource(R.string.agent)} · В контексте: ${state.turns.count { it.status == RunStatus.done }}",
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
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
    val look = LocalLook.current
    ChatPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(6.dp)) {
            OutlinedTextField(value = draft, onValueChange = model::editDraft, readOnly = state.starting || (state.switching && !state.syncing),
                modifier = Modifier.fillMaxWidth(), placeholder = { Text(stringResource(R.string.message)) },
                shape = MaterialTheme.shapes.extraLarge, maxLines = 4)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.SpaceBetween) {
                PhotoButton(model, state)
                TextButton({ document.launch(arrayOf("application/pdf", "image/*", "text/*", "application/json")) },
                    enabled = !state.busy && !state.switching && !state.loadingPhoto) { Text("Файл") }
                if (state.busy) Button(onClick = model::stop) { Text(stringResource(R.string.stop)) }
                else Button(colors = ButtonDefaults.buttonColors(containerColor = look.accent, contentColor = look.foreground), onClick = { active?.let(model::send) }, enabled = !state.switching && !active?.model.isNullOrBlank() &&
                    !state.loadingPhoto && (draft.isNotBlank() || state.photo != null)) {
                    Text(stringResource(R.string.send))
                }
            }
        }
    }
}
