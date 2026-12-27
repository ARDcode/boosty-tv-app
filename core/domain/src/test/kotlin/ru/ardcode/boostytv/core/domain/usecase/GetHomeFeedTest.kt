package ru.ardcode.boostytv.core.domain.usecase

import ru.ardcode.boostytv.core.domain.repository.BlogTag
import ru.ardcode.boostytv.core.domain.repository.BlogRepository
import ru.ardcode.boostytv.core.domain.repository.FeedRepository
import ru.ardcode.boostytv.core.model.Blog
import ru.ardcode.boostytv.core.model.Page
import ru.ardcode.boostytv.core.model.Post
import ru.ardcode.boostytv.core.model.Subscription
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class GetHomeFeedTest {
    private fun blog(id: String) = Blog(id, id, id, null, null, 0, 0, true, false, null)
    private fun post(id: String) = Post(id, 0, id, id, id, 0, true, false, false, false, null, emptyList(), emptyList())

    private fun loader(
        count: Int,
        feed: suspend (String?) -> Page<Post> = { error("unused") },
        fetch: suspend (String) -> List<Post>,
    ): GetHomeFeed {
        val feeds = object : FeedRepository {
            override suspend fun subscriptions(limit: Int) = (1..count).map {
                Subscription(blog(it.toString()), null, null)
            }
            override suspend fun feedPage(cursor: String?): Page<Post> = feed(cursor)
        }
        val blogs = object : BlogRepository {
            override suspend fun recentPosts(blogUrl: String, limit: Int) = fetch(blogUrl)
            override suspend fun blog(blogUrl: String): Blog = error("unused")
            override suspend fun post(blogUrl: String, postId: String): Post = error("unused")
            override suspend fun tags(blogUrl: String): List<BlogTag> = emptyList()
            override suspend fun postsPage(blogUrl: String, cursor: String?, query: String, tagId: Long?): Page<Post> = error("unused")
        }
        return GetHomeFeed(feeds, blogs)
    }

    @Test fun `no subscriptions differs from authors with no videos`() = runTest {
        assertFalse(loader(0) { error("unused") }().hasSubscriptions)
        val empty = loader(2) { emptyList() }()
        assertTrue(empty.hasSubscriptions)
        assertTrue(empty.rows.isEmpty())
    }

    @Test fun `complete outage propagates so the screen can offer a retry`() = runTest {
        val failure = runCatching { loader(3) { throw IOException("offline") }() }.exceptionOrNull()
        assertTrue(failure is IOException)
    }

    @Test fun `one failed author does not hide successful rows`() = runTest {
        val feed = loader(3) { if (it == "2") throw IOException() else listOf(post(it)) }()
        assertEquals(listOf("1", "3"), feed.rows.map { it.blog.url })
    }

    @Test fun `cancellation propagates instead of becoming an empty feed`() = runTest {
        val failure = runCatching { loader(3) { throw CancellationException("cancelled") }() }.exceptionOrNull()
        assertTrue(failure is CancellationException)
    }

    @Test fun `all authors are loaded with at most four requests in flight`() = runTest {
        var active = 0
        var peak = 0
        val feed = loader(25) {
            active++
            peak = maxOf(peak, active)
            delay(10)
            active--
            listOf(post(it))
        }()
        assertEquals(25, feed.rows.size)
        assertEquals(4, peak)
    }

    @Test fun `ready authors are emitted in order without waiting for slow ones`() = runTest {
        val emissions = loader(4) {
            // The second author answers last, the third fails.
            delay(if (it == "2") 1_000 else 10)
            if (it == "3") throw IOException()
            listOf(post(it))
        }.stream().toList()
        assertEquals(listOf(listOf("1"), listOf("1", "2"), listOf("1", "2", "4")),
            emissions.map { feed -> feed.rows.map { it.blog.url } })
        assertEquals(listOf(false, false, true), emissions.map { it.isComplete })
    }

    @Test fun `newest videos are gathered over pages and survive a failure of the next one`() = runTest {
        fun page(ids: IntRange, next: String?) = Page(ids.map { post("v$it") }, next, next == null)
        val two = loader(1, feed = { if (it == null) page(1..3, "next") else page(3..5, "more") }) { listOf(post(it)) }()
        assertEquals((1..5).map { "v$it" }, two.latest.map { it.id })
        val broken = loader(1, feed = { if (it == null) page(1..3, "next") else throw IOException() }) { listOf(post(it)) }()
        assertEquals(3, broken.latest.size)
    }
}
