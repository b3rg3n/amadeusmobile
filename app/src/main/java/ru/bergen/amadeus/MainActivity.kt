package ru.bergen.amadeus

import android.os.Bundle
import androidx.compose.foundation.layout.*
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val epoch by (application as AmadeusApplication).epoch.collectAsStateWithLifecycle()
            key(epoch) { WorkspaceUI(epoch) }
        }
    }

    @Composable
    private fun WorkspaceUI(epoch: Int) {
        val model: AmadeusViewModel = viewModel(key = "chat:$epoch")
        androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_START) {
            model.onForeground()
        }
        val state by model.state.collectAsStateWithLifecycle()
        LaunchedEffect(state.darkMode) {
            val bars = SystemBarStyle.auto(0, 0) { state.darkMode }
            enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        }
        val colors = if (state.darkMode) darkColorScheme(
            background = Color(0xFF101116), surface = Color(0xFF17181F),
            primary = Color(0xFFB9ABFF)
        ) else lightColorScheme(primary = Color(0xFF5942A8))

        MaterialTheme(colorScheme = colors) {
            val session = state.session
            if (session == null) {
                Surface(modifier = androidx.compose.ui.Modifier.fillMaxSize()) {
                    Box(contentAlignment = androidx.compose.ui.Alignment.Center) {
                        if (state.storageError) Text(getString(R.string.storage_error))
                        else CircularProgressIndicator()
                    }
                }
                return@MaterialTheme
            }
            if (state.storageError) {
                LaunchedEffect(Unit) {
                    android.widget.Toast.makeText(this@MainActivity, R.string.storage_error, android.widget.Toast.LENGTH_LONG).show()
                }
            }
            val nav = rememberNavController()
            val connections: ConnectionsViewModel = viewModel(key = "connections:$epoch")
            val registry by connections.registry.collectAsStateWithLifecycle()
            NavHost(nav, startDestination = "chat") {
                composable("connections") {
                    ConnectionsScreen(connections) { nav.popBackStack() }
                }
                composable("chat") {
                    ChatScreen(session, registry, connections, {
                        nav.navigate("connections") { launchSingleTop = true }
                    }, state, model) {
                        nav.navigate("settings") { launchSingleTop = true }
                    }
                }
                composable("account") {
                    AccountScreen(model, connections) { nav.popBackStack() }
                }
                composable("settings") {
                    SettingsScreen(state.darkMode, model::setDarkMode, {
                        nav.navigate("connections") { launchSingleTop = true }
                    }, { nav.navigate("account") }) { nav.popBackStack() }
                }
            }
        }
    }
}
