package ru.bergen.amadeus

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

internal fun Registry.forChat(session: ChatSession): Profile? {
    val id = session.providerId ?: return active
    // Never silently redirect an existing conversation to another connection.
    val row = profiles.values.firstOrNull { it.id == id && it.model.isNotBlank() } ?: return null
    return row.copy(model = session.modelId ?: row.model)
}

@Composable
internal fun ChatModel(state: AppState, registry: Registry, vm: ConnectionsViewModel,
                       account: AmadeusViewModel, choose: (Profile) -> Unit, configure: () -> Unit) {
    var show by remember { mutableStateOf(false) }
    val session = requireNotNull(state.session)
    val active = registry.forChat(session)
    val label = when {
        active != null -> "${active.name} · ${active.model}"
        session.providerId != null -> stringResource(R.string.missing_profile)
        else -> stringResource(R.string.chat_model)
    }
    val enabled = !state.busy && !state.switching && !state.loadingPhoto
    Column(Modifier.fillMaxWidth().clickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button) {
        show = true
    }.padding(vertical = 3.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
        Text(session.title, maxLines = 1, style = MaterialTheme.typography.titleMedium, overflow = TextOverflow.Ellipsis)
        Text("$label ▾", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 1f else .6f))
    }
    if (!show) return
    val catalogs by vm.models.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<Profile?>(null) }
    var filter by remember { mutableStateOf("") }
    val row = selected
    fun pick(profile: Profile) { if (!state.switching) { choose(profile); show = false } }
    AlertDialog(containerColor = dialogFill(), onDismissRequest = { show = false }, title = { Text(row?.name ?: stringResource(R.string.chat_model)) },
        text = {
            if (row == null) LazyColumn {
                items(registry.profiles.values.filter { it.model.isNotBlank() }) { profile ->
                    val saved = state.choices.find { it.providerId == profile.id }?.modelId ?: profile.model
                    ListItem(colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        headlineContent = { Text(profile.name) }, supportingContent = { Text(saved) },
                        modifier = Modifier.clickable { pick(profile.copy(model = saved)) },
                        trailingContent = { TextButton(onClick = { selected = profile }) {
                            Text(stringResource(R.string.models_list))
                        } })
                }
                item { TextButton(onClick = { show = false; configure() }) { Text(stringResource(R.string.connections)) } }
            } else Column {
                TextButton(onClick = { vm.refresh(row) }, enabled = !busy) { Text(stringResource(R.string.check_catalog)) }
                if (busy) LinearProgressIndicator()
                notice?.takeIf { it.first == row.provider }?.let { Text(stringResource(it.second), style = MaterialTheme.typography.bodySmall) }
                OutlinedTextField(filter, { if (it.length <= 1024) filter = it }, singleLine = true,
                    placeholder = { Text(stringResource(if (row.manual) R.string.search_manual else R.string.filter_models)) })
                val directory by account.modelDirectory.collectAsStateWithLifecycle()
                val service = remember(row) { row.modelService() }
                val prefs = directory.find(service)
                val favorites = prefs?.favorites.orEmpty()
                val editable = !state.switching && state.photo == null && !state.loadingPhoto
                var onlyStars by remember(row) { mutableStateOf(false) }
                var backgroundMode by remember(row) { mutableStateOf(false) }
                val settingBackground = backgroundMode && prefs != null
                if (state.switching) LinearProgressIndicator()
                if (directory.notice.isNotEmpty() && service.isNotEmpty()) Text(directory.notice, color = MaterialTheme.colorScheme.error)
                if (prefs != null) Row {
                    FilterChip(onlyStars, { onlyStars = !onlyStars }, { Text("★ ${favorites.size}") })
                    Spacer(Modifier.width(8.dp))
                    FilterChip(settingBackground, { backgroundMode = !backgroundMode }, { Text("Фоновая") })
                }
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    if (service.isNotEmpty() && account.owner.isNotEmpty()) item {
                        Column {

                            if (prefs == null) {
                                Text(if (directory.rows.any { it.service == service }) "Несколько подключений в облаке. Избранное недоступно."
                                    else "Для избранного нужно подключение этого провайдера в аккаунте.")
                            } else {
                                Text("Память: ${prefs.background ?: "модель чата"}", style = MaterialTheme.typography.bodySmall)
                                Text(if (settingBackground) "Выберите фоновую модель для аккаунта. Анализ памяти может быть платным."
                                    else "★ сохраняет избранное в аккаунте", style = MaterialTheme.typography.bodySmall)
                                if (settingBackground && prefs.background != null) TextButton({
                                    account.saveModels(prefs, favorites, null)
                                    backgroundMode = false
                                }, enabled = editable) { Text("Использовать модель чата") }
                            }
                            if (state.photo != null) Text("Сначала отправьте или уберите фото")
                            TextButton(account::refreshModels, enabled = editable) { Text("Обновить из аккаунта") }
                        }
                    }
                    val ids = if (onlyStars && prefs != null) favorites else
                        (favorites + listOfNotNull(row.model, prefs?.background) + catalogs[row.provider].orEmpty() +
                            listOfNotNull(filter.trim().takeIf { row.manual && it.isNotEmpty() })).distinct()
                    val matches = ids.filter { it.contains(filter.trim(), ignoreCase = true) }
                    if (matches.isEmpty()) item { Text("Нет моделей по этому фильтру") }
                    items(matches, key = { it }) { id ->
                        val starred = id in favorites
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            if (prefs != null) IconButton(onClick = {
                                account.saveModels(prefs, if (starred) favorites - id else favorites + id, prefs.background)
                            }, enabled = editable) { Text(if (starred) "★" else "☆", style = MaterialTheme.typography.titleLarge) }
                            Text(id, Modifier.weight(1f).clickable(enabled = !state.switching && (!settingBackground || editable)) {
                                if (settingBackground) {
                                    account.saveModels(prefs, favorites, id)
                                    backgroundMode = false
                                } else pick(row.copy(model = id))
                            }.padding(vertical = 14.dp))
                        }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = {
            if (row == null) show = false else { selected = null; filter = "" }
        }) { Text(stringResource(R.string.back)) } })
}
