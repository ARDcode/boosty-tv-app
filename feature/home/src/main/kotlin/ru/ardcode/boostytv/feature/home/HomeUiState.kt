package ru.ardcode.boostytv.feature.home

import androidx.compose.runtime.Immutable
import ru.ardcode.boostytv.core.domain.repository.WatchedVideo
import ru.ardcode.boostytv.core.domain.usecase.HomeFeed
import ru.ardcode.boostytv.core.model.Blog
import ru.ardcode.boostytv.core.model.LiveStream
import ru.ardcode.boostytv.core.model.Post
import ru.ardcode.boostytv.core.ui.component.VideoItem
import ru.ardcode.boostytv.core.ui.component.formatDuration
import ru.ardcode.boostytv.core.ui.component.formatPublished
import ru.ardcode.boostytv.core.ui.component.toVideoItem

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

internal fun homeSections(
    feed: HomeFeed,
    unfinished: List<WatchedVideo>,
    lives: List<LiveStream> = emptyList(),
): List<HomeSection> = buildList {
    val onAir = lives.mapTo(mutableSetOf()) { it.blogUrl }
    fun Blog.item() = AuthorItem(url, ownerName.ifBlank { title }.ifBlank { url }, avatarUrl, url in onAir)
    if (lives.isNotEmpty()) {
        val names = feed.authors.associate { it.url to it.item().name }
        add(HomeSection.Videos(LIVE_SECTION, "Сейчас в эфире", lives.map { it.toVideoItem(names[it.blogUrl] ?: it.blogUrl) }))
    }
    val watched = unfinished.associateBy { it.postId }
    fun List<Post>.items() = map { it.toVideoItem(progress = watched[it.id]?.fraction ?: 0f) }
    if (unfinished.isNotEmpty()) {
        // Videos started in 0.7.2 and earlier were stored without a date.
        val dates = (feed.latest + feed.rows.flatMap { it.posts }).associate { it.id to it.publishedAt }
        add(HomeSection.Videos("continue", "Продолжить просмотр", unfinished.distinctBy { it.postId }
            .map { it.toVideoItem(publishedAt = it.publishedAt.takeIf { date -> date > 0 } ?: dates[it.postId] ?: 0) }))
    }
    if (feed.latest.isNotEmpty()) add(HomeSection.Videos("latest", "Новое", feed.latest.items()))
    // With a single author this row would only repeat the one below it.
    if (feed.authors.size > 1) add(HomeSection.Authors(feed.authors.map { it.item() }.sortedByDescending { it.isLive }))
    feed.rows.forEach { row ->
        val author = row.blog.item()
        add(HomeSection.Videos("author:${row.blog.url}", author.name, row.posts.items(), author))
    }
}

private fun WatchedVideo.toVideoItem(publishedAt: Long) = VideoItem(
    postId = postId,
    blogUrl = blogUrl,
    title = title.ifBlank { "Без названия" },
    author = blogTitle,
    imageUrl = previewUrl,
    duration = (durationMs / 1000).toInt().formatDuration(),
    date = formatPublished(publishedAt, System.currentTimeMillis()),
    progress = fraction,
)
