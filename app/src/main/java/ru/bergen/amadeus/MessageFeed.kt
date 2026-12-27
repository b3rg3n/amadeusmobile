package ru.bergen.amadeus

import android.content.*
import android.net.Uri
import android.widget.TextView
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.noties.markwon.Markwon
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.linkify.LinkifyPlugin
import kotlinx.coroutines.launch

@Composable
internal fun ExportAttachment(vm: AmadeusViewModel, item: org.json.JSONObject, ready: Boolean) {
    val context = LocalContext.current
    val name = item.getString("name")
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) vm.account {
            val result = runCatching {
                val bytes = vm.files.load(item, this)
                checkNotNull(context.contentResolver.openOutputStream(uri)).use { it.write(bytes) }
                "Сохранено"
            }.getOrDefault("Не удалось сохранить файл")
            android.os.Handler(context.mainLooper).post { Toast.makeText(context, result, Toast.LENGTH_LONG).show() }
            result
        }
    }
    val fits = item.optLong("size") in 1..FILE_LIMIT.toLong()
    TextButton({ picker.launch(name) }, enabled = ready && fits) {
        Text("📎 $name · " + if (fits) "Сохранить" else "Вне лимита")
    }
}

@Composable
private fun CopyText(value: String, label: String = "Копировать") {
    val context = LocalContext.current
    TextButton(onClick = {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Amadeus", value))
        if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Скопировано", Toast.LENGTH_SHORT).show()
    }) { Text(label) }
}

private val fence = Regex("(?m)^ {0,3}```([^`\\n]*)\\n([\\s\\S]*?)(?:^ {0,3}```[ \\t]*$|\\z)")

@Composable
private fun Answer(text: String, renderer: Markwon, streaming: Boolean) {
    val color = MaterialTheme.colorScheme.onSurface.toArgb()
    val link = MaterialTheme.colorScheme.primary.toArgb()
    @Composable fun prose(value: String) {
        if (value.isBlank()) return
        AndroidView(modifier = Modifier.fillMaxWidth(), factory = { context ->
            TextView(context).apply { setTextIsSelectable(true); textSize = 16f }
        }, update = { view ->
            view.setTextColor(color)
            view.setLinkTextColor(link)
            if (view.tag != value) {
                renderer.setMarkdown(view, value.trimEnd())
                view.tag = value
            }
        })
    }
    var start = 0
    for (block in fence.findAll(text)) {
        prose(text.substring(start, block.range.first))
        val code = block.groupValues[2].removeSuffix("\n")
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(block.groupValues[1].trim(), Modifier.weight(1f), maxLines = 1)
                    CopyText(code, "Копировать код")
                }
                SelectionContainer {
                    Text(code, Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 12.dp),
                        fontFamily = FontFamily.Monospace, softWrap = false)
                }
            }
        }
        start = block.range.last + 1
    }
    // Keep completed Markdown stable. An unfinished table, emphasis or link can
    // change interpretation on every token; show that paragraph as plain text.
    val rest = text.substring(start)
    val boundary = if (streaming) rest.lastIndexOf("\n\n") else rest.length
    prose(rest.take(boundary.coerceAtLeast(0)))
    if (streaming) {
        val tail = rest.substring(if (boundary < 0) 0 else boundary + 2).trimEnd()
        if (tail.isNotEmpty()) Text(tail, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
internal fun ColumnScope.MessageFeed(turns: List<Turn>, owner: String, switching: Boolean, vm: AmadeusViewModel, profile: Profile?, ready: Boolean) {
    val context = LocalContext.current
    val renderer = remember(context) {
        Markwon.builder(context).usePlugin(TablePlugin.create(context)).usePlugin(LinkifyPlugin.create())
            .usePlugin(object : io.noties.markwon.AbstractMarkwonPlugin() {
                override fun configureConfiguration(builder: io.noties.markwon.MarkwonConfiguration.Builder) {
                    builder.linkResolver { _, url ->
                        val uri = Uri.parse(url)
                        if (uri.scheme in listOf("http", "https") && !uri.host.isNullOrBlank()) {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)) }
                        }
                    }
                }
            }).build()
    }
    val avatar by vm.avatar.collectAsState()
    val profileName by vm.profileName.collectAsState()
    val name = profileName.ifBlank { "Вы" }
    // Start directly at the end, without composing the oldest turns first.
    val list = rememberLazyListState(initialFirstVisibleItemIndex = turns.size)
    val scope = rememberCoroutineScope()
    // Anchor the viewport at the top, even when one answer spans many screens.
    val away by remember { derivedStateOf { list.canScrollForward } }
    var follow by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    val markerHeight = with(androidx.compose.ui.platform.LocalDensity.current) { 1.dp.roundToPx() }
    val endMarker = turns.size
    LaunchedEffect(turns.last().runId, endMarker) {
        if (turns.last().status == RunStatus.running && turns.last().answer.isEmpty()) follow = true
        snapshotFlow {
            val info = list.layoutInfo
            val tail = info.visibleItemsInfo.lastOrNull()
            Triple(list.isScrollInProgress, list.canScrollForward,
                (tail?.size to info.viewportEndOffset))
        }.collect { (scrolling, more, _) ->
            when {
                scrolling -> follow = !more
                !more -> follow = true
                follow -> {
                    // Keep visible rows in place during small IME / streaming deltas.
                    val info = list.layoutInfo
                    val tail = info.visibleItemsInfo.lastOrNull()
                    if (tail != null && tail.index >= endMarker - 1) {
                        val marker = if (tail.index == endMarker) 0 else
                            info.mainAxisItemSpacing + markerHeight
                        list.scrollBy((tail.offset + tail.size + marker - info.viewportEndOffset).coerceAtLeast(1).toFloat())
                    } else list.scrollToItem(endMarker)
                }
            }
        }
    }
    Box(Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn(Modifier.fillMaxSize(), state = list,
            contentPadding = PaddingValues(top = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Bottom)) {
            items(turns, key = { it.runId }) { turn ->
                MessageRow(turn, owner, switching, ready, vm, profile, name, avatar, renderer)
            }
            item { Spacer(Modifier.height(1.dp)) }
        }
        if (away) FilledTonalButton({ scope.launch { list.animateScrollToItem(endMarker); follow = true } },
            Modifier.align(Alignment.BottomCenter)) { Text("↓ К последнему") }
    }
}

// Isolate unchanged rows from draft edits and streaming updates to the final turn.
@Composable
private fun MessageRow(turn: Turn, owner: String, switching: Boolean, ready: Boolean,
                       vm: AmadeusViewModel, profile: Profile?, name: String,
                       avatar: android.graphics.Bitmap?, renderer: Markwon) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ChatPanel(Modifier.fillMaxWidth(), user = true) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Speaker(name, avatar = avatar)
                SelectionContainer { Text(turn.prompt.ifEmpty { "Вложение" }) }
                remember(owner, turn.runId, switching) { vm.files.list(turn.runId) }.forEach { ExportAttachment(vm, it, ready) }
                if (turn.status != RunStatus.running) BranchActions(vm, turn, profile, ready)
            }
        }
        ChatPanel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Speaker("Amadeus", turn.modelId)
                WorkJournal(turn, owner, switching)
                if (turn.status != RunStatus.running) remember(owner, turn.runId, switching, ready) {
                    vm.receipts.summary(listOf(turn))
                }.takeIf { it.isNotEmpty() }?.let { Text(it) }
                if (turn.answer.isNotEmpty()) Answer(turn.answer, renderer, turn.status == RunStatus.running)
                when (turn.status) {
                    RunStatus.running -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    RunStatus.done -> Unit
                    RunStatus.cancelled -> Text("Остановлено")
                    else -> Text(turn.error ?: "Ответ прерван", color = MaterialTheme.colorScheme.error)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (turn.inputTokens != null || turn.outputTokens != null)
                        Text("Токены ↑ ${turn.inputTokens ?: "—"} ↓ ${turn.outputTokens ?: "—"}",
                            Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                    if (turn.answer.isNotEmpty()) CopyText(turn.answer)
                }
            }
        }
    }
}
