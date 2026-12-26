package ru.ardcode.boostytv.core.domain.usecase

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ardcode.boostytv.core.domain.repository.LiveRepository
import ru.ardcode.boostytv.core.model.LiveStream
import java.io.IOException

class GetLiveStreamsTest {
    private fun stream(url: String, viewers: Int?, online: Boolean = true) =
        LiveStream(url, url, online, true, null, viewers, null, emptyList())

    @Test fun `only broadcasts on air are returned, most watched first`() = runTest {
        val streams = mapOf("a" to stream("a", 5), "b" to stream("b", 90), "soon" to stream("soon", 500, online = false),
            "quiet" to stream("quiet", null))
        val lives = GetLiveStreams(object : LiveRepository {
            override suspend fun stream(blogUrl: String) = if (blogUrl == "broken") throw IOException() else streams[blogUrl]
        })
        assertEquals(listOf("b", "a", "quiet"), lives(listOf("a", "broken", "quiet", "soon", "none", "b", "a")).map { it.blogUrl })
    }

    @Test fun `requests are limited`() = runTest {
        var active = 0
        var peak = 0
        val lives = GetLiveStreams(object : LiveRepository {
            override suspend fun stream(blogUrl: String): LiveStream? {
                peak = maxOf(peak, ++active)
                delay(10)
                active--
                return null
            }
        })
        assertTrue(lives((1..40).map { it.toString() }).isEmpty())
        assertEquals(6, peak)
    }
}
