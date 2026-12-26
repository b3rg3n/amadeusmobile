package ru.bergen.amadeus

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class AppState(val draft: String = "", val darkMode: Boolean = true)

class AmadeusViewModel : ViewModel() {
    private val mutableState = MutableStateFlow(AppState())
    val state = mutableState.asStateFlow()

    fun editDraft(text: String) = mutableState.update { it.copy(draft = text) }
    fun setDarkMode(enabled: Boolean) = mutableState.update { it.copy(darkMode = enabled) }
}
