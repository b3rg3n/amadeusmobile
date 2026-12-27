package ru.bergen.amadeus

import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import android.Manifest
import android.os.Build
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext

internal enum class SpeechPhase { Idle, Listening, Processing }

@Composable
internal fun Dictation(vm: AmadeusViewModel, state: AppState, phase: SpeechPhase, change: (SpeechPhase) -> Unit) {
    val context = LocalContext.current
    val session = state.session?.id
    fun notice(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    fun editable(): Boolean {
        val now = vm.state.value
        return session != null && now.session?.id == session && !now.busy && !now.starting && (!now.switching || now.syncing)
    }
    val permission = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        if (!granted) notice("Разреши доступ к микрофону для диктовки")
        else if (editable()) change(SpeechPhase.Listening)
    }
    when (phase) {
        SpeechPhase.Idle -> IconButton({
            if (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                notice("Нужен Android 12 или новее с локальным распознаванием речи. Облачная диктовка отключена.")
            } else permission.launch(Manifest.permission.RECORD_AUDIO)
        }, enabled = !state.busy && !state.switching && !state.starting) {
            Icon(painterResource(R.drawable.ic_mic), "Диктовка")
        }
        SpeechPhase.Listening -> FilledIconButton({ change(SpeechPhase.Processing) }) {
            Icon(painterResource(R.drawable.ic_stop), "Завершить диктовку")
        }
        SpeechPhase.Processing -> IconButton({}, enabled = false) {
            CircularProgressIndicator(androidx.compose.ui.Modifier.size(20.dp), strokeWidth = 2.dp)
        }
    }
    if (phase != SpeechPhase.Idle) {
        if (!editable()) {
            LaunchedEffect(Unit) { change(SpeechPhase.Idle) }
            return
        }
        LocalSpeech(phase == SpeechPhase.Processing, { change(SpeechPhase.Processing) }) { result, error ->
            change(SpeechPhase.Idle)
            if (error != null) notice(error)
            if (result != null && editable()) {
                val draft = vm.state.value.session?.draft.orEmpty()
                val separator = if (draft.isEmpty() || draft.last().isWhitespace()) "" else " "
                vm.editDraft(draft + separator + result)
            }
        }
    }
}
