package ru.bergen.amadeus

import android.os.Bundle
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
            val model: AmadeusViewModel = viewModel()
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
                val nav = rememberNavController()
                NavHost(nav, startDestination = "chat") {
                    composable("chat") {
                        ChatScreen(state.draft, model::editDraft) {
                            nav.navigate("settings") { launchSingleTop = true }
                        }
                    }
                    composable("settings") {
                        SettingsScreen(state.darkMode, model::setDarkMode) { nav.popBackStack() }
                    }
                }
            }
        }
    }
}
