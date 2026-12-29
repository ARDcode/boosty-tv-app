package ru.ardcode.boostytv.feature.player

import ru.ardcode.boostytv.core.domain.repository.BlogRepository
import ru.ardcode.boostytv.core.domain.repository.LiveRepository
import ru.ardcode.boostytv.core.domain.repository.PlaybackProgressRepository
import ru.ardcode.boostytv.core.domain.repository.WatchHistory
import ru.ardcode.boostytv.core.model.ContentBlock
import ru.ardcode.boostytv.core.model.LiveStream
import ru.ardcode.boostytv.core.model.Post
import ru.ardcode.boostytv.core.model.VideoSource
import ru.ardcode.boostytv.core.model.ViewedHere
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PlayerViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val blogs = mockk<BlogRepository>()
    private val progress = mockk<PlaybackProgressRepository>(relaxed = true) {
        every { history } returns flowOf(WatchHistory(viewed = mapOf("seen" to ViewedHere(null, 0, 1))))
    }
    private val lives = mockk<LiveRepository>()

    @Before fun setup() { Dispatchers.setMain(dispatcher) }
    @After fun tearDown() { Dispatchers.resetMain() }

    private fun post(id: String, siteSeconds: Int? = null): Post {
        val video = ContentBlock.Video("video-$id", null, null, 60, null, null, null, null, siteSeconds,
            listOf(VideoSource(VideoSource.Kind.Progressive, "https://cdn.example/$id.mp4", 5, "high")), true)
        return Post(id, 0, id, "blog", "Blog", 0, true, false, false, false, null, listOf(video), emptyList())
    }

    @Test fun `a delayed previous load cannot replace the new video or its progress key`() = runTest(dispatcher) {
        coEvery { blogs.post("blog", "old") } coAnswers {
            withContext(NonCancellable) { delay(100) }
            post("old")
        }
        coEvery { blogs.post("blog", "new") } returns post("new")
        val model = PlayerViewModel(blogs, progress, lives)
        model.load("blog", "old")
        runCurrent()
        model.load("blog", "new")
        advanceUntilIdle()
        assertEquals("new", (model.state.value as PlayerUiState.Ready).title)
        model.onProgress(model.state.value as PlayerUiState.Ready, 20_000, 120_000)
        advanceUntilIdle()
        coVerify { progress.save("new", "video-new", 20_000, 120_000) }
        coVerify(exactly = 0) { progress.save("new", "video-old", any(), any()) }
    }

    @Test fun `queued progress keeps the identity of the video that reported it`() = runTest(dispatcher) {
        coEvery { blogs.post("blog", any()) } answers { post(secondArg()) }
        val model = PlayerViewModel(blogs, progress, lives)
        model.load("blog", "old")
        advanceUntilIdle()
        val old = model.state.value as PlayerUiState.Ready
        model.onProgress(old, 20_000, 120_000)
        model.onPlaybackEnded(old)
        model.load("blog", "new")
        advanceUntilIdle()
        coVerify { progress.save("old", "video-old", 20_000, 120_000) }
        coVerify { progress.finish("old", "video-old") }
        coVerify(exactly = 0) { progress.save("new", any(), any(), any()) }
    }

    @Test fun `final callbacks from a disposed player retain its old video identity`() = runTest(dispatcher) {
        coEvery { blogs.post("blog", any()) } answers { post(secondArg()) }
        val model = PlayerViewModel(blogs, progress, lives)
        model.load("blog", "old")
        advanceUntilIdle()
        val disposed = model.state.value as PlayerUiState.Ready
        model.load("blog", "new")
        advanceUntilIdle()
        model.onProgress(disposed, 25_000, 120_000)
        model.onPlaybackEnded(disposed)
        advanceUntilIdle()
        coVerify { progress.save("old", "video-old", 25_000, 120_000) }
        coVerify { progress.finish("old", "video-old") }
        coVerify(exactly = 0) { progress.save("new", any(), any(), any()) }
        coVerify(exactly = 0) { progress.finish("new", any()) }
    }

    @Test fun `a video starts where the site stopped, unless this TV knows better`() = runTest(dispatcher) {
        coEvery { blogs.post("blog", any()) } answers { post(secondArg(), siteSeconds = 30) }
        coEvery { progress.resumePositionMs(any(), any()) } returns 0
        coEvery { progress.resumePositionMs("started", any()) } returns 20_000
        val model = PlayerViewModel(blogs, progress, lives)
        val starts = listOf("new", "started", "seen").map {
            model.load("blog", it)
            advanceUntilIdle()
            (model.state.value as PlayerUiState.Ready).startPositionMs
        }
        assertEquals(listOf(30_000L, 20_000L, 0L), starts)
        // The repository compares the two before it is asked where to resume.
        coVerifyOrder {
            progress.remember(match { it.postId == "started" }, 30)
            progress.resumePositionMs("started", "video-started")
        }
    }

    @Test fun `cancelling a load does not produce a failure screen`() = runTest(dispatcher) {
        coEvery { blogs.post("blog", "post") } throws CancellationException()
        val model = PlayerViewModel(blogs, progress, lives)
        model.load("blog", "post")
        advanceUntilIdle()
        assertEquals(PlayerUiState.Loading, model.state.value)
    }

    @Test fun `a broadcast plays from its live links and leaves no history`() = runTest(dispatcher) {
        val source = VideoSource(VideoSource.Kind.Hls, "https://x/live.m3u8", 0, "hls_live")
        val stream = LiveStream("blog", "Стрим", true, true, null, 5, null, listOf(source))
        coEvery { lives.stream("blog") } returns stream
        coEvery { blogs.blog("blog") } throws java.io.IOException("the caption is optional")
        val model = PlayerViewModel(blogs, progress, lives)
        model.load("blog", LiveStream.POST_ID)
        advanceUntilIdle()
        val ready = model.state.value as PlayerUiState.Ready
        assertEquals(listOf(source), ready.candidates)
        assertEquals(true, ready.isLive)
        model.onProgress(ready, 60_000, 600_000)
        model.onPlaybackEnded(ready)
        advanceUntilIdle()
        coVerify(exactly = 0) { progress.remember(any(), any()) }
        coVerify(exactly = 0) { progress.save(any(), any(), any(), any()) }

        coEvery { lives.stream("blog") } returns stream.copy(hasAccess = false, sources = emptyList())
        model.load("blog", LiveStream.POST_ID)
        advanceUntilIdle()
        assertEquals(PlayerUiState.Locked("Стрим", isLive = true), model.state.value)

        coEvery { lives.stream("blog") } returns stream.copy(isOnline = false)
        model.load("blog", LiveStream.POST_ID)
        advanceUntilIdle()
        assertEquals("Эфир закончился", (model.state.value as PlayerUiState.Unplayable).title)
    }
}
