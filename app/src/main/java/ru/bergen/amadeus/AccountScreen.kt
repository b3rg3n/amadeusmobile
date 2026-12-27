package ru.bergen.amadeus

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

internal data class CloudState(val email: String, val message: String = "", val keys: List<RemoteKey>? = null)
private data class Transfer(val provider: Provider, val row: RemoteKey?, val download: Boolean)

@Composable
private fun Password(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, singleLine = true, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        label = { Text("Пароль Amadeus") }, visualTransformation = PasswordVisualTransformation())
}

@Composable
internal fun AccountScreen(vm: AmadeusViewModel, connections: ConnectionsViewModel, back: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val cloud by vm.cloud.collectAsStateWithLifecycle()
    val registry by connections.registry.collectAsStateWithLifecycle()
    val busy by connections.busy.collectAsStateWithLifecycle()
    val ready = !state.switching && !busy && !state.busy && !state.loadingPhoto && state.photo == null
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<Transfer?>(null) }
    BackHandler(state.switching) {}
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(back, enabled = !state.switching) { Text("← Настройки") }
            Text("Аккаунт Amadeus", style = MaterialTheme.typography.headlineSmall)
            Text("ai.studymanager.site", color = MaterialTheme.colorScheme.primary)
            if (state.switching) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (cloud.message.isNotBlank()) Text(cloud.message)
            if (state.busy || state.photo != null || state.loadingPhoto) Text("Завершите генерацию или уберите фото в чате.")
            if (vm.owner.isEmpty()) {
                Text("После входа откроется отдельная история аккаунта. Локальные чаты и ключи останутся на телефоне и снова появятся после выхода.")
                OutlinedTextField(email, { email = it }, singleLine = true, label = { Text("Почта") },
                    modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                Password(password) { password = it }
                Button({
                    val mail = email
                    val secret = password
                    password = ""
                    vm.account { login(mail, secret); "Вход выполнен" }
                }, enabled = ready && email.isNotBlank() && password.isNotBlank()) { Text("Войти") }
            } else {
                Speaker(cloud.email, avatar = vm.avatar.collectAsStateWithLifecycle().value)
                MemoryButton(vm, state)
                Text("Синхронизация отправляет и загружает текст чатов аккаунта без черновиков. Удаление на телефоне только скрывает облачный чат.")
                val automatic by vm.autoSync.collectAsStateWithLifecycle()
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Автосинхронизация всех чатов аккаунта при открытии, после ответа и переименования", Modifier.weight(1f))
                    Switch(checked = automatic, onCheckedChange = vm::setAutoSync, enabled = ready)
                }
                val media by vm.mediaSync.collectAsStateWithLifecycle()
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Отправлять также все вложения аккаунта, включая старые. С компьютера — скачивание по нажатию (до 6 МиБ).", Modifier.weight(1f))
                    Switch(checked = media, onCheckedChange = vm::setMedia, enabled = ready)
                }
                Button(vm::syncChats, enabled = ready) { Text("Синхронизировать чаты") }
                HorizontalDivider()
                Text("Ключи PlusVibe и Polza", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(vm::listKeys, enabled = ready) { Text("Загрузить список подключений") }
                cloud.keys?.let { rows ->
                    supported.forEach { p ->
                        val local = registry.profiles[p]?.hasKey == true
                        Text(p.label, style = MaterialTheme.typography.titleSmall)
                        for (row in rows.filter { it.provider == p }) {
                            Text("${row.name} · ${row.id.take(8)}")
                            if (row.present) TextButton({ confirm = Transfer(p, row, true) }, enabled = ready) {
                                Text("Восстановить на телефоне")
                            }
                            if (local) TextButton({ confirm = Transfer(p, row, false) }, enabled = ready) {
                                Text("Заменить в аккаунте")
                            }
                        }
                        if (local) TextButton({ confirm = Transfer(p, null, false) }, enabled = ready) { Text("Создать копию в аккаунте") }
                    }
                }
                HorizontalDivider()
                Text("После выхода кеш и зашифрованные ключи останутся в отдельном хранилище аккаунта на устройстве.")
                TextButton({ vm.account { logout(); "Выход" } }, enabled = ready) { Text("Выйти на этом устройстве") }
            }
        }
    }
    confirm?.let { transfer ->
        var secret by remember { mutableStateOf("") }
        val p = transfer.provider
        val row = transfer.row
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text(p.label) }, text = {
            Column {
                Text("${cloud.email} · ${row?.name ?: p.label}")
                if (transfer.download) {
                    Text("Заменить ключ на телефоне? После восстановления выберите модель в подключениях.")
                    Password(secret) { secret = it }
                } else Text(if (row == null) "Отправить ключ на ai.studymanager.site?" else "Перезаписать ключ в облаке ключом с телефона?")
            }
        }, confirmButton = {
            TextButton({
                val input = secret
                confirm = null
                vm.account { store ->
                    if (transfer.download) {
                        restore(requireNotNull(row), input, store)
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { connections.reload() }
                        "Ключ сохранён. Выберите модель в подключениях."
                    } else {
                        upload(p, row, store)
                        vm.cloud.value = vm.cloud.value.copy(keys = null)
                        "Ключ отправлен в аккаунт"
                    }
                }
            }, enabled = ready && (!transfer.download || secret.isNotBlank())) { Text("Подтвердить") }
        }, dismissButton = { TextButton({ confirm = null }) { Text("Отмена") } })
    }
}
