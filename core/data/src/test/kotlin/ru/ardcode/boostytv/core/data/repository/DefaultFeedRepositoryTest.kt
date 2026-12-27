package ru.ardcode.boostytv.core.data.repository

import ru.ardcode.boostytv.core.network.BoostyApi
import ru.ardcode.boostytv.core.network.dto.FeedResponse
import ru.ardcode.boostytv.core.network.dto.PagedResponse
import ru.ardcode.boostytv.core.network.dto.UserSubscriptionDto
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultFeedRepositoryTest {
    private val api = mockk<BoostyApi>()
    private val json = Json { ignoreUnknownKeys = true }
    private val repository = DefaultFeedRepository(api, json)
    private fun page(slugs: List<String>, cursor: String?, last: Boolean = false) =
        json.decodeFromString<PagedResponse<UserSubscriptionDto>>("""
            {"data":[${slugs.joinToString { """{"blog":{"blogUrl":"$it"}}""" }}],
             "extra":{"offset":${cursor?.let { "\"$it\"" } ?: "null"},"isLast":$last}}
        """.trimIndent())

    @Test fun `subscriptions follow opaque cursors and deduplicate authors`() = runTest {
        coEvery { api.getSubscriptions(limit = 100, offset = null) } returns page(listOf("a"), "opaque:20")
        coEvery { api.getSubscriptions(limit = 100, offset = "opaque:20") } returns page(listOf("a", "b"), null, true)
        assertEquals(listOf("a", "b"), repository.subscriptions(100).map { it.blog.url })
        coVerify(exactly = 2) { api.getSubscriptions(any(), any(), any()) }
    }

    @Test(expected = IllegalStateException::class)
    fun `repeated subscriptions cursor terminates with an error`() = runTest {
        coEvery { api.getSubscriptions(limit = 100, offset = any()) } returns page(listOf("a"), "same")
        repository.subscriptions(100)
        Unit
    }

    /** Field layout of a real answer from 2026-12-27; the values are made up. */
    @Test fun `the feed is read from its own envelope and names authors by user`() = runTest {
        coEvery { api.getFeed(any(), any(), any()) } returns json.decodeFromString<FeedResponse>("""
            {"data":{"counters":{"newNotAllowedPosts":0},"blogs":[{"blogUrl":"author","isSubscribed":true}],"posts":[
              {"id":"text","title":"Без видео","hasAccess":true,"user":{"blogUrl":"author","name":"Автор"},"data":[{"type":"text","content":"x"}]},
              {"id":"video","title":"С видео","hasAccess":true,"publishTime":5,"user":{"id":1,"blogUrl":"author","name":"Автор"},
               "data":[{"type":"ok_video","id":"v","duration":60,"playerUrls":[{"type":"hls","url":"https://x/v.m3u8"}]}]}]},
             "extra":{"offset":"5:1","isLast":false}}""")
        val page = repository.feedPage(null)
        assertEquals("5:1", page.nextCursor)
        val post = page.items.single()
        assertEquals(listOf("video", "author", "Автор"), listOf(post.id, post.blogUrl, post.blogTitle))
    }
}
