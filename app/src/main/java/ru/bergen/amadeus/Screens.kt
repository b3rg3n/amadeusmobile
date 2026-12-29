@file:OptIn(ExperimentalMaterial3Api::class)

package ru.bergen.amadeus

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.flow.drop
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
import androidx.compose.ui.platform.LocalFocusManager

private const val HISTORY = 0
private const val CHAT = 1
private const val SETTINGS = 2
private const val DETAIL = 3
private const val EDITOR = 4

internal enum class Detail { Account, Connections }

internal fun pageCount(detail: Detail?, editor: Provider?) = when {
    detail == null -> DETAIL
    detail == Detail.Connections && editor != null -> EDITOR + 1
    else -> DETAIL + 1
}

@Composable
internal fun WorkspacePages(session: ChatSession, registry: Registry, connections: ConnectionsViewModel,
    state: AppState, model: AmadeusViewModel) {
    var detail by rememberSaveable { mutableStateOf<Detail?>(null) }
    var editor by rememberSaveable { mutableStateOf<Provider?>(null) }
    val pager = rememberPagerState(initialPage = CHAT) { pageCount(detail, editor) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    fun go(page: Int) {
        scope.launch { pager.animateScrollToPage(page, animationSpec = tween(320)) }
    }
    // Only append a page after the user picks a destination. Drop it after the return swipe.
    LaunchedEffect(detail, editor) {
        if (detail != null) pager.animateScrollToPage(pageCount(detail, editor) - 1, animationSpec = tween(320))
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { page ->
            if (page < EDITOR) editor = null
            if (page < DETAIL) detail = null
        }
    }
    LaunchedEffect(pager, focus) {
        snapshotFlow { pager.isScrollInProgress }.collect { if (it) focus.clearFocus() }
    }
    // Observe navigation state outside the workspace composition.
    val onSidePage = remember(pager) { derivedStateOf { pager.currentPage != CHAT } }
    @Composable fun PageBackHandler() {
        BackHandler(onSidePage.value) {
            if (!state.switching) go(if (pager.currentPage >= DETAIL) pager.currentPage - 1 else CHAT)
        }
    }
    PageBackHandler()
    // Keep all three pages composed even at either edge; avoid rebuilding the far page
    // on the first frame of the return swipe.
    val sideState = androidx.compose.runtime.remember(session.id, state.darkMode, state.busy,
        state.switching, state.loadingPhoto, state.photo) {
        AppState(session = session.copy(draft = ""), darkMode = state.darkMode, busy = state.busy,
            switching = state.switching, loadingPhoto = state.loadingPhoto, photo = state.photo)
    }
    HorizontalPager(state = pager, userScrollEnabled = !state.switching, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 2) { page ->
        when (page) {
            HISTORY -> PanelPage(stringResource(R.string.history)) {
                ChatHistory(sideState, model, registry.active) { go(CHAT) }
            }
            CHAT -> ChatScreen(session, registry, connections, { detail = Detail.Connections }, state, model,
                openHistory = { go(HISTORY) }, openSettings = { go(SETTINGS) })
            SETTINGS -> SettingsScreen(sideState, model, registry.profiles.values,
                { detail = Detail.Connections }, { detail = Detail.Account }, pager.settledPage == SETTINGS)
            DETAIL -> when (detail) {
                Detail.Account -> AccountScreen(model, connections)
                Detail.Connections -> ConnectionsScreen(connections, null) { editor = it }
                null -> Unit
            }
            EDITOR -> editor?.let { ConnectionsScreen(connections, it) {} }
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
fun SettingsScreen(state: AppState, model: AmadeusViewModel, profiles: Collection<Profile>, openConnections: () -> Unit, account: () -> Unit, visible: Boolean) {
    val darkMode = state.darkMode
    PanelPage(stringResource(R.string.settings)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            Row(
                Modifier.fillMaxWidth().toggleable(darkMode, role = Role.Switch, onValueChange = model::setDarkMode)
                    .padding(16.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.dark_mode), Modifier.weight(1f))
                Switch(checked = darkMode, onCheckedChange = null)
            }
            profiles.forEach { active ->
                androidx.compose.runtime.key(active, model) { BalanceRow(model, active, visible) }
            }
            AppearanceSettings()
            OutlinedButton(onClick = account, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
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
