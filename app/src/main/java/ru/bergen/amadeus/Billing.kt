package ru.bergen.amadeus

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import okhttp3.*
import org.json.*
import java.time.*
import java.math.BigDecimal

private val billing = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build()

internal class Receipts(context: android.content.Context, owner: String) {
    private val prefs = context.getSharedPreferences("receipts-$owner", 0)
    fun link(run: String, p: Profile, chunk: JSONObject, background: Boolean = false, step: Int = 0) {
        val id = chunk.opt("id") as? String ?: return
        if (p.provider !in supported || id.length !in 1..160) return
        val key = "${p.id}:$id"
        prefs.edit().putString("run:$run:$background" + (if (step == 0) "" else ":$step"), key).apply {
            chunk.optJSONObject("usage")?.optString("cost_rub")?.toBigDecimalOrNull()?.let { putString(key, it.toPlainString()) }
        }.apply()
    }
    private fun cost(run: String, bg: Boolean) = (0..3).mapNotNull { n ->
        prefs.getString("run:$run:$bg" + (if (n == 0) "" else ":$n"), null)
    }.distinct().mapNotNull { prefs.getString(it, null)?.toBigDecimalOrNull() }.reduceOrNull(BigDecimal::add)
    fun summary(turns: List<Turn>) = listOf(false, true).mapNotNull { bg ->
        val values = turns.mapNotNull { cost(it.runId, bg) }
        if (values.isEmpty()) null else (if (bg) "Память" else "Ответы") + " (${values.size}): ${values.sumOf { it }.toPlainString()} ₽"
    }.joinToString(" · ")

    fun report(api: CloudApi, profile: Profile, token: String, sync: Boolean, turns: List<Turn>): String {
        profile.validate()
        require(profile.provider in supported)
        val plus = profile.provider == Provider.Plus
        fun get(url: String): JSONObject {
            val req = Request.Builder().url(url).header("Authorization", "Bearer $token").build()
            return billing.newCall(req).execute().use {
                check(it.isSuccessful)
                JSONObject(it.body!!.string())
            }
        }
        val balance = runCatching {
            if (plus) get("${profile.base}/balance").getString("balance_rub")
            else get("https://polza.ai/api/v2/balance").getString("amount")
        }.getOrNull()
        val today = LocalDate.now()
        fun start(days: Long) = today.minusDays(days).atStartOfDay(ZoneId.systemDefault()).toInstant()
        val range = "dateFrom=${start(29)}&dateTo=${Instant.now()}"
        val rows = linkedMapOf<String, JSONObject>()
        var more = true
        var page = 1
        while (more && page <= 25) {
            val path = if (plus) "generations?key=current" else "history/generations?status=completed"
            val result = runCatching { get("${profile.base}/$path&limit=20&page=$page&$range") }.getOrNull() ?: break
            val data = result.getJSONArray(if (plus) "data" else "items")
            repeat(data.length()) {
                val raw = data.getJSONObject(it)
                val usage = raw.optJSONObject("usage") ?: raw
                val id = raw.getString("id")
                rows[id] = JSONObject().put("id", id).put("createdAt", raw.opt("created_at") ?: raw.get("createdAt"))
                    .put("model", raw.opt("address_as") as? String ?: raw.getString("model"))
                    .put("cost", raw.optString(if (plus) "cost_rub" else "cost").toBigDecimalOrNull())
                    .put("inputTokens", usage.opt("prompt_tokens")).put("outputTokens", usage.opt("completion_tokens"))
                    .put("totalTokens", usage.opt("total_tokens"))
            }
            more = if (plus) page * result.getInt("limit") < result.getInt("total") else page < result.getJSONObject("meta").getInt("totalPages")
            page++
        }
        var partial = more
        if (sync) {
            rows.values.chunked(100).forEach {
                api.call("/expenses", "POST", JSONObject().put("provider", profile.id).put("currency", "RUB").put("entries", JSONArray(it)))
            }
            for (offset in 0..4900 step 100) {
                val data = JSONArray(api.call("/expenses?provider=${profile.id}&currency=RUB&$range&offset=$offset"))
                repeat(data.length()) {
                    val row = data.getJSONObject(it)
                    val id = row.getString("id")
                    if (rows[id]?.isNull("cost") != false) rows[id] = row
                }
                if (data.length() < 100) break
                if (offset == 4900) partial = true
            }
        }
        val editor = prefs.edit()
        rows.forEach { (id, row) -> if (!row.isNull("cost")) editor.putString("${profile.id}:$id", row.getString("cost")) }
        editor.apply()
        fun total(list: List<JSONObject>): String {
            val prices = list.mapNotNull { it.optString("cost").toBigDecimalOrNull() }
            return "${prices.size}/${list.size} с ценой · " + (if (prices.isEmpty()) "—" else "${prices.fold(BigDecimal.ZERO, BigDecimal::add).toPlainString()} ₽")
        }
        return buildString {
            appendLine("Баланс: ${balance?.plus(" ₽") ?: "недоступен"}")
            if (partial) appendLine("История неполная или недоступна")
            appendLine("Чат, известные суммы: ${summary(turns).ifBlank { "нет совпадений ID" }}")
            for (days in listOf(1,7,30)) appendLine("$days дн.: " + total(rows.values.filter { Instant.parse(it.getString("createdAt")) >= start(days - 1L) }))
            rows.values.groupBy { it.getString("model") }.forEach { (name, list) -> appendLine("$name: ${total(list)}") }
        }
    }
}

@Composable
internal fun Money(vm: AmadeusViewModel, p: Profile, state: AppState) {
    var open by remember(p) { mutableStateOf(false) }
    var text by remember(p) { mutableStateOf("") }
    val ready = !state.busy && !state.switching && !state.loadingPhoto && state.photo == null
    fun refresh(sync: Boolean) = vm.account { store ->
        text = runCatching { vm.receipts.report(this, p, store.token(p), sync, vm.state.value.turns) }.getOrDefault("Ошибка загрузки или обмена расходами")
        "Запрос расходов завершён"
    }
    TextButton({ open = true; refresh(false) }, enabled = ready) { Text("Расходы · ₽") }
    if (open) AlertDialog({ open = false }, title = { Text(p.name) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(if (state.switching) "Загрузка…" else text)
            if (vm.owner.isNotEmpty()) TextButton({ refresh(true) }, enabled = ready) { Text("Отправить операции за 30 дней в аккаунт и объединить") }
        }
    }, confirmButton = { TextButton({ open = false }) { Text("Закрыть") } })
}
