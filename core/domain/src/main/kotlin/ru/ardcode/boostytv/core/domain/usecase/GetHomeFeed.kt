package ru.ardcode.boostytv.core.domain.usecase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import ru.ardcode.boostytv.core.domain.repository.BlogRepository
import ru.ardcode.boostytv.core.domain.repository.FeedRepository
import ru.ardcode.boostytv.core.model.Blog
import ru.ardcode.boostytv.core.model.Post

data class BlogPosts(val blog: Blog, val posts: List<Post>)

data class HomeFeed(
    val hasSubscriptions: Boolean,
    val rows: List<BlogPosts>,
    /** Newest videos across all authors; empty when Boosty's feed is unavailable. */
    val latest: List<Post> = emptyList(),
    /** Every author the viewer follows, including those without videos yet. */
    val authors: List<Blog> = emptyList(),
    /** False while further authors are still loading. */
    val isComplete: Boolean = true,
)

/** A failed author may be omitted, but a complete outage must remain retryable. */
class GetHomeFeed(
    private val feeds: FeedRepository,
    private val blogs: BlogRepository,
) {
    suspend operator fun invoke(): HomeFeed = stream().last()

    /**
     * Emits as soon as the first author is ready instead of waiting for all of
     * them. Rows are only ever appended, in subscription order, so nothing on
     * screen moves while the rest arrive.
     *
     * @param onAuthors called once the subscriptions are known, before any row.
     */
    fun stream(onAuthors: (List<Blog>) -> Unit = {}): Flow<HomeFeed> = channelFlow {
        val latest = async { latestVideos() }
        val subscriptions = feeds.subscriptions()
        val authors = subscriptions.map { it.blog }
        onAuthors(authors)
        if (subscriptions.isEmpty()) {
            latest.cancel()
            send(HomeFeed(hasSubscriptions = false, rows = emptyList()))
            return@channelFlow
        }

        val requests = Semaphore(PARALLEL_REQUESTS)
        val pending = subscriptions.map { subscription ->
            async {
                requests.withPermit {
                    try {
                        Result.success(BlogPosts(subscription.blog, blogs.recentPosts(subscription.blog.url)))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                }
            }
        }
        val newest = latest.await()
        val rows = mutableListOf<BlogPosts>()
        var failure: Throwable? = null
        var succeeded = false
        pending.forEachIndexed { index, request ->
            val result = request.await()
            val row = result.getOrNull()
            succeeded = succeeded || result.isSuccess
            failure = failure ?: result.exceptionOrNull()
            if (row != null && row.posts.isNotEmpty()) rows += row
            if (index == pending.lastIndex) {
                if (!succeeded) throw requireNotNull(failure)
                send(HomeFeed(true, rows.toList(), newest, authors))
            } else if (row != null && row.posts.isNotEmpty()) {
                send(HomeFeed(true, rows.toList(), newest, authors, isComplete = false))
            }
        }
    }

    /** Optional: the page must not wait long, or fail, because of it. */
    private suspend fun latestVideos(): List<Post> {
        val found = mutableListOf<Post>()
        withTimeoutOrNull(LATEST_TIMEOUT_MS) {
            try {
                var cursor: String? = null
                // Text posts are skipped, so one page may hold only a few videos.
                repeat(LATEST_PAGES) {
                    val page = feeds.feedPage(cursor)
                    found += page.items
                    cursor = page.nextCursor
                    if (found.size >= LATEST_ENOUGH || page.isLast || cursor == null) return@withTimeoutOrNull
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Whatever has arrived is still worth showing.
            }
        }
        return found.distinctBy { it.id }
    }

    private companion object {
        const val PARALLEL_REQUESTS = 4
        const val LATEST_TIMEOUT_MS = 4_000L
        const val LATEST_PAGES = 2
        const val LATEST_ENOUGH = 12
    }
}
