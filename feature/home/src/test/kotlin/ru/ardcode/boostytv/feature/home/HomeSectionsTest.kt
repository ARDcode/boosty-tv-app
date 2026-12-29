package ru.ardcode.boostytv.feature.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ardcode.boostytv.core.domain.repository.WatchHistory
import ru.ardcode.boostytv.core.domain.repository.WatchedVideo
import ru.ardcode.boostytv.core.domain.usecase.BlogPosts
import ru.ardcode.boostytv.core.domain.usecase.HomeFeed
import ru.ardcode.boostytv.core.model.Blog
import ru.ardcode.boostytv.core.model.ContentBlock
import ru.ardcode.boostytv.core.model.LiveStream
import ru.ardcode.boostytv.core.model.Post
import ru.ardcode.boostytv.core.model.VideoSource
import ru.ardcode.boostytv.core.model.ViewedHere
import ru.ardcode.boostytv.core.ui.component.VideoItem

class HomeSectionsTest {
    private fun blog(id: String) = Blog(id, "Канал $id", "Автор $id", null, null, 0, 0, true, false, null)
    private fun post(id: String, site: Int? = null) = Post(id, 0, id, "a", "A", 0, true, false, false, false, null,
        listOf(ContentBlock.Video("v", null, null, 600, null, null, null, null, site,
            listOf(VideoSource(VideoSource.Kind.Progressive, "https://x/v.mp4", 5, "high")), true)), emptyList())
    private val watched = WatchedVideo("1", "v", "a", "Первое", "A", null, 300_000, 600_000, 1)

    /** [video] is unfinished here, the [finished] ones were seen to the end; the site then had no position for any. */
    private fun history(video: WatchedVideo, vararg finished: String) = WatchHistory(listOf(video),
        finished.associateWith { ViewedHere(null, 0, 1) } + (video.postId to ViewedHere(video.fraction, 0, video.watchedAt)))

    @Test fun `started videos come first and mark their cards everywhere`() {
        val feed = HomeFeed(true, listOf(BlogPosts(blog("a"), listOf(post("1"), post("2")))),
            latest = listOf(post("1")), authors = listOf(blog("a"), blog("b")))
        val sections = homeSections(feed, history(watched))
        assertEquals(listOf("continue", "latest", "authors", "author:a"), sections.map { it.id })
        sections.filterIsInstance<HomeSection.Videos>().forEach {
            assertEquals(0.5f, it.items.first().progress, 0f)
        }
    }

    @Test fun `a started video is dated by its record, or by the feed when the record is old`() {
        val feed = HomeFeed(true, listOf(BlogPosts(blog("a"), listOf(post("1").copy(publishedAt = 1_600_000_000)))),
            authors = listOf(blog("a")))
        fun date(video: WatchedVideo) = (homeSections(feed, history(video)).first() as HomeSection.Videos).items.single().date
        assertTrue(date(watched).endsWith("2020"))
        assertTrue(date(watched.copy(publishedAt = 1_700_000_000)).endsWith("2023"))
        assertEquals("", date(watched.copy(postId = "not in the feed")))
    }

    @Test fun `finished videos are marked in every row, except one being watched again`() {
        val feed = HomeFeed(true, listOf(BlogPosts(blog("a"), listOf(post("1"), post("2"), post("3")))),
            latest = listOf(post("2")), authors = listOf(blog("a")))
        val rows = homeSections(feed, history(watched, "1", "2"))
            .filterIsInstance<HomeSection.Videos>().associate { row -> row.id to row.items.filter { it.isFinished }.map { it.postId } }
        assertEquals(mapOf("continue" to emptyList(), "latest" to listOf("2"), "author:a" to listOf("2")), rows)
    }

    @Test fun `a video watched on the site later follows the site, and leaves the row once finished`() {
        fun sections(site: Int, loadedAt: Long) = homeSections(
            HomeFeed(true, listOf(BlogPosts(blog("a"), listOf(post("1", site)))), authors = listOf(blog("a"))),
            history(watched), loadedAt = loadedAt).filterIsInstance<HomeSection.Videos>()
            .associate { row -> row.id to row.items.map { it.progress to it.isFinished } }
        fun both(progress: Float) = listOf("continue", "author:a").associateWith { listOf(progress to false) }
        assertEquals(both(0.5f), sections(site = 0, loadedAt = 2))
        assertEquals(both(0.75f), sections(site = 450, loadedAt = 2))
        assertEquals("This page is older than the record", both(0.5f), sections(site = 450, loadedAt = 1))
        assertEquals(mapOf("author:a" to listOf(0f to true)), sections(site = 600, loadedAt = 2))
    }

    @Test fun `optional rows are left out when they have nothing to say`() {
        val feed = HomeFeed(true, listOf(BlogPosts(blog("a"), listOf(post("1")))), authors = listOf(blog("a")))
        assertEquals(listOf("author:a"), homeSections(feed, WatchHistory()).map { it.id })
    }

    @Test fun `broadcasts open the page and mark their authors`() {
        val feed = HomeFeed(true, listOf(BlogPosts(blog("a"), listOf(post("1")))), authors = listOf(blog("a"), blog("b")))
        val live = LiveStream("b", "Стрим", true, false, null, 121, null, emptyList())
        val sections = homeSections(feed, history(watched), listOf(live))
        assertEquals(listOf("live", "continue", "authors", "author:a"), sections.map { it.id })
        val card = (sections.first() as HomeSection.Videos).items.single()
        assertEquals("Автор b", card.author)
        assertEquals("121 зритель", card.live?.viewers)
        assertEquals(VideoItem.State.Locked, card.state)
        val authors = sections.filterIsInstance<HomeSection.Authors>().single().items
        assertEquals(listOf("b" to true, "a" to false), authors.map { it.blogUrl to it.isLive })
    }
}
