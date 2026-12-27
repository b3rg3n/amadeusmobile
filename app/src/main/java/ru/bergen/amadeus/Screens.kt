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
fun ChatScreen(session: ChatSession, registry: Registry, connections: ConnectionsViewModel, configure: () -> Unit, state: AppState, model: AmadeusViewModel, openSettings: () -> Unit) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            ModalDrawerSheet(drawerState = drawer) {
                Column(Modifier.fillMaxSize().padding(16.dp)) {
                    Text(stringResource(R.string.history), style = MaterialTheme.typography.headlineSmall)
                    ChatHistory(state, model, registry.active) { scope.launch { drawer.close() } }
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
            modifier = Modifier.imePadding().chatBackdrop(),
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            topBar = {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    HeaderIcon(stringResource(R.string.history), true) { scope.launch { drawer.open() } }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(session.title, maxLines = 1, style = MaterialTheme.typography.titleMedium,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        androidx.compose.runtime.key(session.id) {
                            ChatModel(state, registry, connections, model, model::choose, configure)
                        }
                    }
                    HeaderIcon(stringResource(R.string.settings), false, openSettings)
                }
            }
        ) { insets ->
            Column(Modifier.fillMaxSize().padding(insets).padding(horizontal = 12.dp, vertical = 4.dp)) {
                androidx.compose.runtime.key(session.id) {
                    Conversation(state, registry.forChat(session), model)
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(darkMode: Boolean, setDarkMode: (Boolean) -> Unit, openConnections: () -> Unit, account: () -> Unit, back: () -> Unit) {
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.settings)) },
            navigationIcon = { TextButton(onClick = back) { Text(stringResource(R.string.back)) } }
        )
    }) { insets ->
        Column(Modifier.padding(insets).imePadding().verticalScroll(rememberScrollState())) {
            Row(
                Modifier.fillMaxWidth().toggleable(darkMode, role = Role.Switch, onValueChange = setDarkMode)
                    .padding(16.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.dark_mode), Modifier.weight(1f))
                Switch(checked = darkMode, onCheckedChange = null)
            }
            AppearanceSettings()
            Button(onClick = account, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Text("Аккаунт и синхронизация")
            }
            OutlinedButton(onClick = openConnections, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Text(stringResource(R.string.connections))
            }
            Text(stringResource(R.string.session_note), Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.bodySmall)
        }
    }
}
