package ru.bergen.amadeus

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider

class CameraProvider : FileProvider()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AttachmentButton(model: AmadeusViewModel, state: AppState) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    var camera by rememberSaveable { mutableStateOf(false) }
    var chat by rememberSaveable { mutableStateOf<String?>(null) }
    val permission = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        if (granted) camera = chat != null && chat == state.session?.id
        else Toast.makeText(context, "Для съёмки нужен доступ к камере", Toast.LENGTH_LONG).show()
    }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        uri?.let { model.attach(it, chat) }
    }
    val document = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        uri?.let { model.attach(it, chat) }
    }
    IconButton({ chat = state.session?.id; expanded = true },
        enabled = !state.switching && !state.busy && !state.loadingPhoto) {
        Icon(painterResource(R.drawable.ic_clip), "Прикрепить")
    }
    if (expanded) ModalBottomSheet(containerColor = dialogFill(), onDismissRequest = { expanded = false }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Text("Прикрепить", Modifier.padding(12.dp), style = MaterialTheme.typography.titleLarge)
            DropdownMenuItem(text = { Text("Выбрать фото из галереи") }, onClick = {
                expanded = false
                picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
            })
            DropdownMenuItem(text = { Text("Сделать фото") }, onClick = {
                expanded = false
                permission.launch(Manifest.permission.CAMERA)
            })
            DropdownMenuItem(text = { Text("Выбрать файл") }, onClick = {
                expanded = false
                document.launch(arrayOf("application/pdf", "image/*", "text/*", "application/json"))
            })
        }
    }
    if (camera) ChatCamera(close = { camera = false }) { file ->
        camera = false
        model.attach(FileProvider.getUriForFile(context, "${context.packageName}.camera", file), chat, file)
    }
}
