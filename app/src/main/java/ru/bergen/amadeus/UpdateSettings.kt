package ru.bergen.amadeus

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun UpdateSettings(visible: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var update by remember { mutableStateOf<ApkUpdate?>(null) }
    var apk by remember { mutableStateOf<File?>(null) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var checked by remember { mutableStateOf(false) }

    fun install() {
        val file = apk ?: return
        try {
            check(file.exists())
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.camera", file)
            context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
            note = "Подтвердите обновление в Android"
        } catch (_: Exception) {
            apk = null
            note = "Не удалось открыть установщик Android"
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (context.packageManager.canRequestPackageInstalls()) install()
        else note = "Разрешите установку из Amadeus в настройках Android"
    }
    fun proceed() {
        if (context.packageManager.canRequestPackageInstalls()) install()
        else try {
            permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
        } catch (_: Exception) {
            note = "Разрешите установку из Amadeus в настройках Android"
        }
    }
    fun runAction() {
        if (busy) return
        val target = update
        checked = true
        busy = true
        scope.launch {
            try {
                if (target == null) {
                    note = "Проверяем обновления…"
                    update = checkUpdate()
                    note = update?.let { "Доступна версия ${it.version}" } ?: "Установлена последняя версия"
                } else {
                    if (apk == null) {
                        note = "Скачиваем и проверяем APK…"
                        apk = downloadUpdate(context.applicationContext, target)
                    }
                    note = "Версия ${target.version} готова к установке"
                    proceed()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                note = if (target == null) "Не удалось проверить обновления" else "Не удалось скачать или проверить APK"
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(visible) { if (visible && !checked) runAction() }
    Column(Modifier.padding(16.dp)) {
        Text("Amadeus ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
        if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall)
        OutlinedButton(::runAction, Modifier.fillMaxWidth(), enabled = !busy) {
            Text(when {
                apk != null -> "Установить обновление"
                update != null -> "Скачать ${update?.version} и установить"
                else -> "Проверить обновления"
            })
        }
    }
}
