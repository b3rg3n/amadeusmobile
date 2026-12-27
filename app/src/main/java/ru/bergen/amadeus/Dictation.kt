package ru.bergen.amadeus

import android.Manifest
import android.os.Build
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext

@Composable
internal fun Dictation(vm: AmadeusViewModel, state: AppState) {
    val context = LocalContext.current
    var session by rememberSaveable { mutableStateOf<String?>(null) }
    var text by rememberSaveable { mutableStateOf("") }
    var listening by remember { mutableStateOf(false) }
    fun notice(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    val permission = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        if (!granted) notice("Разреши доступ к микрофону для диктовки")
        else if (session == state.session?.id) listening = true
    }
    IconButton({
        if (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            notice("Нужен Android 12 или новее с локальным распознаванием речи. Облачная диктовка отключена.")
        } else {
            session = state.session?.id
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }, enabled = !state.busy && !state.switching && !listening) {
        Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_mic), "Диктовка")
    }
    if (listening) LocalSpeech { result, error ->
        listening = false
        if (error != null) notice(error)
        if (result != null) text = result
    }
    if (text.isNotEmpty()) AlertDialog({ text = "" }, text = {
        OutlinedTextField(text, { text = it }, maxLines = 8)
    }, confirmButton = { TextButton({
        vm.editDraft(listOf(state.session?.draft.orEmpty(), text).filter(String::isNotBlank).joinToString(" "))
        text = ""
    }, enabled = !state.switching && !state.busy && session != null && state.session?.id == session) { Text("В черновик") } },
        dismissButton = { TextButton({ text = "" }) { Text("Отмена") } })
}
