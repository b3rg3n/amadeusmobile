package ru.bergen.amadeus

import android.content.Context
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal class CloudFailure(val reason: String) : Exception()
internal fun JSONObject.uuid(field: String) = UUID.fromString(getString(field)).toString()
internal val supported = listOf(Provider.Plus, Provider.Polza)
internal data class RemoteKey(val id: String, val provider: Provider, val name: String, val present: Boolean)

// Single caller: the workspace operation queue. Never share interceptors with model requests.
internal class CloudApi(context: Context) {
    private val prefs = context.getSharedPreferences("account", Context.MODE_PRIVATE)
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).build()
    private val base = "https://ai.studymanager.site/api/v1"
    private fun binding(id: String) = Profile(Provider.Compatible, "account:$id", "", base, false, true)
    val owner get() = prefs.getString("owner", null).orEmpty()
    val email get() = prefs.getString("email", null).orEmpty()
    private var access = ""

    private fun raw(path: String, method: String, body: JSONObject?, token: String, stream: ChatStream? = null): String {
        val request = Request.Builder().url(base + path).apply {
            if (token.isNotEmpty()) header("Authorization", "Bearer $token")
            method(method, body?.toString()?.toRequestBody("application/json; charset=utf-8".toMediaType()))
        }.build()
        client.newCall(request).also { stream?.track(it) }.execute().use { response ->
            if (!response.isSuccessful) throw CloudFailure(when (response.code) {
                401 -> if (path == "/auth/login") "Проверьте почту и пароль" else "Войдите заново"
                403 -> "Проверьте пароль и права доступа"
                409 -> if (path.endsWith("/preferences")) "Настройки изменились на другом устройстве" else "Конфликт версий. Обновите чаты"
                429 -> "Лимит запросов. Повторите позже"
                else -> "Ошибка API: ${response.code}"
            })
            return response.body?.string().orEmpty()
        }
    }

    private fun remember(pair: JSONObject, id: String, mail: String) {
        val encrypted = Vault.seal(binding(id), pair.getString("refresh_token"))
        check(prefs.edit().putString("owner", id).putString("email", mail).putString("refresh", encrypted).commit())
        access = pair.getString("access_token")
    }

    fun login(mail: String, password: String) {
        check(owner.isEmpty())
        val pair = JSONObject(raw("/auth/login", "POST", JSONObject().put("email", mail.trim()).put("password", password), ""))
        val me = JSONObject(raw("/auth/me", "GET", null, pair.getString("access_token")))
        remember(pair, me.uuid("id"), me.getString("email"))
    }

    private fun refresh() {
        val secret = Vault.open(binding(owner), requireNotNull(prefs.getString("refresh", null)))
        val pair = JSONObject(raw("/auth/refresh", "POST", JSONObject().put("refreshToken", secret), ""))
        remember(pair, owner, email)
    }

    fun call(path: String, method: String = "GET", body: JSONObject? = null, stream: ChatStream? = null): String {
        check(owner.isNotEmpty())
        if (access.isEmpty()) refresh()
        return try { raw(path, method, body, access, stream) } catch (e: CloudFailure) {
            if (e.reason != "Войдите заново") throw e
            refresh()
            raw(path, method, body, access, stream)
        }
    }

    fun media(item: JSONObject, bytes: ByteArray? = null): ByteArray {
        val id = item.uuid("id")
        check(owner.isNotEmpty())
        if (access.isEmpty()) refresh()
        repeat(2) { attempt ->
            val url = okhttp3.HttpUrl.Builder().scheme("https").host("ai.studymanager.site")
                .addPathSegments("api/v1/media/$id").apply {
                    if (bytes != null) addQueryParameter("name", item.getString("name"))
                }.build()
            val request = Request.Builder().url(url).header("Authorization", "Bearer $access").apply {
                if (bytes != null) put(bytes.toRequestBody("application/octet-stream".toMediaType()))
            }.build()
            client.newCall(request).execute().use {
                if (it.code != 401 || attempt != 0) {
                    if (!it.isSuccessful) throw CloudFailure("Ошибка вложения: ${it.code}")
                    val source = it.body!!.source()
                    require(!source.request(FILE_LIMIT + 1L))
                    return source.readByteArray()
                }
            }
            refresh()
        }
        error("media")
    }

    fun logout(): Boolean {
        val revoked = runCatching { call("/auth/logout", "POST", JSONObject()) }.isSuccess
        access = ""
        check(prefs.edit().clear().commit())
        return revoked
    }

    fun pages(path: String): List<JSONObject> = buildList {
        do {
            val page = JSONArray(call("$path?offset=$size&limit=100"))
            repeat(page.length()) { add(page.getJSONObject(it)) }
        } while (page.length() == 100)
    }

    fun keys() = pages("/providers").mapNotNull { row ->
        val p = supported.find { it.slot == row.optString("service") } ?: return@mapNotNull null
        RemoteKey(row.uuid("id"), p, row.getString("name"), row.getBoolean("hasKey"))
    }

    suspend fun restore(row: RemoteKey, password: String, store: ConnectionStore) {
        val p = row.provider
        require(p in supported && password.isNotBlank())
        val reply = JSONObject(call("/providers/${row.id}/restore", "POST",
            JSONObject().put("password", password).put("service", p.slot)))
        check(reply.uuid("id") == row.id && reply.getString("service") == p.slot)
        val key = reply.getString("key")
        require(key.isNotBlank())
        store.save(p, store.load().profiles[p], p.label, p.base, false, key)
    }

    suspend fun upload(p: Provider, row: RemoteKey?, store: ConnectionStore) {
        require(p in supported && (row == null || row.provider == p))
        val key = store.token(requireNotNull(store.load().profiles[p]))
        require(key.isNotBlank())
        val body = JSONObject().put("service", p.slot).put("name", row?.name ?: p.label).put("key", key)
        if (row == null) call("/providers", "POST", body)
        else {
            val current = JSONObject(call("/providers/${row.id}"))
            check(current.getString("service") == p.slot && current.getString("name") == row.name)
            call("/providers/${row.id}", "PATCH", body)
        }
    }
}
