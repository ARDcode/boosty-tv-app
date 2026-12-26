package ru.ardcode.boostytv.core.data.repository

import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import ru.ardcode.boostytv.core.network.BoostyApi
import ru.ardcode.boostytv.core.network.dto.LiveStreamDto

class DefaultLiveRepositoryTest {
    private val api = mockk<BoostyApi>()
    private val repository = DefaultLiveRepository(api)

    @Test fun `no broadcast is an answer, a server failure is not`() = runTest {
        coEvery { api.getLiveStream("a") } returns Response.success<LiveStreamDto>(204, null)
        assertNull(repository.stream("a"))
        coEvery { api.getLiveStream("a") } returns Response.error(404, "".toResponseBody())
        assertNull(repository.stream("a"))
        coEvery { api.getLiveStream("a") } returns Response.error(500, "".toResponseBody())
        assertTrue(runCatching { repository.stream("a") }.exceptionOrNull() is HttpException)
        coEvery { api.getLiveStream("a") } returns Response.success(LiveStreamDto(title = "Эфир", isOnline = true))
        assertEquals("a" to "Эфир", repository.stream("a")?.let { it.blogUrl to it.title })
    }
}
