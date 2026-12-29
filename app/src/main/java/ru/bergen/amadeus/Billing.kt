package ru.bergen.amadeus

import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import okhttp3.*
import org.json.*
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
}

internal fun providerBalance(profile: Profile, token: String): String {
    profile.validate()
    val url = when (profile.provider) {
        Provider.Plus -> "${profile.base}/balance"
        Provider.Compatible -> when (profile.base) {
            "https://openrouter.ai/api/v1" -> "${profile.base}/credits"
            "https://api.deepseek.com/v1" -> "https://api.deepseek.com/user/balance"
            else -> "${profile.base}/balance"
        }
        Provider.Polza -> "https://polza.ai/api/v2/balance"
        Provider.Refuseless -> "${profile.base}/credits"
        Provider.Coding -> "https://api.z.ai/api/monitor/usage/quota/limit"
        Provider.Zai -> error("No public balance API")
    }
    val req = Request.Builder().url(url).apply {
        if (token.isNotEmpty()) header("Authorization", "Bearer $token")
    }
        .cacheControl(CacheControl.FORCE_NETWORK).build()
    return billing.newCall(req).execute().use {
        check(it.isSuccessful)
        val json = JSONObject(it.body!!.string())
        when (profile.provider) {
            Provider.Plus -> money(json.getString("balance_rub"), "RUB")
            Provider.Polza -> money(json.getString("amount"), "RUB")
            Provider.Refuseless -> money(json.getString("available"), "USD")
            Provider.Coding -> {
                val limits = json.getJSONObject("data").getJSONArray("limits")
                (0 until limits.length()).mapNotNull { i ->
                    val limit = limits.getJSONObject(i)
                    if (limit.optString("type") != "TOKENS_LIMIT") return@mapNotNull null
                    remainingQuota(limit.getInt("percentage"))
                }.joinToString(" / ").ifBlank { error("Missing quota") }
            }
            Provider.Compatible -> {
                val data = json.optJSONObject("data") ?: json
                if (profile.base == "https://openrouter.ai/api/v1") {
                    val credits = data.getString("total_credits").toBigDecimal()
                    money((credits - data.getString("total_usage").toBigDecimal()).toPlainString(), "USD")
                } else {
                    val row = data.optJSONArray("balance_infos")?.optJSONObject(0) ?: data
                    money(row.optString("total_balance", row.optString("balance")), row.optString("currency"))
                }
            }
            Provider.Zai -> error("No public balance API")
        }
    }
}

internal fun remainingQuota(used: Int): String {
    require(used in 0..100)
    return "${100 - used}%"
}

internal fun money(value: String, currency: String): String {
    require(value.matches(Regex("-?[0-9]{1,20}(\\.[0-9]{1,16})?")))
    val unit = when (currency.uppercase()) {
        "RUB" -> "₽"
        "USD" -> "$"
        else -> currency.uppercase().takeIf { it.matches(Regex("[A-Z]{3}")) }.orEmpty()
    }
    return "$value $unit".trimEnd()
}

@Composable
internal fun BalanceRow(vm: AmadeusViewModel, profile: Profile, visible: Boolean) {
    if (profile.provider == Provider.Zai) {
        val uri = androidx.compose.ui.platform.LocalUriHandler.current
        TextButton(onClick = { uri.openUri("https://z.ai/manage-apikey/billing") },
            modifier = Modifier.padding(horizontal = 8.dp)) { Text("Баланс Z.AI API ↗") }
        return
    }
    val label = when (profile.provider) {
        Provider.Coding -> "Остаток квоты"
        Provider.Refuseless -> "Доступно"
        else -> "Баланс"
    }
    var amount by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(visible, refresh) {
        if (!visible) return@LaunchedEffect
        loading = true
        failed = false
        try {
            amount = withContext(Dispatchers.IO) { vm.balance(profile) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("$label ${profile.name}: ${amount ?: "—"}")
            if (failed) Text("Не удалось обновить баланс", color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
        }
        IconButton(onClick = { refresh++ }, enabled = !loading,
            modifier = Modifier.semantics { contentDescription = "Обновить баланс" }) {
            if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else Text("↻", style = MaterialTheme.typography.headlineMedium)
        }
    }
}
