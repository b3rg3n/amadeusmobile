package ru.bergen.amadeus

import kotlinx.coroutines.ensureActive
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.EOFException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

private val client = OkHttpClient.Builder()
    .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
    .readTimeout(120, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()

private fun requestBody(turn: Turn, history: List<Turn>, photo: Photo?, memory: AccountMemory): JSONObject {
    val messages = JSONArray()
    fun add(role: String, content: Any) {
        messages.put(JSONObject().put("role", role).put("content", content))
    }
    val mobile = "Ты — мобильный агент Amadeus. Анализируй приложенные изображения по запросу пользователя. Не утверждай, что видишь фото, если оно не передано. У тебя нет доступа к файловой системе и терминалу."
    add("system", listOf(mobile, memory.prompt).filter { it.isNotBlank() }.joinToString("\n\n"))
    for (old in history) {
        if (old.sessionId != turn.sessionId || old.status != RunStatus.done) continue
        add("user", old.prompt)
        add("assistant", old.answer)
    }
    val text = memory.enrich(turn.prompt)
    if (photo == null) add("user", text) else {
        add("user", JSONArray()
            .put(JSONObject().put("type", "text").put("text", text))
            .apply { photo.parts.forEach { put(it.content()) } })
    }
    val json = JSONObject().put("model", turn.modelId).put("messages", messages)
        .put("stream", true).put("stream_options", JSONObject().put("include_usage", true))
    return json
}

internal fun oneShotJson(json: JSONObject): RequestBody {
    val payload = json.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
    // Also forbid replay on HTTP follow-ups such as 503 with Retry-After: 0.
    return object : RequestBody() {
        override fun isOneShot() = true
        override fun contentType() = payload.contentType()
        override fun contentLength() = payload.contentLength()
        override fun writeTo(sink: okio.BufferedSink) = payload.writeTo(sink)
    }
}

// One instance per user action. Stop also works before the HTTP call is ready.
internal class ChatStream(private val receipts: Receipts, private val agent: Agent, private val mode: ReplyMode) {
    @Volatile private var call: Call? = null
    @Volatile var stopped = false
        private set

    fun track(next: Call): Call {
        call = next
        if (stopped) next.cancel()
        return next
    }

    fun stop() {
        stopped = true
        call?.cancel()
    }

    suspend fun run(profile: Profile, token: String, turn: Turn, history: List<Turn>, photo: Photo?,
                    memory: AccountMemory, progress: suspend (Turn) -> Unit): Turn {
        profile.validate()
        fun body() = requestBody(turn, history, photo, memory)
        try {
            return agent.run(this, mode, profile, token, turn, photo, body(), receipts, progress)
        } catch (_: ToolsRejected) {
            if (profile.provider == Provider.Plus)
                return agent.run(this, ReplyMode.Whole, profile, token, turn, photo, body(), receipts, progress)
        }
        val request = Request.Builder().url("${profile.base}/chat/completions")
            .header("Accept", "text/event-stream")
            .apply { if (token.isNotEmpty()) header("Authorization", "Bearer $token") }
            .post(oneShotJson(body())).build()
        val pending = client.newCall(request)
        call = pending
        coroutineContext.ensureActive()
        if (stopped) return turn
        pending.execute().use { response ->
            when (response.code) {
                200 -> Unit
                401, 403 -> throw Notice(R.string.invalid_auth)
                429 -> throw Notice(R.string.rate_limit)
                400, 413, 422 -> throw Notice(if (photo != null) R.string.photo_rejected else R.string.request_failed)
                else -> throw Notice(R.string.request_failed)
            }
            val source = response.body?.source() ?: throw EOFException()
            var result = turn
            val answer = StringBuilder()
            var finished = false
            val data = StringBuilder()
            while (!stopped) {
                coroutineContext.ensureActive()
                val line = source.readUtf8Line()
                if (line != null && line.isNotEmpty()) {
                    if (line.startsWith("data:")) data.appendLine(line.drop(5).trimStart())
                    continue
                }
                val event = data.toString().trim()
                data.clear()
                if (event == "[DONE]") {
                    finished = true
                    break
                }
                if (event.isNotEmpty()) {
                    val chunk = JSONObject(event)
                    if (!chunk.isNull("error")) throw Notice(R.string.request_failed)
                    if (chunk.has("usage") || result.answer.isEmpty()) receipts.link(turn.runId, profile, chunk)
                    chunk.optJSONObject("usage")?.let {
                        result = result.copy(inputTokens = it.optLong("prompt_tokens", -1).takeIf { n -> n >= 0 } ?: result.inputTokens,
                            outputTokens = it.optLong("completion_tokens", -1).takeIf { n -> n >= 0 } ?: result.outputTokens)
                    }
                    val choice = chunk.optJSONArray("choices")?.optJSONObject(0)
                    val text = choice?.optJSONObject("delta")?.opt("content") as? String
                    if (!text.isNullOrEmpty()) {
                        answer.append(text)
                        result = result.copy(answer = answer.toString())
                        progress(result)
                    }
                    when (choice?.opt("finish_reason") as? String) {
                        null, "" -> Unit
                        "stop" -> finished = true
                        "length" -> throw Notice(R.string.answer_limit)
                        else -> throw Notice(R.string.request_failed)
                    }
                }
                if (line == null) break
            }
            if (stopped) return result
            if (!finished) throw EOFException()
            if (answer.isBlank()) throw Notice(R.string.request_failed)
            return result.copy(status = RunStatus.done)
        }
    }
}
