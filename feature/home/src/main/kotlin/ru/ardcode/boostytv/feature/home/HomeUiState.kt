package ru.ardcode.boostytv.feature.home

import androidx.compose.runtime.Immutable
import ru.ardcode.boostytv.core.domain.repository.WatchHistory
import ru.ardcode.boostytv.core.domain.repository.WatchedVideo
import ru.ardcode.boostytv.core.domain.usecase.HomeFeed
import ru.ardcode.boostytv.core.model.Blog
import ru.ardcode.boostytv.core.model.LiveStream
import ru.ardcode.boostytv.core.model.Post
import ru.ardcode.boostytv.core.ui.component.VideoItem
import ru.ardcode.boostytv.core.ui.component.formatDuration
import ru.ardcode.boostytv.core.ui.component.formatPublished
import ru.ardcode.boostytv.core.ui.component.toVideoItem
import ru.ardcode.boostytv.core.ui.component.withHistory

enum class RefreshState { Idle, Running, Failed }

@Immutable
data class AuthorItem(val blogUrl: String, val name: String, val avatarUrl: String?, val isLive: Boolean = false)

@Immutable
sealed interface HomeSection {
    val id: String

    data class Videos(
        override val id: String,
        val title: String,
        val items: List<VideoItem>,
        /** Set for an author's own row, which links to their page. */
        val author: AuthorItem? = null,
    ) : HomeSection

    data class Authors(val items: List<AuthorItem>) : HomeSection {
        override val id: String get() = "authors"
    }
}

@Immutable
sealed interface HomeUiState {
    data object Loading : HomeUiState
    data class Error(val message: String) : HomeUiState
    data object NoSubscriptions : HomeUiState
    data class Content(
        val sections: List<HomeSection>,
        val isComplete: Boolean = true,
        val refresh: RefreshState = RefreshState.Idle,
    ) : HomeUiState
}

internal const val LIVE_SECTION = "live"
internal const val AUTHOR_SECTION = "author:"

internal fun homeSections(
    feed: HomeFeed,
    history: WatchHistory,
    lives: List<LiveStream> = emptyList(),
    /** When the feed was requested. */
    loadedAt: Long = System.currentTimeMillis(),
): List<HomeSection> = buildList {
    val onAir = lives.mapTo(mutableSetOf()) { it.blogUrl }
    fun Blog.item() = AuthorItem(url, ownerName.ifBlank { title }.ifBlank { url }, avatarUrl, url in onAir)
    if (lives.isNotEmpty()) {
        val names = feed.authors.associate { it.url to it.item().name }
        add(HomeSection.Videos(LIVE_SECTION, "Сейчас в эфире", lives.map { it.toVideoItem(names[it.blogUrl] ?: it.blogUrl) }))
    }
    fun Post.item() = toVideoItem(loadedAt = loadedAt).withHistory(history.viewed[id])
    fun List<Post>.items() = map { it.item() }
    val posts = (feed.latest + feed.rows.flatMap { it.posts }).associateBy { it.id }
    // The feed knows when one of them was watched further, or to the end, on the site.
    val started = history.unfinished.distinctBy { it.postId }
        .map { it.toVideoItem(posts[it.postId]?.publishedAt ?: 0, posts[it.postId]?.item()) }
        .filterNot { it.isFinished }
    if (started.isNotEmpty()) add(HomeSection.Videos("continue", "Продолжить просмотр", started))
    if (feed.latest.isNotEmpty()) add(HomeSection.Videos("latest", "Новое", feed.latest.items()))
    // With a single author this row would only repeat the one below it.
    if (feed.authors.size > 1) add(HomeSection.Authors(feed.authors.map { it.item() }.sortedByDescending { it.isLive }))
    feed.rows.forEach { row ->
        val author = row.blog.item()
        add(HomeSection.Videos(AUTHOR_SECTION + row.blog.url, author.name, row.posts.items(), author))
    }
}

/** Videos started in 0.7.2 and earlier were stored without a date: [feedDate] stands in. */
private fun WatchedVideo.toVideoItem(feedDate: Long, inFeed: VideoItem?) = VideoItem(
    postId = postId,
    blogUrl = blogUrl,
    title = title.ifBlank { "Без названия" },
    author = blogTitle,
    imageUrl = previewUrl,
    duration = (durationMs / 1000).toInt().formatDuration(),
    date = formatPublished(publishedAt.takeIf { it > 0 } ?: feedDate, System.currentTimeMillis()),
    progress = inFeed?.progress ?: fraction,
    isFinished = inFeed?.isFinished == true,
)
