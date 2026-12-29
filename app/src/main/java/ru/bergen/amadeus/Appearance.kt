package ru.bergen.amadeus

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

private val palette = linkedMapOf(
    "#E4002B" to "Красный", "#F59E0B" to "Оранжевый", "#22C55E" to "Зелёный",
    "#38BDF8" to "Голубой", "#A78BFA" to "Фиолетовый", "#D1D5DB" to "Серый"
)
private val validHex = Regex("#[0-9A-F]{6}")
private fun color(hex: String) = Color(android.graphics.Color.parseColor(hex))
private fun ink(fill: Color) = if (fill.luminance() > .17913f) Color.Black else Color.White

internal data class Appearance(val glass: Boolean = false, val hex: String = "#E4002B") {
    val accent = color(hex)
    val foreground = ink(accent)
}
internal val LocalLook = compositionLocalOf { Appearance() }
private val LocalUpdate = compositionLocalOf<(Appearance) -> Unit> { {} }

private fun scheme(dark: Boolean, accent: Color): ColorScheme {
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val screen = if (dark) Color(0xFF0E1015) else Color(0xFFF4F5F7)
    val panel = if (dark) Color(0xFF14171D) else Color.White
    val raised = if (dark) Color(0xFF1B1F27) else Color(0xFFE9EBF0)
    val text = if (dark) Color(0xFFF4F5F7) else Color(0xFF14171D)
    val muted = lerp(text, screen, .25f)
    // Keep the exact swatch for filled actions but lift/darken accents used as text.
    val primary = (0..20).map { lerp(accent, text, it / 20f) }.first {
        val a = it.luminance() + .05f
        val b = raised.luminance() + .05f
        maxOf(a,b) / minOf(a,b) >= 5f && (a > b) == dark
    }
    val tint = lerp(panel, primary, .16f)
    return base.copy(background = screen, onBackground = text, surface = panel, onSurface = text,
        surfaceVariant = raised, onSurfaceVariant = muted, surfaceTint = primary,
        surfaceContainerLowest = screen, surfaceContainerLow = panel, surfaceContainer = raised,
        surfaceContainerHigh = raised, surfaceContainerHighest = raised,
        primary = primary, onPrimary = ink(primary), secondary = primary, onSecondary = ink(primary),
        primaryContainer = tint, onPrimaryContainer = text, secondaryContainer = tint, onSecondaryContainer = text,
        outline = lerp(text, panel, .47f), outlineVariant = lerp(text, panel, .83f))
}

@Composable
internal fun AmadeusTheme(dark: Boolean, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("appearance", 0) }
    var look by remember(prefs) { mutableStateOf(Appearance(prefs.getBoolean("glass", false),
        prefs.getString("accent", null)?.takeIf(validHex::matches) ?: palette.keys.first())) }
    val update: (Appearance) -> Unit = remember(prefs) { { next ->
        look = next
        prefs.edit().putString("accent", next.hex).putBoolean("glass", next.glass).apply()
    } }
    CompositionLocalProvider(LocalLook provides look, LocalUpdate provides update) {
        MaterialTheme(colorScheme = remember(dark, look.hex) { scheme(dark, look.accent) }) {
            // Gradient panels draw their own background without a Material Surface.
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground, content = content)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppearanceSettings() {
    val look = LocalLook.current
    val update = LocalUpdate.current
    var draft by rememberSaveable { mutableStateOf(look.hex) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Стиль интерфейса", style = MaterialTheme.typography.titleMedium)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf("Классический", "Liquid Glass").forEachIndexed { i, title ->
                SegmentedButton(selected = look.glass == (i == 1), onClick = { update(look.copy(glass = i == 1)) },
                    shape = SegmentedButtonDefaults.itemShape(i, 2), icon = {}) { Text(title) }
            }
        }
        Column(Modifier.fillMaxWidth().chatBackdrop().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ChatPanel(Modifier.fillMaxWidth(), user = true) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Speaker("Вы")
                    Text("Как выглядит чат?")
                }
            }
            ChatPanel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Speaker("Amadeus", "")
                    Text("Вот так. Попробуйте другой акцент.")
                }
            }
        }
        Text("Акцентный цвет", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            palette.forEach { (hex, name) ->
                val selected = look.hex == hex
                Box(Modifier.weight(1f).height(48.dp).semantics { contentDescription = name }
                    .selectable(selected, role = Role.RadioButton) {
                        draft = hex
                        update(look.copy(hex = hex))
                    }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size(34.dp).background(color(hex), CircleShape), contentAlignment = Alignment.Center) {
                        if (selected) Text("✓", color = ink(color(hex)), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
        val invalid = !validHex.matches(draft)
        OutlinedTextField(draft, { raw ->
            draft = raw.uppercase().trim()
            if (validHex.matches(draft)) update(look.copy(hex = draft))
        }, Modifier.fillMaxWidth(), label = { Text("Цвет в HEX") }, singleLine = true, isError = invalid,
            leadingIcon = { Box(Modifier.size(24.dp).background(look.accent, CircleShape)) },
            supportingText = { if (invalid) Text("Введите # и шесть цифр или букв A–F, например #E4002B") })
    }
}
