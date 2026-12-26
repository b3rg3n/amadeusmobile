package ru.bergen.amadeus

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

private fun JSONObject.number(name: String) = if (isNull(name)) null else getLong(name)
private fun JSONObject.turn(session: String, index: Int): Turn {
    val info = optJSONObject("journal")
    val status = when (if (isNull("outcome")) null else getString("outcome")) {
        null -> RunStatus.done
        "cancelled" -> RunStatus.cancelled
        "interrupted" -> RunStatus.interrupted
        else -> RunStatus.error
    }
    return Turn(uuid("runId"), session, index, getString("providerId"),
        if (isNull("modelId")) "" else getString("modelId"), getString("prompt"), getString("answer"), status,
        inputTokens = info?.number("inputTokens"), outputTokens = info?.number("outputTokens"))
}

private fun Turn.payload() = JSONObject().put("runId", runId).put("providerId", providerId)
    .put("modelId", modelId).put("prompt", prompt).put("answer", answer)
    .put("outcome", when (status) {
        RunStatus.done -> if (answer.isBlank()) "empty" else JSONObject.NULL
        RunStatus.running -> error("unfinished")
        else -> status.name
    }).put("journal", JSONObject().put("inputTokens", inputTokens).put("outputTokens", outputTokens)
        .put("events", JSONArray()).put("omitted", 0))

internal class ChatSync(context: Context, private val api: CloudApi, private val repo: LocalRepository) {
    private val meta = context.getSharedPreferences("sync-${api.owner}", Context.MODE_PRIVATE)
    private val dao = repo.dao
    private val root = "/sessions"

    suspend fun sync(pullOnly: Boolean = false): String {
        val local = dao.sessions(LOCAL_PROJECT_ID).first().associateBy { it.syncKey ?: it.id }
        val remote = mutableMapOf<String, JSONObject>()
        var cursor = 0L
        do {
            val page = JSONArray(api.call("$root/changes?after=$cursor"))
            repeat(page.length()) {
                val row = page.getJSONObject(it)
                remote[row.uuid("syncKey")] = row
                cursor = row.getLong("revision").also { check(it > cursor) }
            }
        } while (page.length() == 100)
        var skipped = 0
        var synced = 0
        for (key in remote.keys.reversed() + (local.keys - remote.keys)) {
            val chat = local[key]
            val row = remote[key]
            if (row?.getBoolean("removed") == true || (row == null && chat?.syncKey != null)) {
                if (chat != null) skipped++
                continue // Never resurrect a remote deletion or erase unsent work.
            }
            if (pullOnly && (row == null || chat?.titleSource == "manual")) continue
            if (chat != null && row != null && chat.syncKey == key &&
                chat.titleSource != "manual" && meta.getLong("revision:$key", -1) == row.getLong("revision") &&
                meta.getString("last:$key", null) == dao.history(chat.id).lastOrNull()?.runId) {
                synced++
                continue
            }
            if (chat == null && meta.getBoolean("hidden:$key", false)) continue
            if (row == null && chat != null && dao.history(chat.id).isEmpty()) continue
            try {
                if (merge(key, chat, row, pullOnly)) synced++ else skipped++
            } catch (e: CloudFailure) {
                if (!e.reason.startsWith("Конфликт")) throw e
                skipped++
            } catch (_: android.database.sqlite.SQLiteConstraintException) { skipped++ }
        }
        return "Синхронизировано: $synced. Отложено (удаление, конфликт или генерация): $skipped"
    }

    private suspend fun merge(key: String, chat: ChatSession?, row: JSONObject?, pullOnly: Boolean): Boolean {
        val path = row?.let { "$root/${it.uuid("id")}" }
        val snapshot = path?.let { JSONObject(api.call("$it/snapshot")) }
        if (snapshot != null) check(snapshot.uuid("syncKey") == key)
        val title = snapshot?.getString("title") ?: requireNotNull(chat).title
        val current = chat ?: ChatSession(syncKey = key, title = title, titleSource = "server")
        val arr = snapshot?.getJSONArray("turns") ?: JSONArray()
        if (arr.optJSONObject(arr.length()-1)?.optString("outcome") == "pending") return false
        val incoming = List(arr.length()) { arr.getJSONObject(it).turn(current.id, it) }
        val local = dao.history(current.id)
        for (i in 0 until minOf(local.size, incoming.size)) {
            val t = local[i]
            if (t.copy(error = null, inputTokens = null, outputTokens = null) !=
                incoming[i].copy(inputTokens = null, outputTokens = null)) return false
        }
        val previous = meta.getString("title:$key", null)
        val renamed = current.titleSource == "manual" && current.title != previous && current.title != title
        if (renamed && previous != title) return false
        val acknowledged = meta.getInt("count:$key", 0)
        if (incoming.size < acknowledged || local.size < acknowledged) return false
        if (local.size > incoming.size) {
            if (pullOnly) return false
            val delta = JSONArray()
            local.drop(incoming.size).forEach { delta.put(it.payload()) }
            val rev = snapshot?.getLong("revision") ?: 0L
            api.call("$root/sync/$key/delta/$rev/${incoming.size}", "PUT",
                JSONObject().put("title", title).put("turns", delta))
        }
        if (renamed) api.call("$path/title", "PATCH",
            JSONObject().put("title", current.title).put("expectedTitle", title))
        val model = incoming.lastOrNull()
        val next = current.copy(syncKey = key, title = if (renamed) current.title else title,
            titleSource = "server", providerId = current.providerId ?: model?.providerId,
            modelId = current.modelId ?: model?.modelId?.ifBlank { null },
            updatedAt = if (snapshot != null && incoming.size >= local.size)
                Instant.parse(snapshot.getString("updatedAt")).toEpochMilli() else current.updatedAt)
        repo.database.withTransaction {
            if (chat == null) dao.insert(next) else dao.update(next)
            incoming.drop(local.size).forEach { dao.insert(it) }
        }
        val editor = meta.edit().putString("title:$key", next.title)
            .putInt("count:$key", maxOf(local.size, incoming.size))
        if (snapshot != null && !renamed && local.size <= incoming.size) {
            editor.putLong("revision:$key", snapshot.getLong("revision"))
                .putString("last:$key", incoming.lastOrNull()?.runId)
        }
        repeat(arr.length()) { i ->
            val events = arr.getJSONObject(i).optJSONObject("journal")?.optJSONArray("events")
            if (events != null && events.length() > 0) {
                val labels = List(events.length()) { index ->
                    val event = events.getJSONObject(index)
                    (if (event.optBoolean("failed")) "✗ " else "✓ ") + event.getString("name")
                }
                editor.putString("events:${incoming[i].runId}", labels.joinToString("\n"))
            } else editor.remove("events:${incoming[i].runId}")
        }
        editor.apply()
        return true
    }
}
