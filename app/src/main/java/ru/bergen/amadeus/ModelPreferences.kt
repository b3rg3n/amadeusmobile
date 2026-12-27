package ru.bergen.amadeus

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

internal fun Profile.modelService(): String = when {
    studio -> ""
    provider != Provider.Compatible -> provider.slot
    else -> "openai:" + MessageDigest.getInstance("SHA-256").digest(base.toByteArray())
        .joinToString("") { "%02x".format(it) }
}

internal data class ModelPrefs(val id: String, val service: String, val version: String?,
                               val favorites: List<String>, val background: String?)

internal data class ModelDirectory(val rows: List<ModelPrefs> = emptyList(), val notice: String = "", val loaded: Boolean = false) {
    fun find(service: String) = rows.singleOrNull { it.service == service }
}

private fun validModel(id: String) = id.isNotBlank() && id.length <= 1024 && id == id.trim()

// Access CloudApi only from the workspace account queue. Never bind ambiguous cloud rows.
internal class ModelPreferences(private val api: CloudApi) {
    private val current = MutableStateFlow(ModelDirectory())
    val state = current.asStateFlow()

    fun refresh(): String {
        current.value = try {
            val rows = api.pages("/providers").mapNotNull { row ->
                if (row.isNull("service")) return@mapNotNull null
                val service = row.getString("service")
                if (service.isBlank()) return@mapNotNull null
                val ids = if (row.isNull("favorites")) emptyList() else row.getJSONArray("favorites").let { a ->
                    List(a.length()) { a.get(it) as String }
                }
                val bg = if (row.isNull("backgroundModel")) null else row.getString("backgroundModel")
                require(ids.size <= 500 && ids.distinct().size == ids.size && ids.all(::validModel))
                require(bg == null || validModel(bg))
                ModelPrefs(row.uuid("id"), service, if (row.isNull("preferencesVersion")) null else row.uuid("preferencesVersion"), ids, bg)
            }
            ModelDirectory(rows, loaded = true)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { ModelDirectory(notice = "Не удалось загрузить настройки моделей") }
        return current.value.notice.ifEmpty { "Настройки моделей обновлены" }
    }

    fun save(shown: ModelPrefs, favorites: List<String>, background: String?): String {
        if (current.value.find(shown.service) != shown) return warn("Список изменился. Проверьте выбор")
        if (favorites.size > 500) return warn("Максимум 500 избранных моделей")
        if (!favorites.all(::validModel) || background?.let { !validModel(it) } == true)
            return warn("Некорректное имя модели")
        val body = JSONObject().put("service", shown.service).put("favorites", JSONArray(favorites))
            .put("backgroundModel", background ?: JSONObject.NULL).put("preferencesVersion", shown.version ?: JSONObject.NULL)
        val failure = try {
            api.call("/providers/${shown.id}/preferences", "PUT", body)
            null
        } catch (e: CancellationException) { throw e }
        catch (e: CloudFailure) { e.reason }
        catch (_: Exception) { "Сохранение не подтверждено" }
        refresh()
        val actual = current.value.find(shown.service)
        if (failure != null) return warn(failure + ". Проверьте список")
        if (actual?.id != shown.id || actual.favorites != favorites || actual.background != background)
            return warn("Не удалось подтвердить изменения. Обновите список")
        return "Настройки моделей сохранены"
    }

    private fun warn(text: String): String {
        current.value = current.value.copy(notice = text)
        return text
    }
}
