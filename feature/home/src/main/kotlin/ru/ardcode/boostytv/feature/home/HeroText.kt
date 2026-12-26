package ru.ardcode.boostytv.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import ru.ardcode.boostytv.core.ui.component.LiveBadge
import ru.ardcode.boostytv.core.ui.component.VideoItem

/** Describes the focused card in full: its own title is cut to two short lines. */
@Composable
internal fun HeroText(item: () -> VideoItem?, modifier: Modifier = Modifier) {
    val video = item() ?: return
    val colors = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (video.live != null) LiveBadge()
            Text(video.author, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold,
                color = colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(video.title, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        val details = listOf(
            video.date, video.duration, video.remaining,
            video.live?.elapsed.orEmpty().replaceFirstChar { it.uppercase() }, video.live?.viewers.orEmpty(),
            when (video.state) {
                VideoItem.State.Locked -> "Доступно по подписке"
                VideoItem.State.Processing -> "Видео обрабатывается"
                VideoItem.State.Ready -> ""
            },
        ).filter { it.isNotEmpty() }
        if (details.isNotEmpty()) Text(details.joinToString("  ·  "), fontSize = 14.sp, lineHeight = 18.sp,
            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
