package ru.bergen.amadeus

import org.json.JSONObject
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection

private val glm = listOf("glm-5.4", "glm-5.3", "glm-5.2", "glm-5.1", "glm-5", "glm-4.7", "glm-4.6")

enum class Provider(val slot: String, val fixedId: String, val label: String, val base: String,
                    val local: List<String> = emptyList()) {
    Plus("plusvibe", "plusvibe", "PlusVibeAPI", "https://plusvibeapi.ru/v1"),
    Polza("polza", "76206bc4-f3ae-49b8-9910-879c52b3fad3", "Polza.ai", "https://polza.ai/api/v1"),
    Refuseless("refuseless", "c6b5adce-f871-4a77-9b15-8c7a6ba65a45", "Refuseless", "https://api.refuseless.com/v1"),
    Zai("zai", "8472d243-9bd9-424a-ab5a-4df72fe01e58", "Z.AI API", "https://api.z.ai/api/paas/v4",
        glm + listOf("glm-5.3-flash", "glm-5.3-flashx")),
    Coding("zai-coding", "91ab2c69-d53a-401b-b71e-e40483e738ad", "Z.AI Coding Plan", "https://api.z.ai/api/coding/paas/v4", glm),
    Compatible("compatible", "", "OpenAI Compatible / LM Studio", "")
}

data class Profile(val provider: Provider, val id: String, val name: String, val base: String,
                   val studio: Boolean, val hasKey: Boolean, val model: String = "") {
    val manual get() = !studio && provider != Provider.Plus
    fun validate() {
        val uri = runCatching { URI(base) }.getOrNull()
        if (uri == null || uri.scheme != "https" || uri.host == null || uri.userInfo != null ||
            uri.rawQuery != null || uri.rawFragment != null || base.length > 2048 ||
            uri.port == 0 || uri.port > 65535 || (studio && uri.rawPath != "/v1")) throw Notice(R.string.invalid_url)
        if (provider != Provider.Compatible && (base != provider.base || id != provider.fixedId || studio))
            throw Notice(R.string.storage_error)
    }
}

class Notice(val messageId: Int) : Exception()

// No redirects: a credential belongs only to the endpoint explicitly configured by the user.
fun Profile.catalog(token: String): List<String> {
    validate()
    if (provider.local.isNotEmpty()) return provider.local
    val endpoint = when {
        studio -> base.removeSuffix("/v1") + "/api/v1/models"
        provider == Provider.Plus -> "$base/models?variants=1"
        else -> "$base/models"
    }
    val http = URL(endpoint).openConnection() as HttpsURLConnection
    try {
        http.instanceFollowRedirects = false
        http.useCaches = false
        http.connectTimeout = 10000
        http.readTimeout = 15000
        if (token.isNotEmpty()) http.setRequestProperty("Authorization", "Bearer $token")
        when (http.responseCode) {
            401, 403 -> throw Notice(R.string.invalid_auth)
            429 -> throw Notice(R.string.rate_limit)
            200 -> Unit
            else -> throw Notice(R.string.catalog_error)
        }
        val text = http.inputStream.bufferedReader().use { reader ->
            val buf = CharArray(8192)
            buildString {
                while (true) {
                    val n = reader.read(buf)
                    if (n < 0) break
                    if (length + n > 4_194_304) throw Notice(R.string.catalog_error)
                    append(buf, 0, n)
                }
            }
        }
        val rows = JSONObject(text).getJSONArray(if (studio) "models" else "data")
        val ids = sortedSetOf<String>()
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            if (studio) {
                if (row.optString("type") != "llm") continue
                val loaded = row.getJSONArray("loaded_instances")
                for (j in 0 until loaded.length()) ids.add(loaded.getJSONObject(j).getString("id"))
            } else {
                if ((provider == Provider.Plus || provider == Provider.Polza) && row.optString("type") != "chat") continue
                ids.add(row.getString("id"))
            }
        }
        return ids.filter { it.isNotBlank() && it.length <= 1024 && it != token }
    } finally {
        http.disconnect()
    }
}
