package ru.bergen.amadeus

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext

@Composable
internal fun Dictation(vm: AmadeusViewModel, state: AppState) {
    val context = LocalContext.current
    var session by rememberSaveable { mutableStateOf<String?>(null) }
    var text by rememberSaveable { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim().orEmpty()
            if (text.isEmpty()) Toast.makeText(context, "Не удалось распознать речь", Toast.LENGTH_SHORT).show()
        }
    }
    TextButton({ confirm = true }, enabled = !state.busy && !state.switching) { Text("Диктовка") }
    if (confirm) AlertDialog({ confirm = false }, text = {
        Text("Открыть системное распознавание речи? Сервис Android может передавать звук в сеть. Текст можно проверить до отправки.")
    }, confirmButton = { TextButton({
        confirm = false
        session = state.session?.id
        try {
            launcher.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            })
        } catch (_: RuntimeException) {
            Toast.makeText(context, "Системная диктовка недоступна", Toast.LENGTH_LONG).show()
        }
    }) { Text("Начать") } }, dismissButton = { TextButton({ confirm = false }) { Text("Отмена") } })
    if (text.isNotEmpty()) AlertDialog({ text = "" }, text = {
        OutlinedTextField(text, { text = it }, maxLines = 8)
    }, confirmButton = { TextButton({
        vm.editDraft(listOf(state.session?.draft.orEmpty(), text).filter(String::isNotBlank).joinToString(" "))
        text = ""
    }, enabled = !state.switching && !state.busy && session != null && state.session?.id == session) { Text("В черновик") } },
        dismissButton = { TextButton({ text = "" }) { Text("Отмена") } })
}
