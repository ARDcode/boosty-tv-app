package ru.ardcode.boostytv.navigation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import ru.ardcode.boostytv.core.domain.repository.BlogRepository
import ru.ardcode.boostytv.core.domain.repository.BlogTag
import ru.ardcode.boostytv.core.domain.repository.LiveRepository
import ru.ardcode.boostytv.core.domain.repository.PlaybackProgressRepository
import ru.ardcode.boostytv.core.domain.repository.WatchHistory
import ru.ardcode.boostytv.core.domain.repository.WatchedVideo
import ru.ardcode.boostytv.core.model.Blog
import ru.ardcode.boostytv.core.model.LiveStream
import ru.ardcode.boostytv.core.model.Page
import ru.ardcode.boostytv.core.model.Post
import ru.ardcode.boostytv.core.ui.theme.BoostyTvTheme
import ru.ardcode.boostytv.feature.blog.BlogScreen
import ru.ardcode.boostytv.feature.blog.BlogViewModel

/** The videos of a channel under a remote: 5 pages of 20, four in a row. */
class BlogGridTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val card = FocusedCard(compose)
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private var opened: String? = null
    private var isPlaying by mutableStateOf(false)
    private var failsOnce = false

    @Test fun focusKeepsItsColumnAndReachesTheFilters() {
        screen()
        card.assertIs("Видео 0")
        val first = card.place()
        press { pressDPadRight() }
        card.assertIs("Видео 1")
        val step = card.place().left - first.left
        press { pressDPadRight() }
        press { pressDPadDown() }
        card.assertIs("Видео 6")
        press { pressDPadRight() }
        press { pressDPadRight() }
        card.assertIs("Видео 7")
        press { pressDPadUp() }
        card.assertIs("Видео 3")
        assertEquals("The grid does not move sideways", first.left + step * 3, card.place().left)
        press { pressDPadUp() }
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithText("Поиск").assertIsFocused() }.isSuccess }
        compose.onNodeWithText("Поиск").assertIsDisplayed()
        press { pressDPadDown() }
        card.assertIs("Видео 3")
    }

    @Test fun nextPagesLoadOnTheWayDownAndReturningKeepsThePlace() {
        screen()
        card.assertIs("Видео 0")
        repeat(20) { press { pressDPadDown() } }
        card.assertIs("Видео 80")
        press { pressDPadRight() }
        card.assertIs("Видео 81")
        val before = card.place()
        press { pressDPadCenter() }
        compose.waitUntil(5_000) { opened == "81" }
        isPlaying = true
        compose.waitForIdle()
        isPlaying = false
        card.assertIs("Видео 81")
        assertEquals("The card is where it was", before, card.place())
        repeat(6) { press { pressDPadDown() } }
        // The end: a hundred videos.
        card.assertIs("Видео 97")
    }

    @Test fun aFailedPageCanBeLoadedAgain() {
        failsOnce = true
        screen()
        card.assertIs("Видео 0")
        repeat(15) { press { pressDPadDown() } }
        card.assertIs("Повторить загрузку")
        press { pressDPadCenter() }
        compose.waitUntil(5_000) { card.label()?.startsWith("Видео") == true }
        repeat(3) { press { pressDPadDown() } }
        assertTrue("Focus is on ${card.label()}", card.label()!!.removePrefix("Видео ").toInt() >= 60)
    }

    private fun press(key: UiDevice.() -> Boolean) {
        device.key()
        compose.waitForIdle()
    }

    private fun screen() {
        val repository = object : BlogRepository {
            override suspend fun blog(blogUrl: String) = Blog(blogUrl, "Канал", "Автор", null, null, 0, 0, true, false, null)
            override suspend fun tags(blogUrl: String) = emptyList<BlogTag>()
            override suspend fun postsPage(blogUrl: String, cursor: String?, query: String, tagId: Long?): Page<Post> {
                val from = cursor?.toInt() ?: 0
                if (from == 60 && failsOnce) {
                    failsOnce = false
                    error("No connection")
                }
                return Page((from until from + 20).map(::post), "${from + 20}", from + 20 >= 100)
            }
            override suspend fun post(blogUrl: String, postId: String): Post = error("unused")
            override suspend fun recentPosts(blogUrl: String, limit: Int): List<Post> = error("unused")
        }
        val progress = object : PlaybackProgressRepository {
            override val history = flowOf(WatchHistory())
            override suspend fun remember(video: WatchedVideo, siteSeconds: Int) = Unit
            override suspend fun save(postId: String, videoId: String, positionMs: Long, durationMs: Long) = Unit
            override suspend fun resumePositionMs(postId: String, videoId: String) = 0L
            override suspend fun finish(postId: String, videoId: String) = Unit
            override suspend fun clearAll() = Unit
        }
        val model = BlogViewModel(repository, progress, object : LiveRepository {
            override suspend fun stream(blogUrl: String): LiveStream? = null
        })
        compose.setContent {
            BoostyTvTheme {
                // As navigation does: the page leaves, and only its saved state remains.
                val saved = rememberSaveableStateHolder()
                if (!isPlaying) saved.SaveableStateProvider("blog") { BlogScreen("author", { _, post -> opened = post }, model) }
            }
        }
        compose.waitForIdle()
    }

    private fun post(index: Int) = Post(
        id = "$index", intId = index.toLong(), title = "Видео $index", blogUrl = "author", blogTitle = "Автор",
        publishedAt = 0, hasAccess = true, hasAdultContent = false, isWaitingVideo = false, isPinned = false,
        signedQuery = null, blocks = emptyList(), teaser = emptyList(),
    )
}
