package ru.ardcode.boostytv.feature.blog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import ru.ardcode.boostytv.core.model.Blog
import ru.ardcode.boostytv.core.ui.component.AuthorAvatar
import ru.ardcode.boostytv.core.ui.component.LiveBadge
import ru.ardcode.boostytv.core.ui.component.counted

internal val BlogHeaderHeight = 132.dp

@Composable
internal fun BlogHeader(blog: Blog?, blogUrl: String, isLive: Boolean, modifier: Modifier = Modifier) {
    val name = blog?.ownerName?.takeIf { it.isNotBlank() }
        ?: blog?.title?.takeIf { it.isNotBlank() } ?: blogUrl
    val colors = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().height(BlogHeaderHeight).padding(top = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
        AuthorAvatar(name, blog?.avatarUrl, size = 96.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(name, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).semantics { heading() })
                if (isLive) LiveBadge()
            }
            val title = blog?.title.orEmpty()
            if (title.isNotBlank() && title != name) Text(title, fontSize = 16.sp, lineHeight = 21.sp,
                color = colors.onSurface.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(0.7f))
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
}
