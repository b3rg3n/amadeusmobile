package ru.bergen.amadeus

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun Modifier.chatBackdrop(): Modifier {
    val look = LocalLook.current
    val base = MaterialTheme.colorScheme.background
    if (!look.glass) return background(base)
    return background(base).background(Brush.linearGradient(listOf(
        look.accent.copy(alpha = .24f), Color.Transparent, look.accent.copy(alpha = .08f),
        Color.Transparent, look.accent.copy(alpha = .27f))))
}

@Composable
internal fun ChatPanel(modifier: Modifier = Modifier, user: Boolean = false,
                       content: @Composable ColumnScope.() -> Unit) {
    val look = LocalLook.current
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(if (look.glass) 22.dp else 12.dp)
    val fill = if (user) colors.secondaryContainer else colors.surfaceVariant
    val surface = if (look.glass) {
        val shine = Color.White.copy(alpha = if (fill.luminance() < .5f) .26f else .85f)
        modifier.border(1.dp, Brush.linearGradient(listOf(shine, colors.outline.copy(alpha = .16f),
            Color.Transparent, shine)), shape).clip(shape)
            .background(fill.copy(alpha = .48f))
            .background(Brush.verticalGradient(listOf(shine.copy(alpha = .07f), Color.Transparent), endY = 150f))
    } else modifier.clip(shape).background(fill)
    Column(surface, content = content)
}

@Composable
internal fun dialogFill(): Color {
    val colors = MaterialTheme.colorScheme
    if (!LocalLook.current.glass) return colors.surfaceVariant
    return lerp(colors.surfaceVariant, colors.primary, .06f).copy(alpha = .94f)
}

@Composable
internal fun PanelPage(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().chatBackdrop().safeDrawingPadding().imePadding()
        .padding(horizontal = 12.dp, vertical = 4.dp)) {
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        ChatPanel(Modifier.fillMaxWidth().weight(1f), content = content)
    }
}

@Composable
internal fun Speaker(name: String, model: String? = null, avatar: android.graphics.Bitmap? = null) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val photo = Modifier.size(28.dp).clip(CircleShape)
        when {
            model != null -> Image(androidx.compose.ui.res.painterResource(R.drawable.kurisu), null, photo)
            avatar != null -> Image(avatar.asImageBitmap(), null, photo)
            else -> Box(photo.background(colors.surface), contentAlignment = Alignment.Center) {
                Text(name.take(1).uppercase(), style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
            }
        }
        Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!model.isNullOrBlank() && model != name) {
            Spacer(Modifier.weight(1f, fill = false))
            Text(model, Modifier.weight(5f), textAlign = androidx.compose.ui.text.style.TextAlign.End,
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun HeaderIcon(description: String, menu: Boolean, onClick: () -> Unit) {
    val stroke = MaterialTheme.colorScheme.onSurface
    IconButton(onClick, Modifier.semantics { contentDescription = description }) {
        Canvas(Modifier.size(24.dp)) {
            if (menu) {
                for (i in 0..2) {
                    val y = size.height * (.25f + i * .25f)
                    drawLine(stroke, Offset(size.width * .1f, y), Offset(size.width * (if (i == 2) .62f else .9f), y),
                        2.dp.toPx(), StrokeCap.Round)
                }
            } else {
                for (i in 0..1) {
                    val y = size.height * (.33f + .34f * i)
                    drawLine(stroke, Offset(size.width * .1f, y), Offset(size.width * .9f, y), 2.dp.toPx(), StrokeCap.Round)
                    drawCircle(stroke, 3.dp.toPx(), Offset(size.width * (.32f + i * .36f), y))
                }
            }
        }
    }
}
