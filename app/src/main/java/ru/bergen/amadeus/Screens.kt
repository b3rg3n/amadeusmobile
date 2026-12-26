@file:OptIn(ExperimentalMaterial3Api::class)

package ru.bergen.amadeus

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun ChatScreen(session: ChatSession, active: Profile?, state: AppState, model: AmadeusViewModel, openSettings: () -> Unit) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            ModalDrawerSheet(drawerState = drawer) {
                Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.history), style = MaterialTheme.typography.headlineSmall)
                    if (session.draft.isBlank() && state.turns.isEmpty()) {
                        Text(stringResource(R.string.empty_history), Modifier.padding(vertical = 24.dp))
                    } else {
                        NavigationDrawerItem(
                            modifier = Modifier.padding(vertical = 12.dp),
                            selected = true,
                            onClick = { scope.launch { drawer.close() } },
                            label = {
                                Column {
                                    Text(stringResource(if (session.draft.isBlank()) R.string.chat else R.string.draft), color = MaterialTheme.colorScheme.primary)
                                    Text(session.draft.trimStart().ifBlank { state.turns.firstOrNull()?.prompt.orEmpty() }, maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                }
                            }
                        )
                    }
                    HorizontalDivider()
                    TextButton(onClick = { scope.launch { drawer.close() } }) {
                        Text(stringResource(R.string.return_chat))
                    }
                    TextButton(onClick = { scope.launch { drawer.close(); openSettings() } }) {
                        Text(stringResource(R.string.settings))
                    }
                }
            }
        }
    ) {
        Scaffold(
            modifier = Modifier.imePadding(),
            topBar = {
                TopAppBar(
                    title = { Text(session.title, maxLines = 1) },
                    navigationIcon = {
                        TextButton(onClick = { scope.launch { drawer.open() } }) {
                            Text(stringResource(R.string.history))
                        }
                    }
                )
            }
        ) { insets ->
            Column(Modifier.fillMaxSize().padding(insets).padding(16.dp)) {
                Conversation(state, active, model)
            }
        }
    }
}

@Composable
fun SettingsScreen(darkMode: Boolean, setDarkMode: (Boolean) -> Unit, openConnections: () -> Unit, back: () -> Unit) {
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.settings)) },
            navigationIcon = { TextButton(onClick = back) { Text(stringResource(R.string.back)) } }
        )
    }) { insets ->
        Column(Modifier.padding(insets).verticalScroll(rememberScrollState())) {
            Row(
                Modifier.fillMaxWidth().toggleable(darkMode, role = Role.Switch, onValueChange = setDarkMode)
                    .padding(16.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.dark_mode), Modifier.weight(1f))
                Switch(checked = darkMode, onCheckedChange = null)
            }
            OutlinedButton(onClick = openConnections, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Text(stringResource(R.string.connections))
            }
            Text(stringResource(R.string.session_note), Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.bodySmall)
        }
    }
}
