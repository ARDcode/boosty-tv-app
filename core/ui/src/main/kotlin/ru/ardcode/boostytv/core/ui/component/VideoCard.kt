package ru.ardcode.boostytv.core.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import ru.ardcode.boostytv.core.ui.image.RemoteImage

private val ThumbnailShape = RoundedCornerShape(12.dp)
val VideoCardWidth = 208.dp

/**
 * The picture carries the focus frame; the text sits on the page below it.
 * [width] is also the size the thumbnail is downloaded for.
 */
@Composable
fun VideoCard(
    item: VideoItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = VideoCardWidth,
    showAuthor: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    FocusTile(onClick, modifier.width(width)) { focused ->
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(ThumbnailShape)
                    .background(colors.surfaceVariant)
                    .then(if (focused) Modifier.focusFrame(ThumbnailShape) else Modifier),
            ) {
                Icon(Icons.Default.PlayArrow, null, tint = colors.onSurfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.align(Alignment.Center).size(36.dp))
                RemoteImage(item.imageUrl, width, Modifier.fillMaxSize())
                when (item.state) {
                    VideoItem.State.Locked -> Badge("По подписке", Icons.Default.Lock)
                    VideoItem.State.Processing -> Badge("Обрабатывается")
                    VideoItem.State.Ready -> {
                        val label = item.live?.viewers ?: item.duration
                        if (label.isNotEmpty()) Badge(label)
                    }
                }
                if (item.live != null) LiveBadge(Modifier.align(Alignment.TopStart).padding(8.dp))
                if (item.isPinned) Text("Закреплено", style = MaterialTheme.typography.labelSmall,
                    color = colors.onPrimary,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                        .background(colors.primary, RoundedCornerShape(5.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp))
                if (item.progress > 0f) WatchedBar(item.progress)
            }
            // One height for every card, whether its title takes one line or two.
            Column(Modifier.height(56.dp).padding(horizontal = 2.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(item.title, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold,
                    color = if (focused) colors.onSurface else colors.onSurface.copy(alpha = 0.82f),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                val detail = when {
                    item.live != null -> listOf(if (showAuthor) item.author else "", item.live.elapsed)
                        .filter { it.isNotEmpty() }.joinToString(" · ")
                    item.remaining.isNotEmpty() -> item.remaining
                    showAuthor && item.date.isNotEmpty() -> "${item.author} · ${item.date}"
                    showAuthor -> item.author
                    else -> item.date
                }
                Text(detail, fontSize = 12.sp, lineHeight = 16.sp, color = colors.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Last tile of an author's row. */
@Composable
fun MoreCard(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, width: Dp = VideoCardWidth) {
    val colors = MaterialTheme.colorScheme
    FocusTile(onClick, modifier.width(width)) { focused ->
        Column(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(ThumbnailShape)
                .background(if (focused) colors.surfaceVariant else colors.surface)
                .then(if (focused) Modifier.focusFrame(ThumbnailShape) else Modifier),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = colors.primary, modifier = Modifier.size(26.dp))
            Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun AuthorTile(
    name: String,
    avatarUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isLive: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    FocusTile(onClick, modifier.width(96.dp)) { focused ->
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()) {
            Box {
                AuthorAvatar(name, avatarUrl, if (focused) Modifier.focusFrame(CircleShape) else Modifier, size = 80.dp)
                if (isLive) LiveBadge(Modifier.align(Alignment.BottomCenter).offset(y = 4.dp), compact = true)
            }
            Text(name, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium,
                color = if (focused) colors.onSurface else colors.onSurfaceVariant,
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A click target without its own background; scales on focus, on the render thread. */
@Composable
private fun FocusTile(onClick: () -> Unit, modifier: Modifier, content: @Composable (focused: Boolean) -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val text = MaterialTheme.colorScheme.onSurface
    Surface(
        onClick = onClick,
        modifier = modifier,
        interactionSource = interactions,
        shape = ClickableSurfaceDefaults.shape(RectangleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent, contentColor = text,
            focusedContainerColor = Color.Transparent, focusedContentColor = text,
            pressedContainerColor = Color.Transparent, pressedContentColor = text,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f, pressedScale = 1.02f),
    ) { content(focused) }
}

private fun Modifier.focusFrame(shape: androidx.compose.ui.graphics.Shape) = border(2.5.dp, Color.White, shape)

@Composable
private fun BoxScope.WatchedBar(progress: Float) {
    val accent = MaterialTheme.colorScheme.primary
    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.Black.copy(alpha = 0.55f))) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0.02f, 1f)).height(4.dp).background(accent))
    }
}

@Composable
private fun BoxScope.Badge(label: String, icon: ImageVector? = null) {
    Row(
        Modifier.align(Alignment.BottomEnd).padding(8.dp)
            .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(5.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = Color.White, modifier = Modifier.size(12.dp))
        Text(label, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
    }
}
