package ru.bergen.amadeus

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class AmadeusApplication : Application() {
    val epoch = MutableStateFlow(0)
    internal val api by lazy { CloudApi(this) }
    private val repos = mutableMapOf<String, LocalRepository>()
    internal val repository get() = repos.getOrPut(api.owner) { LocalRepository(this, api.owner) }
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
    val syncing: Boolean = false,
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

    internal val api = (application as AmadeusApplication).api
    internal val cloud = MutableStateFlow(CloudState(api.email))
    internal val owner = api.owner
    private val preferences = ModelPreferences(api)
    internal val modelDirectory = preferences.state
    internal fun refreshModels() = account { preferences.refresh() }
    internal fun saveModels(row: ModelPrefs, favorites: List<String>, background: String?) = account {
        preferences.save(row, favorites, background)
    }
    private val settings = MemorySettings(application, owner)
    private val memoryState = MutableStateFlow(settings.read())
    internal val memory = memoryState.asStateFlow()

    internal fun configureMemory(enabled: Boolean = memory.value.enabled,
                                 prompt: Boolean = memory.value.usePrompt,
                                 excluded: Set<String> = memory.value.excluded) {
        if (owner.isEmpty() || owner != api.owner || state.value.switching || state.value.busy) return
        if (!enabled) resetSuggestions() else excluded.forEach(::dismissProposal)
        memoryState.value = settings.save(memory.value, enabled, prompt, excluded)
    }

    internal val profileName = MutableStateFlow("")
    internal val avatar = MutableStateFlow<android.graphics.Bitmap?>(null)

    private fun loadMemory(): String {
        memoryState.value = try {
            settings.load(api, { profileName.value = it }) { avatar.value = it }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { settings.read(status = when (e) {
            is CloudFailure -> e.reason
            is java.io.IOException -> "Нет связи с API"
            else -> "Ошибка профиля"
        }) }
        return "Профиль: ${memory.value.status}"
    }

    internal fun refreshMemory() = account { loadMemory() }

    internal fun saveFact(edit: FactEdit, key: String, value: String) = account {
        edit.error.value = null
        try {
            memoryState.value = settings.applyEdit(this, edit, key, value)
            edit.saved.value = true
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
                if (edit.clear) resetSuggestions()
                else proposals.value.values.filter { it.edit === edit }.forEach { dismissProposal(it.chat) }
            }
            "Общая память обновлена"
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            edit.error.value = when (e) {
                is CloudFailure -> e.reason
                is java.io.IOException -> "Нет подтверждения от API. Обновите память перед повтором."
                else -> "Не удалось сохранить факт. Проверьте данные профиля."
            }
            throw e
        }
    }

    private val syncSettings = application.getSharedPreferences("sync-$owner", 0)
    private val automatic = MutableStateFlow(owner.isNotEmpty() && syncSettings.getBoolean("automatic", false))
    internal val autoSync = automatic.asStateFlow()
    private val requests = Channel<Unit>(Channel.CONFLATED)
    private var firstStart = true
    private var retry: kotlinx.coroutines.Job? = null
    private var failures = 0

    internal fun setAutoSync(enabled: Boolean) {
        if (owner.isEmpty() || owner != api.owner || state.value.switching) return
        syncSettings.edit().putBoolean("automatic", enabled).apply()
        automatic.value = enabled
        retry?.cancel()
        failures = 0
        requestSync()
    }

    internal fun onForeground() {
        if (firstStart) firstStart = false else requestSync()
    }

    private fun requestSync() {
        if (automatic.value && owner == api.owner) requests.trySend(Unit)
    }

    private fun scheduleRetry() {
        val seconds = listOf(10L, 30L, 120L).getOrNull(failures) ?: return
        failures++
        retry = viewModelScope.launch {
            kotlinx.coroutines.delay(seconds * 1000)
            requestSync()
        }
    }

    init {
        viewModelScope.launch {
            persist { mutableState.value = repository.restore() }
            if (owner.isNotEmpty()) {
                val login = (application as AmadeusApplication).epoch.value > 0
                account(automatic.value) {
                    val profile = loadMemory()
                    preferences.refresh()
                    if (login || automatic.value) {
                        ChatSync(application, this, repository).sync(pullOnly = !automatic.value)
                    } else profile
                }
            }
        }
        viewModelScope.launch {
            for (request in requests) {
                kotlinx.coroutines.delay(500)
                state.first { it.session != null && !it.busy && !it.switching && !it.loadingPhoto && it.photo == null }
                requests.tryReceive() // Coalesce triggers accumulated during generation or navigation.
                if (!automatic.value || owner != api.owner) continue
                retry?.cancel()
                account(true) {
                    ChatSync(getApplication<Application>(), this, repository).sync().also { preferences.refresh() }
                }
            }
        }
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

    private val connections = ConnectionStore(application, (application as AmadeusApplication).api.owner)
    internal val tools = MutableStateFlow(false)
    internal val agent by lazy { Agent(getApplication<Application>(), owner, api) }
    private var stream: ChatStream? = null

    internal val files by lazy { Attachments(getApplication<Application>(), owner) }

    fun detach(index: Int) {
        if (state.value.busy || state.value.loadingPhoto) return
        mutableState.update { s -> s.copy(photo = s.photo?.parts?.filterIndexed { i, _ -> i != index }?.takeIf { it.isNotEmpty() }?.let(::Photo)) }
    }

    fun attach(uri: android.net.Uri, chat: String? = state.value.session?.id, capture: java.io.File? = null) {
        // Returning from the camera or picker can start a foreground sync first.
        viewModelScope.launch {
            val current = state.first { !it.syncing }
            if (chat == null || current.session?.id != chat || current.switching || current.loadingPhoto || current.busy) {
                mutableState.update { it.copy(notice = R.string.photo_error) }
                return@launch
            }
            mutableState.update { it.copy(notice = null, loadingPhoto = true) }
            try {
                val parts = state.value.photo?.parts.orEmpty()
                require(parts.size < 6)
                val photo = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    Photo(parts + getApplication<Application>().contentResolver.readPart(uri))
                }
                require(photo.parts.sumOf { it.bytes.size } <= FILE_LIMIT)
                mutableState.update { it.copy(photo = photo, loadingPhoto = false) }
            } catch (_: Exception) {
                mutableState.update { it.copy(notice = R.string.photo_error, loadingPhoto = false) }
            }
        }.invokeOnCompletion { capture?.delete() }
    }

    // Serialize navigation, metadata changes and send behind pending draft writes.
    private fun change(action: suspend WorkspaceDao.(ChatSession) -> String) {
        val before = state.value
        val active = before.session ?: return
        if (before.switching || before.busy || before.loadingPhoto) return
        tools.value = false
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

    internal fun account(backgroundSync: Boolean = false, action: suspend CloudApi.(ConnectionStore) -> String) {
        val before = state.value
        val active = before.session ?: return
        if (before.busy || before.loadingPhoto || before.switching || before.photo != null || owner != api.owner) return
        mutableState.update { it.copy(switching = true, syncing = backgroundSync) }
        cloud.update { it.copy(message = if (backgroundSync) "Синхронизация…" else "Подключение…") }
        drafts.trySend {
            try {
                val message = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    api.action(connections)
                }
                if (backgroundSync) failures = 0
                if (api.owner != owner) {
                    retry?.cancel()
                    automatic.value = false
                }
                cloud.update { it.copy(email = api.email, message = message) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val message = when (e) {
                    is CloudFailure -> e.reason
                    is java.io.IOException -> "Нет связи с API. Повторите позже."
                    else -> "Не удалось обработать данные. Проверьте подключение и версию API."
                }
                if (backgroundSync && e is java.io.IOException) scheduleRetry()
                cloud.update { it.copy(message = message) }
            } finally {
                if (api.owner == owner) {
                    try {
                        val next = repository.open { active.id }
                        mutableState.update { old ->
                            // Draft writes made during network IO are queued behind this operation.
                            val session = next.session?.let { restored ->
                                if (backgroundSync && restored.id == old.session?.id)
                                    restored.copy(draft = old.session.draft) else restored
                            }
                            next.copy(session = session, darkMode = old.darkMode,
                                storageError = old.storageError || next.storageError)
                        }
                    } finally { mutableState.update { it.copy(switching = false, syncing = false) } }
                } else {
                    profileName.value = ""
                    avatar.value = null
                    memoryState.value = AccountMemory()
                    (getApplication<Application>() as AmadeusApplication).epoch.update { it + 1 }
                }
            }
        }
    }

    internal val mediaSync = MutableStateFlow(syncSettings.getBoolean("media", false))
    internal fun setMedia(enabled: Boolean) {
        syncSettings.edit().putBoolean("media", enabled).apply()
        mediaSync.value = enabled
    }

    internal fun syncChats() = account {
        preferences.refresh()
        loadMemory()
        ChatSync(getApplication<Application>(), this, repository).sync()
    }

    internal fun listKeys() = account {
        val rows = keys()
        cloud.update { it.copy(keys = rows) }
        "Подключений в облаке: ${rows.size}"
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
        requestSync()
        active.id
    }

    fun deleteChat(id: String) = change { active ->
        val target = checkNotNull(session(id))
        if (owner.isNotEmpty()) getApplication<Application>().getSharedPreferences("sync-$owner", 0)
            .edit().putBoolean("hidden:${target.syncKey ?: id}", true).apply()
        val runs = history(id)
        remove(target)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runs.forEach { files.forget(it.runId) } }
        viewModelScope.launch { dismissProposal(id) }
        active.id
    }

    fun choose(profile: Profile) = change { active ->
        require(profile.model.isNotBlank())
        save(ProviderPreferences(active.id, profile.id, profile.model, "agent", null))
        update(active.copy(providerId = profile.id, modelId = profile.model))
        active.id
    }

    fun stop() { stream?.stop() }
    private val smart = MutableStateFlow(owner.isNotEmpty() && syncSettings.getBoolean("suggestFacts", false))
    internal val smartMemory = smart.asStateFlow()
    internal class Proposal(val chat: String, val edit: FactEdit? = null, val failed: Boolean = false)
    private val proposals = MutableStateFlow<Map<String, Proposal>>(emptyMap())
    internal val suggestions = proposals.asStateFlow()
    private val analyses = mutableMapOf<String, FactAnalysis>()

    internal fun dismissProposal(id: String) {
        analyses.remove(id)?.cancel()
        proposals.update { it - id }
    }

    private fun resetSuggestions() {
        analyses.values.forEach { it.cancel() }
        analyses.clear()
        proposals.value = emptyMap()
    }

    internal fun setSmartMemory(enabled: Boolean) {
        if (owner.isEmpty() || api.owner != owner || state.value.busy || state.value.switching) return
        syncSettings.edit().putBoolean("suggestFacts", enabled).apply()
        smart.value = enabled
        if (!enabled) resetSuggestions()
    }

    private fun analyze(id: String, request: FactAnalysis) {
        if (owner != api.owner || !smart.value || id in proposals.value) return
        analyses[id] = request
        proposals.update { it + (id to Proposal(id)) }
        viewModelScope.launch {
            val result = try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { request.execute() }
                    ?.let { Proposal(id, it) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { Proposal(id, failed = true) }
            if (analyses[id] !== request) return@launch
            analyses.remove(id)
            proposals.update { if (result == null || owner != api.owner) it - id else it + (id to result) }
        }
    }

    override fun onCleared() {
        stop()
        resetSuggestions()
    }

    internal val receipts by lazy { Receipts(getApplication<Application>(), owner) }

    internal fun branch(source: Turn, text: String, include: Boolean, repeat: Profile?) {
        val before = state.value
        val active = before.session ?: return
        if (before.switching || before.busy || before.loadingPhoto || before.photo != null || owner != api.owner) return
        val index = before.turns.indexOf(source)
        if (index < 0 || source.sessionId != active.id) return
        val fork = ChatSession(title = ("Ветка · " + active.title).take(119).trimEnd { it.isHighSurrogate() },
            titleSource = "preview", draft = text, providerId = active.providerId, modelId = active.modelId)
        if (active.id in memory.value.excluded) configureMemory(excluded = memory.value.excluded + fork.id)
        tools.value = false
        mutableState.update { it.copy(switching = true) }
        drafts.trySend {
            try {
                val pack = if (!include) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val items = files.list(source.runId)
                    require(items.size in 1..6 && items.sumOf { it.getLong("size") } <= FILE_LIMIT)
                    Photo(items.map { Part(it.getString("name"), it.getString("contentType"), files.load(it, api)) })
                }
                val next = repository.open {
                    insert(fork)
                    before.choices.forEach { save(it.copy(sessionId = fork.id)) }
                    before.turns.take(index).forEach { old ->
                        insert(old.copy(runId = java.util.UUID.randomUUID().toString(), sessionId = fork.id,
                            prompt = old.prompt.ifBlank { "[Вложение в исходном чате]" }, inputTokens = null, outputTokens = null))
                    }
                    fork.id
                }
                mutableState.value = next.copy(photo = pack, darkMode = before.darkMode, storageError = next.storageError || before.storageError)
                if (repeat != null) send(repeat)
            } finally { mutableState.update { it.copy(switching = false) } }
        }
    }

    fun send(profile: Profile) {
        val before = state.value
        val session = before.session ?: return
        if (before.switching || before.busy || before.loadingPhoto || profile.model.isBlank()) return
        if (session.draft.isBlank() && before.photo == null) return
        val prompt = session.draft.ifBlank { getApplication<Application>().getString(R.string.describe_photo) }
        val turn = Turn(sessionId = session.id, position = (before.turns.lastOrNull()?.position ?: -1) + 1,
            providerId = profile.id, modelId = profile.model, prompt = prompt)
        val sent = session.withTurn(turn).copy(draft = "")
        if (proposals.value[session.id]?.failed == true) dismissProposal(session.id)
        val mode = replyMode(profile.provider, owner.isNotEmpty(), tools.value, prompt)
        val request = ChatStream(receipts, agent, mode)
        tools.value = false
        stream = request
        mutableState.update { it.copy(busy = true, starting = true, notice = null) }
        viewModelScope.launch {
            try {
                // Place the transaction behind any outstanding draft write.
                val started = kotlinx.coroutines.CompletableDeferred<Boolean>()
                drafts.send {
                    try {
                        before.photo?.let { pack -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { files.save(turn.runId, pack) } }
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
                val analysis = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    generate(request, profile, before, turn)
                }
                if (analysis != null && !request.stopped) analyze(session.id, analysis)
                requestSync()
            } finally {
                stream = null
                mutableState.update { it.copy(busy = false, starting = false) }
            }
        }
    }

    private suspend fun generate(request: ChatStream, profile: Profile, before: AppState, initial: Turn): FactAnalysis? {
        var analysis: FactAnalysis? = null
        var latest = initial
        fun display() = mutableState.update { it.copy(turns = before.turns + latest) }
        var lastSave = 0L
        var lastDisplay = 0L
        try {
            val token = connections.token(profile)
            check(owner == api.owner)
            val context = memory.value.forChat(initial.sessionId)
            latest = request.run(profile, token, initial, before.turns, before.photo, context) { partial ->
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
            val snapshot = memory.value
            val message = before.session?.draft.orEmpty()
            val id = initial.sessionId
            if (latest.status == RunStatus.done && smart.value && snapshot.enabled &&
                snapshot.status == "Загружено" && id !in snapshot.excluded && id !in proposals.value &&
                message.isNotBlank() && message.length <= 4096) {
                analysis = try {
                    val directory = modelDirectory.value
                    val service = profile.modelService()
                    if (service.isNotEmpty() && (!directory.loaded || directory.rows.count { it.service == service } > 1)) null
                    else {
                        val bg = directory.find(service)?.background
                        FactAnalysis(if (bg == null) profile else profile.copy(model = bg), token, message, snapshot.facts, receipts, initial.runId)
                    }
                }
                catch (_: Exception) { null } // Optional analysis must not invalidate a completed turn.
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
        return analysis
    }

    fun editDraft(text: String) {
        if ((state.value.switching && !state.value.syncing) || state.value.starting) return
        val session = mutableState.value.session?.copy(draft = text) ?: return
        mutableState.update { it.copy(session = session) }
        drafts.trySend { repository.saveDraft(session.id, session.draft) }
    }

    fun setDarkMode(enabled: Boolean) {
        mutableState.update { it.copy(darkMode = enabled) }
        themes.trySend(enabled)
    }
}
