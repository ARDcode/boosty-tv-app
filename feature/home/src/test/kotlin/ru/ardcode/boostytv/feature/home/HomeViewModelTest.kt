package ru.ardcode.boostytv.feature.home

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import ru.ardcode.boostytv.core.domain.repository.PlaybackProgressRepository
import ru.ardcode.boostytv.core.domain.repository.WatchHistory
import ru.ardcode.boostytv.core.domain.usecase.BlogPosts
import ru.ardcode.boostytv.core.domain.usecase.GetHomeFeed
import ru.ardcode.boostytv.core.domain.usecase.GetLiveStreams
import ru.ardcode.boostytv.core.domain.usecase.HomeFeed
import ru.ardcode.boostytv.core.model.Blog
import ru.ardcode.boostytv.core.model.LiveStream
import ru.ardcode.boostytv.core.model.Post
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
    private val feeds = mockk<GetHomeFeed>()
    private val lives = mockk<GetLiveStreams>()
    private val progress = mockk<PlaybackProgressRepository> {
        every { history } returns flowOf(WatchHistory())
    }
    private val blog = Blog("a", "a", "a", null, null, 0, 0, true, false, null)
    private val post = Post("1", 0, "1", "a", "a", 0, true, false, false, false, null, emptyList(), emptyList())
    private val feed = HomeFeed(true, listOf(BlogPosts(blog, listOf(post))))

    @Before fun setup() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private suspend inline fun <reified T : HomeUiState> HomeViewModel.await(crossinline test: (T) -> Boolean = { true }): T =
        withTimeout(5_000) { state.first { it is T && test(it) } as T }

    @Test fun `authors that are ready are shown before the rest`() = runBlocking {
        every { feeds.stream(any()) } returns flow { emit(feed.copy(isComplete = false)); kotlinx.coroutines.awaitCancellation() }
        assertFalse(HomeViewModel(feeds, lives, progress).await<HomeUiState.Content>().isComplete)
    }

    @Test fun `a failed refresh keeps the page, a failed first load explains itself`() = runBlocking {
        every { feeds.stream(any()) } returns flow { throw IOException("Unable to resolve host") }
        val message = HomeViewModel(feeds, lives, progress).await<HomeUiState.Error>().message
        assertFalse("Technical text stays out of the screen", "host" in message)

        every { feeds.stream(any()) } returns flowOf(feed)
        val model = HomeViewModel(feeds, lives, progress)
        model.await<HomeUiState.Content>()
        every { feeds.stream(any()) } returns flow { throw IOException() }
        model.refresh()
        assertEquals(1, model.await<HomeUiState.Content> { it.refresh == RefreshState.Failed }.sections.size)
    }

    @Test fun `authors are checked for broadcasts as soon as they are known`() = runBlocking {
        val stream = LiveStream("a", "Стрим", true, true, null, 3, null, emptyList())
        coEvery { lives(listOf("a")) } returns listOf(stream)
        every { feeds.stream(any()) } answers { firstArg<(List<Blog>) -> Unit>()(listOf(blog)); flowOf(feed) }
        val model = HomeViewModel(feeds, lives, progress)
        val watching = launch(Dispatchers.Default) { model.watchLive() }
        model.await<HomeUiState.Content> { it.sections.first().id == LIVE_SECTION }
        watching.cancel()
    }
}
