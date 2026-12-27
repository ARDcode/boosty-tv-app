package ru.ardcode.boostytv.feature.blog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import ru.ardcode.boostytv.core.model.Blog
import ru.ardcode.boostytv.core.ui.component.AuthorAvatar
import ru.ardcode.boostytv.core.ui.component.LiveBadge
import ru.ardcode.boostytv.core.ui.component.counted
import ru.ardcode.boostytv.core.ui.image.RemoteImage

private val CoverHeight = 108.dp
private val CoverWidth = 864.dp
private val AvatarSize = 100.dp
private val AvatarRing = 5.dp

/** Null while the page loads: nearly every channel has a cover, so its place is kept. */
internal fun blogHeaderHeight(blog: Blog?): Dp = if (blog.hasCover) 188.dp else 132.dp

private val Blog?.hasCover: Boolean get() = this == null || !coverUrl.isNullOrBlank()

/**
 * The cover is a banner of its own and the text stays off it: covers come in
 * any colour and often carry text themselves.
 */
@Composable
internal fun BlogHeader(blog: Blog?, blogUrl: String, isLive: Boolean, modifier: Modifier = Modifier) {
    val name = blog?.ownerName?.takeIf { it.isNotBlank() }
        ?: blog?.title?.takeIf { it.isNotBlank() } ?: blogUrl
    Box(modifier.fillMaxWidth().height(blogHeaderHeight(blog))) {
        if (blog.hasCover) {
            Cover(blog?.coverUrl)
            AuthorAvatar(name, blog?.avatarUrl, size = AvatarSize, modifier = Modifier.offset(x = 16.dp, y = 66.dp)
                .background(MaterialTheme.colorScheme.background, CircleShape).padding(AvatarRing))
            BlogText(blog, name, isLive, compact = true, Modifier.padding(start = 142.dp, top = CoverHeight + 8.dp))
        } else Row(Modifier.fillMaxSize().padding(top = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
            AuthorAvatar(name, blog?.avatarUrl, size = 96.dp)
            BlogText(blog, name, isLive, compact = false)
        }
    }
}

/** Covers are about 8:1, and so is this place: they are shown whole. */
@Composable
private fun Cover(url: String?) {
    Box(Modifier.fillMaxWidth().height(CoverHeight).clip(RoundedCornerShape(14.dp))
        .background(MaterialTheme.colorScheme.surface)) {
        RemoteImage(url, CoverWidth, Modifier.fillMaxSize())
        // A white cover would glare on a dark page in a dark room.
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.18f)))
    }
}

@Composable
private fun BlogText(blog: Blog?, name: String, isLive: Boolean, compact: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(name, fontSize = if (compact) 26.sp else 32.sp, lineHeight = if (compact) 30.sp else 38.sp,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).semantics { heading() })
            if (isLive) LiveBadge()
        }
        val title = blog?.title.orEmpty()
        if (title.isNotBlank() && title != name) Text(title, fontSize = if (compact) 15.sp else 16.sp,
            lineHeight = if (compact) 20.sp else 21.sp, color = colors.onSurface.copy(alpha = 0.85f),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (blog != null) {
            val details = listOfNotNull(
                "Вы подписаны".takeIf { blog.isSubscribed },
                counted(blog.subscriberCount, "подписчик", "подписчика", "подписчиков"),
                counted(blog.postCount, "публикация", "публикации", "публикаций"),
            )
            Text(details.joinToString("  ·  "), fontSize = 14.sp, lineHeight = 18.sp, color = colors.onSurfaceVariant)
        }
    }
}
