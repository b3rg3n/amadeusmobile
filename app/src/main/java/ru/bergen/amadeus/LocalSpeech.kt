package ru.bergen.amadeus

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

@Composable
internal fun LocalSpeech(onFinish: (String?, String?) -> Unit) {
    val context = LocalContext.current
    var engine by remember { mutableStateOf<SpeechRecognizer?>(null) }
    var waiting by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    fun finish(text: String? = null, error: String? = null) {
        if (finished) return
        finished = true
        onFinish(text, error)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { finish() }
    DisposableEffect(Unit) {
        try {
            check(Build.VERSION.SDK_INT >= 31)
            val local = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            engine = local
            local.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
                override fun onEndOfSpeech() { waiting = true }
                override fun onResults(results: Bundle?) {
                    val result = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim()
                    if (result.isNullOrEmpty()) finish(error = "Не удалось разобрать речь") else finish(result)
                }
                override fun onError(error: Int) = finish(error = when (error) {
                    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "Установи офлайн-пакет русского языка в настройках распознавания речи Android."
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "Сервис телефона не поддерживает русский язык офлайн."
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Не удалось разобрать речь. Попробуй ещё раз."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Нужен доступ к микрофону"
                    else -> "Ошибка локального распознавания ($error). Проверь офлайн-пакет русского языка."
                })
            })
            local.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            })
        } catch (_: RuntimeException) {
            finish(error = "Не удалось запустить локальную диктовку")
        }
        onDispose {
            finished = true
            engine?.cancel()
            engine?.destroy()
        }
    }
    LaunchedEffect(waiting) {
        kotlinx.coroutines.delay(if (waiting) 15000L else 60000L)
        finish(error = "Время диктовки истекло")
    }
    AlertDialog({ finish() }, text = { Text(if (waiting) "Распознаю…" else "Говори · распознавание на телефоне") },
        confirmButton = { TextButton({ waiting = true; engine?.stopListening() }, enabled = !waiting) { Text("Готово") } },
        dismissButton = { TextButton({ finish() }) { Text("Отмена") } })
}
