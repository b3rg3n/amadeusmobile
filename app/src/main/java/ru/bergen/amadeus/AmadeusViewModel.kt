package ru.bergen.amadeus

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class AmadeusApplication : Application() {
    internal val repository by lazy { LocalRepository(this) }
}

data class AppState(
    val session: ChatSession? = null,
    val darkMode: Boolean = true,
    val storageError: Boolean = false
)

class AmadeusViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = (application as AmadeusApplication).repository
    private val mutableState = MutableStateFlow(AppState())
    val state = mutableState.asStateFlow()
    private val drafts = Channel<ChatSession>(Channel.CONFLATED)
    private val themes = Channel<Boolean>(Channel.CONFLATED)

    init {
        viewModelScope.launch { persist { mutableState.value = repository.restore() } }
        viewModelScope.launch {
            for (session in drafts) persist { repository.saveDraft(session.id, session.draft) }
        }
        viewModelScope.launch {
            for (enabled in themes) persist { repository.saveTheme(enabled) }
        }
    }

    private suspend fun persist(operation: suspend () -> Unit) {
        try {
            operation()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            mutableState.update { it.copy(storageError = true) }
        }
    }

    fun editDraft(text: String) {
        val session = mutableState.value.session?.copy(draft = text) ?: return
        mutableState.update { it.copy(session = session) }
        drafts.trySend(session)
    }

    fun setDarkMode(enabled: Boolean) {
        mutableState.update { it.copy(darkMode = enabled) }
        themes.trySend(enabled)
    }
}
