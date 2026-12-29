package ru.ardcode.boostytv.core.ui.component

import androidx.compose.runtime.Immutable
import ru.ardcode.boostytv.core.model.ContentBlock
import ru.ardcode.boostytv.core.model.LiveStream
import ru.ardcode.boostytv.core.model.Post
import ru.ardcode.boostytv.core.model.ViewedHere
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Everything a card shows, prepared once so that drawing it does no work. */
@Immutable
data class VideoItem(
    val postId: String,
    val blogUrl: String,
    val title: String,
    val author: String,
    val imageUrl: String?,
    val state: State = State.Ready,
    /** "1:05:48", or empty when unknown. */
    val duration: String = "",
    /** "Вчера", "31 авг." or empty. */
    val date: String = "",
    /** 0..1 of the video already watched, on this TV or on the site. */
    val progress: Float = 0f,
    /** Seen to the end, on this TV or on the site, and not being watched again. */
    val isFinished: Boolean = false,
    /** The site's own position and when it was loaded, to compare with what this TV remembers. */
    val siteSeconds: Int = 0,
    val loadedAt: Long = 0,
    val isPinned: Boolean = false,
    /** A broadcast on air now rather than a recording. */
    val live: Live? = null,
) {
    enum class State { Ready, Locked, Processing }

    /** @property viewers "121 зритель"; @property elapsed "в эфире 1 ч 5 мин"; either may be empty. */
    @Immutable
    data class Live(val viewers: String, val elapsed: String)

    /** Unique on a page. A broadcast has no post id of its own. */
    val key: String get() = if (live != null) "$postId:$blogUrl" else postId
}

fun LiveStream.toVideoItem(author: String, now: Long = System.currentTimeMillis()) = VideoItem(
    postId = LiveStream.POST_ID,
    blogUrl = blogUrl,
    title = title.ifBlank { "Прямой эфир" },
    author = author,
    imageUrl = thumbnailUrl,
    state = if (hasAccess) VideoItem.State.Ready else VideoItem.State.Locked,
    live = VideoItem.Live(
        viewers = counted(viewers ?: 0, "зритель", "зрителя", "зрителей").orEmpty(),
        elapsed = startedAt?.let { "в эфире " + formatMinutes((now / 1000 - it).coerceAtLeast(0) / 60) }.orEmpty(),
    ),
)

/** "1 222 621 подписчик", or null for zero: Boosty sends 0 when an author hides the number. */
fun counted(count: Int, one: String, few: String, many: String): String? {
    if (count <= 0) return null
    val word = when {
        count % 100 in 11..14 -> many
        count % 10 == 1 -> one
        count % 10 in 2..4 -> few
        else -> many
    }
    return "${NumberFormat.getIntegerInstance(Locale.forLanguageTag("ru")).format(count)} $word"
}

private fun formatMinutes(minutes: Long): String =
    if (minutes < 60) "$minutes мин" else "${minutes / 60} ч ${minutes % 60} мин"

fun Post.toVideoItem(now: Long = System.currentTimeMillis(), loadedAt: Long = now) = VideoItem(
    postId = id,
    blogUrl = blogUrl,
    title = displayTitle,
    author = blogTitle,
    imageUrl = thumbnailUrl,
    state = when {
        !hasAccess -> VideoItem.State.Locked
        isWaitingVideo -> VideoItem.State.Processing
        else -> VideoItem.State.Ready
    },
    duration = primaryVideo?.duration?.formatDuration().orEmpty(),
    date = formatPublished(publishedAt, now),
    progress = primaryVideo?.takeIf { !it.isFinished }?.watchedFraction ?: 0f,
    isFinished = primaryVideo?.isFinished == true,
    siteSeconds = primaryVideo?.timeCode ?: 0,
    loadedAt = loadedAt,
    isPinned = isPinned,
)

/** What this TV remembers wins over the site, unless the video was watched there later. */
fun VideoItem.withHistory(here: ViewedHere?) = when {
    here == null || here.isOutdated(siteSeconds, loadedAt) -> this
    else -> copy(progress = here.progress ?: 0f, isFinished = here.progress == null)
}

/** Authors often leave the title empty; the first line of the text says more than a stub. */
val Post.displayTitle: String
    get() = title.trim().ifEmpty {
        blocks.asSequence().filterIsInstance<ContentBlock.Text>()
            .flatMap { it.text.lineSequence() }.map { it.trim() }.firstOrNull { it.isNotEmpty() }
            ?.take(120) ?: "Без названия"
    }

/** Seconds to h:mm:ss / m:ss. */
fun Int.formatDuration(): String {
    if (this <= 0) return ""
    val hours = this / 3600
    val minutes = (this % 3600) / 60
    val seconds = this % 60
    return if (hours > 0) "%d:%02d:%02d".format(Locale.ROOT, hours, minutes, seconds)
    else "%d:%02d".format(Locale.ROOT, minutes, seconds)
}

/** Empty when [epochSeconds] is unknown. */
fun formatPublished(epochSeconds: Long, now: Long): String {
    if (epochSeconds <= 0) return ""
    val date = Calendar.getInstance().apply { timeInMillis = epochSeconds * 1000L }
    val today = Calendar.getInstance().apply { timeInMillis = now }
    fun Calendar.isSameDay(other: Calendar) =
        get(Calendar.YEAR) == other.get(Calendar.YEAR) && get(Calendar.DAY_OF_YEAR) == other.get(Calendar.DAY_OF_YEAR)
    if (date.isSameDay(today)) return "Сегодня"
    val yesterday = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    if (date.isSameDay(yesterday)) return "Вчера"
    val pattern = if (date.get(Calendar.YEAR) == today.get(Calendar.YEAR)) "d MMM" else "d MMM yyyy"
    return SimpleDateFormat(pattern, Locale.forLanguageTag("ru")).format(Date(epochSeconds * 1000L))
}
