package ru.bergen.amadeus

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException
import java.net.SocketTimeoutException

class ConnectionsViewModel(app: Application) : AndroidViewModel(app) {
    private val store = ConnectionStore(app, (app as AmadeusApplication).api.owner)
    private val current = MutableStateFlow(Registry())
    val registry = current.asStateFlow()
    private val pending = MutableStateFlow(false)
    val busy = pending.asStateFlow()
    private val catalogs = MutableStateFlow<Map<Provider, List<String>>>(emptyMap())
    val models = catalogs.asStateFlow()
    private val feedback = MutableStateFlow<Pair<Provider?, Int>?>(null)
    val notice = feedback.asStateFlow()

    init { perform(null) { current.value = store.load(); null } }

    private fun perform(p: Provider?, action: suspend () -> Int?) {
        if (!pending.compareAndSet(false, true)) return
        feedback.value = null
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    try { action() }
                    catch (e: CancellationException) { throw e }
                    catch (e: Notice) { e.messageId }
                    catch (_: Exception) { R.string.storage_error }
                }
                feedback.value = result?.let { p to it }
            } finally { pending.value = false }
        }
    }

    internal fun reload() = perform(null) {
        catalogs.value = emptyMap()
        current.value = store.load()
        null
    }

    fun save(p: Provider, name: String, base: String, studio: Boolean, token: String) = perform(p) {
        store.save(p, current.value.profiles[p], name, base, studio, token.trim())
        catalogs.value -= p
        current.value = store.load()
        R.string.profile_saved
    }

    fun remove(profile: Profile) = perform(profile.provider) {
        store.remove(profile)
        catalogs.value -= profile.provider
        current.value = store.load()
        R.string.profile_removed
    }

    fun refresh(profile: Profile) = perform(profile.provider) {
        val p = profile.provider
        catalogs.value -= p
        val token = store.token(profile)
        val list = try { profile.catalog(token) }
        catch (_: SocketTimeoutException) { throw Notice(R.string.timeout) }
        catch (_: IOException) { throw Notice(R.string.network_error) }
        catch (_: JSONException) { throw Notice(R.string.catalog_error) }
        catalogs.value += p to list
        when {
            p.local.isNotEmpty() -> R.string.local_catalog
            list.isEmpty() -> R.string.no_models
            else -> R.string.catalog_ready
        }
    }

    fun activate(profile: Profile, model: String) = perform(profile.provider) {
        require(model.isNotBlank() && model.length <= 1024)
        require(profile.manual || model in catalogs.value[profile.provider].orEmpty())
        store.activate(profile, model)
        current.value = store.load()
        R.string.activated
    }
}
