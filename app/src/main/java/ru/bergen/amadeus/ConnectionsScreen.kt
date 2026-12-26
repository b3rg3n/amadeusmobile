@file:OptIn(ExperimentalMaterial3Api::class)

package ru.bergen.amadeus

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun ConnectionsScreen(vm: ConnectionsViewModel, back: () -> Unit) {
    val registry by vm.registry.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val feedback by vm.notice.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableStateOf<Provider?>(null) }
    val p = selected
    BackHandler(p != null) { selected = null }
    Scaffold(modifier = Modifier.imePadding(), topBar = {
        TopAppBar(title = { Text(p?.label ?: stringResource(R.string.connections)) }, navigationIcon = {
            TextButton(onClick = { if (p == null) back() else selected = null }) { Text(stringResource(R.string.back)) }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            feedback?.takeIf { it.first == p || it.first == null }?.let {
                Text(stringResource(it.second), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.primary)
            }
            if (p == null) LazyColumn {
                items(Provider.entries) { provider ->
                    val row = registry.profiles[provider]
                    ListItem(headlineContent = { Text(provider.label) }, supportingContent = {
                        Text(when {
                            row == null -> stringResource(R.string.not_configured)
                            row == registry.active -> stringResource(R.string.current_model, row.name, row.model)
                            else -> row.model.ifBlank { stringResource(R.string.configured) }
                        })
                    }, modifier = Modifier.clickable(enabled = !busy) { selected = provider })
                }
            } else key(p) { ProfileEditor(p, registry.profiles[p], vm, busy) }
        }
    }
}

@Composable
private fun ProfileEditor(p: Provider, row: Profile?, vm: ConnectionsViewModel, busy: Boolean) {
    val catalogs by vm.models.collectAsStateWithLifecycle()
    val models = catalogs[p].orEmpty()
    var token by remember { mutableStateOf("") }
    var name by remember(row?.name) { mutableStateOf(row?.name.orEmpty()) }
    var base by remember(row?.base) { mutableStateOf(row?.base ?: p.base) }
    var studio by remember(row?.studio) { mutableStateOf(row?.studio == true) }
    var filter by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    val dirty = row == null || token.isNotEmpty() || base != row.base || studio != row.studio || name != row.name
    if (confirm && row != null) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.confirm_remove)) },
        confirmButton = { TextButton(onClick = { confirm = false; token = ""; vm.remove(row) }) {
            Text(stringResource(R.string.remove_connection))
        } }, dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.back)) } })
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            if (p == Provider.Compatible) {
                Row {
                    Checkbox(studio, { studio = it }, enabled = !busy)
                    Text("LM Studio", Modifier.padding(top = 12.dp))
                }
                OutlinedTextField(name, { name = it.take(80) }, Modifier.fillMaxWidth(), enabled = !busy,
                    singleLine = true, label = { Text(stringResource(R.string.profile_name)) })
                OutlinedTextField(base, { base = it }, Modifier.fillMaxWidth(), enabled = !busy,
                    singleLine = true, label = { Text(stringResource(R.string.base_url)) })
                Text(stringResource(R.string.address_hint), style = MaterialTheme.typography.bodySmall)
            } else Text(p.base)
        }
        item {
            OutlinedTextField(token, { token = it }, Modifier.fillMaxWidth(), enabled = !busy,
                singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                label = { Text(stringResource(when {
                    row?.hasKey == true && row.base == base && row.studio == studio -> R.string.replace_key
                    p == Provider.Compatible -> R.string.optional_key
                    else -> R.string.api_key
                })) })
        }
        item {
            Button(onClick = { vm.save(p, name, base, studio, token); token = ""; filter = "" },
                enabled = !busy && dirty, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.save_profile)) }
            if (row != null) TextButton(onClick = { confirm = true }, enabled = !busy) {
                Text(stringResource(R.string.remove_connection), color = MaterialTheme.colorScheme.error)
            }
        }
        if (row != null && !dirty) {
            item {
                HorizontalDivider()
                if (row.model.isNotBlank()) Text(row.model, Modifier.padding(vertical = 8.dp))
                OutlinedButton(onClick = { vm.refresh(row) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(if (p.local.isEmpty()) R.string.check_catalog else R.string.open_local))
                }
            }
            if (models.isNotEmpty() || row.manual) item {
                OutlinedTextField(filter, { filter = it.take(1024) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(if (row.manual) R.string.search_manual else R.string.filter_models)) })
                if (row.manual && filter.isNotBlank()) TextButton(onClick = { vm.activate(row, filter.trim()) }, enabled = !busy) {
                    Text(stringResource(R.string.use_id, filter.trim()))
                }
                Text(stringResource(R.string.pick_model), style = MaterialTheme.typography.bodySmall)
            }
            items(models.filter { it.contains(filter.trim(), ignoreCase = true) }) { id ->
                ListItem(headlineContent = { Text(id) }, modifier = Modifier.clickable(enabled = !busy) { vm.activate(row, id) })
            }
        }
    }
}
