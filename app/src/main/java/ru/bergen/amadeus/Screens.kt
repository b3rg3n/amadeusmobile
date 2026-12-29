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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.platform.LocalFocusManager

private const val HISTORY = 0
private const val CHAT = 1
private const val SETTINGS = 2

@Composable
internal fun WorkspacePages(session: ChatSession, registry: Registry, connections: ConnectionsViewModel,
    state: AppState, model: AmadeusViewModel, configure: () -> Unit, account: () -> Unit) {
    val pager = rememberPagerState(initialPage = CHAT) { 3 }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    fun go(page: Int) {
        scope.launch { pager.animateScrollToPage(page, animationSpec = tween(320)) }
    }
    LaunchedEffect(pager, focus) {
        snapshotFlow { pager.isScrollInProgress }.collect { if (it) focus.clearFocus() }
    }
    // Observe navigation state outside the workspace composition.
    val onSidePage = remember(pager) { derivedStateOf { pager.currentPage != CHAT } }
    @Composable fun PageBackHandler() {
        BackHandler(onSidePage.value) { go(CHAT) }
    }
    PageBackHandler()
    ToolPermission(model)
    // Keep all three pages composed even at either edge; avoid rebuilding the far page
    // on the first frame of the return swipe.
    val sideState = androidx.compose.runtime.remember(session.id, state.darkMode, state.busy,
        state.switching, state.loadingPhoto, state.photo) {
        AppState(session = session.copy(draft = ""), darkMode = state.darkMode, busy = state.busy,
            switching = state.switching, loadingPhoto = state.loadingPhoto, photo = state.photo)
    }
    HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 2) { page ->
        when (page) {
            HISTORY -> Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().systemBarsPadding().displayCutoutPadding().padding(16.dp)) {
                    Text(stringResource(R.string.history), style = MaterialTheme.typography.headlineSmall)
                    ChatHistory(sideState, model, registry.active) { go(CHAT) }
                }
            }
            CHAT -> ChatScreen(session, registry, connections, configure, state, model,
                openHistory = { go(HISTORY) }, openSettings = { go(SETTINGS) })
            SETTINGS -> SettingsScreen(sideState, model, registry.forChat(session), configure, account, pager.settledPage == SETTINGS)
        }
    }
}

@Composable
fun ChatScreen(session: ChatSession, registry: Registry, connections: ConnectionsViewModel, configure: () -> Unit, state: AppState, model: AmadeusViewModel, openHistory: () -> Unit, openSettings: () -> Unit) {
    Scaffold(
        modifier = Modifier.chatBackdrop(),
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                HeaderIcon(stringResource(R.string.history), true, openHistory)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    androidx.compose.runtime.key(session.id) {
                        ChatModel(state, registry, connections, model, model::choose, configure)
                    }
                }
                HeaderIcon(stringResource(R.string.settings), false, openSettings)
            }
        }
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding()
            .padding(horizontal = 12.dp, vertical = 4.dp)) {
            androidx.compose.runtime.key(session.id) {
                Conversation(state, registry.forChat(session), model)
            }
        }
    }
}

@Composable
fun SettingsScreen(state: AppState, model: AmadeusViewModel, active: Profile?, openConnections: () -> Unit, account: () -> Unit, visible: Boolean) {
    val darkMode = state.darkMode
    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(R.string.settings)) })
    }) { insets ->
        Column(Modifier.padding(insets).consumeWindowInsets(insets)
            .then(if (visible) Modifier.imePadding() else Modifier).verticalScroll(rememberScrollState())) {
            Row(
                Modifier.fillMaxWidth().toggleable(darkMode, role = Role.Switch, onValueChange = model::setDarkMode)
                    .padding(16.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.dark_mode), Modifier.weight(1f))
                Switch(checked = darkMode, onCheckedChange = null)
            }
            Row(Modifier.padding(horizontal = 12.dp)) {
                ToolsButton(model, state)
                if (active != null && active.provider in supported) Money(model, active, state)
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
            UpdateSettings(visible)
        }
    }
}
