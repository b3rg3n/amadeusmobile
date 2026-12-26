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
                       choose: (Profile) -> Unit, configure: () -> Unit) {
    var show by remember { mutableStateOf(false) }
    val session = requireNotNull(state.session)
    val active = registry.forChat(session)
    val label = when {
        active != null -> "${active.name} · ${active.model}"
        session.providerId != null -> stringResource(R.string.missing_profile)
        else -> stringResource(R.string.offline)
    }
    TextButton(onClick = { show = true }, enabled = !state.busy && !state.switching && !state.loadingPhoto) {
        Text("$label ▾", maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    if (!show) return
    val catalogs by vm.models.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<Profile?>(null) }
    var filter by remember { mutableStateOf("") }
    val row = selected
    fun pick(profile: Profile) { choose(profile); show = false }
    AlertDialog(onDismissRequest = { show = false }, title = { Text(row?.name ?: stringResource(R.string.chat_model)) },
        text = {
            if (row == null) LazyColumn {
                items(registry.profiles.values.filter { it.model.isNotBlank() }) { profile ->
                    val saved = state.choices.find { it.providerId == profile.id }?.modelId ?: profile.model
                    ListItem(headlineContent = { Text(profile.name) }, supportingContent = { Text(saved) },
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
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    val ids = (listOf(row.model) + catalogs[row.provider].orEmpty()).distinct()
                    val matches = ids.filter { it.contains(filter.trim(), ignoreCase = true) }
                    if (row.manual && filter.isNotBlank() && filter.trim() !in matches) item {
                        TextButton(onClick = { pick(row.copy(model = filter.trim())) }) { Text(filter.trim()) }
                    }
                    items(matches) { id ->
                        Text(id, Modifier.fillMaxWidth().clickable { pick(row.copy(model = id)) }.padding(vertical = 14.dp))
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = {
            if (row == null) show = false else { selected = null; filter = "" }
        }) { Text(stringResource(R.string.back)) } })
}
