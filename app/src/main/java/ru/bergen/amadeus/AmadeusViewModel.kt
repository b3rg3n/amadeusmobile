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
    val storageError: Boolean = false,
    val turns: List<Turn> = emptyList(),
    val busy: Boolean = false,
    val starting: Boolean = false,
    val loadingPhoto: Boolean = false,
    val photo: Photo? = null,
    val switching: Boolean = false,
    val choices: List<ProviderPreferences> = emptyList(),
    val notice: Int? = null
)

class AmadeusViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = (application as AmadeusApplication).repository
    private val mutableState = MutableStateFlow(AppState())
    val state = mutableState.asStateFlow()
    private val drafts = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    val sessions = repository.dao.sessions(LOCAL_PROJECT_ID)
    private val themes = Channel<Boolean>(Channel.CONFLATED)

    init {
        viewModelScope.launch { persist { mutableState.value = repository.restore() } }
        viewModelScope.launch {
            for (write in drafts) persist(write)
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

    private val connections = ConnectionStore(application)
    private var stream: ChatStream? = null

    fun attach(uri: android.net.Uri?) {
        if (state.value.switching || state.value.loadingPhoto || state.value.busy) return
        mutableState.update { it.copy(photo = null, notice = null, loadingPhoto = uri != null) }
        if (uri == null) return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val photo = getApplication<Application>().contentResolver.readPhoto(uri)
                mutableState.update { it.copy(photo = photo, loadingPhoto = false) }
            } catch (_: Exception) {
                mutableState.update { it.copy(notice = R.string.photo_error, loadingPhoto = false) }
            }
        }
    }

    // Serialize navigation, metadata changes and send behind pending draft writes.
    private fun change(action: suspend WorkspaceDao.(ChatSession) -> String) {
        val before = state.value
        val active = before.session ?: return
        if (before.switching || before.busy || before.loadingPhoto) return
        mutableState.update { it.copy(switching = true) }
        drafts.trySend {
            try {
                val next = repository.open { action(active) }
                mutableState.update { old ->
                    next.copy(darkMode = old.darkMode, storageError = old.storageError || next.storageError,
                        photo = old.photo.takeIf { active.id == next.session?.id })
                }
            } finally {
                mutableState.update { it.copy(switching = false) }
            }
        }
    }

    fun createChat(default: Profile?) = change {
        val chat = ChatSession(title = getApplication<Application>().getString(R.string.chat),
            providerId = default?.id, modelId = default?.model)
        insert(chat)
        chat.id
    }

    fun selectChat(id: String) = change { id }

    fun renameChat(id: String, title: String) = change { active ->
        require(title.isNotBlank())
        update(checkNotNull(session(id)).copy(title = title.trim(), titleSource = "manual"))
        active.id
    }

    fun deleteChat(id: String) = change { active ->
        remove(checkNotNull(session(id)))
        active.id
    }

    fun choose(profile: Profile) = change { active ->
        require(profile.model.isNotBlank())
        save(ProviderPreferences(active.id, profile.id, profile.model, "agent", null))
        update(active.copy(providerId = profile.id, modelId = profile.model))
        active.id
    }

    fun stop() { stream?.stop() }
    override fun onCleared() = stop()

    fun send(profile: Profile) {
        val before = state.value
        val session = before.session ?: return
        if (before.switching || before.busy || before.loadingPhoto || profile.model.isBlank()) return
        if (session.draft.isBlank() && before.photo == null) return
        val prompt = session.draft.ifBlank { getApplication<Application>().getString(R.string.describe_photo) }
        val turn = Turn(sessionId = session.id, position = (before.turns.lastOrNull()?.position ?: -1) + 1,
            providerId = profile.id, modelId = profile.model, prompt = prompt)
        val sent = session.withTurn(turn).copy(draft = "")
        val request = ChatStream()
        stream = request
        mutableState.update { it.copy(busy = true, starting = true, notice = null) }
        viewModelScope.launch {
            try {
                // Place the transaction behind any outstanding draft write.
                val started = kotlinx.coroutines.CompletableDeferred<Boolean>()
                drafts.send {
                    try {
                        repository.dao.begin(turn, sent)
                        started.complete(true)
                    } finally {
                        started.complete(false)
                    }
                }
                if (!started.await()) return@launch
                mutableState.update { it.copy(session = sent,
                    choices = it.choices.filterNot { choice -> choice.providerId == profile.id } +
                        ProviderPreferences(sent.id, profile.id, profile.model, "agent", null),
                    turns = before.turns + turn,
                    photo = null, starting = false) }
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    generate(request, profile, before, turn)
                }
            } finally {
                stream = null
                mutableState.update { it.copy(busy = false, starting = false) }
            }
        }
    }

    private suspend fun generate(request: ChatStream, profile: Profile, before: AppState, initial: Turn) {
        var latest = initial
        fun display() = mutableState.update { it.copy(turns = before.turns + latest) }
        var lastSave = 0L
        var lastDisplay = 0L
        try {
            val token = connections.token(profile)
            latest = request.run(profile, token, initial, before.turns, before.photo) { partial ->
                latest = partial
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastDisplay >= 40) {
                    display()
                    lastDisplay = now
                }
                if (now - lastSave >= 400) {
                    persist { repository.dao.update(partial) }
                    lastSave = now
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = when (e) {
                is Notice -> e.messageId
                is java.net.SocketTimeoutException -> R.string.timeout
                is java.io.EOFException -> R.string.interrupted
                is java.io.IOException -> R.string.network_error
                else -> R.string.request_failed
            }
            latest = latest.copy(status = if (e is java.io.IOException) RunStatus.interrupted else RunStatus.error,
                error = getApplication<Application>().getString(message))
        } finally {
            if (request.stopped) latest = latest.copy(status = RunStatus.cancelled, error = null)
            else if (latest.status == RunStatus.running) latest = latest.copy(status = RunStatus.interrupted)
            display()
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { persist { repository.dao.update(latest) } }
        }
    }

    fun editDraft(text: String) {
        if (state.value.switching || state.value.starting) return
        val session = mutableState.value.session?.copy(draft = text) ?: return
        mutableState.update { it.copy(session = session) }
        drafts.trySend { repository.saveDraft(session.id, session.draft) }
    }

    fun setDarkMode(enabled: Boolean) {
        mutableState.update { it.copy(darkMode = enabled) }
        themes.trySend(enabled)
    }
}
