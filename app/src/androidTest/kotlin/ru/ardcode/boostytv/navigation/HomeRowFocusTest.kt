package ru.ardcode.boostytv.navigation

import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.view.children
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.ardcode.boostytv.core.ui.component.VideoItem
import ru.ardcode.boostytv.core.ui.shelf.HeroView
import ru.ardcode.boostytv.core.ui.theme.BoostyTvTheme
import ru.ardcode.boostytv.feature.home.AuthorItem
import ru.ardcode.boostytv.feature.home.HomeLayout
import ru.ardcode.boostytv.feature.home.HomeSection
import ru.ardcode.boostytv.feature.home.HomeUiState

/** Drives the actual home layout with remote keys, with no account or network access. */
@RunWith(AndroidJUnit4::class)
class HomeRowFocusTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val card = FocusedCard(compose)
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private var opened: Pair<String, String>? = null
    private var state by mutableStateOf<HomeUiState?>(null)

    @Test fun pageOpensOnTheFirstVideoAndEachRowStartsAtItsFirst() {
        screen()
        focused("Видео 0.0")
        repeat(5) { press { pressDPadRight() } }
        focused("Видео 0.5")
        press { pressDPadDown() }
        focused("Видео 1.0")
        press { pressDPadUp() }
        // Coming back vertically starts the row over, even after scrolling it.
        focused("Видео 0.0")
        press { pressDPadRight() }
        focused("Видео 0.1")
        press { pressDPadUp() }
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithText("Обновить").assertIsFocused() }.isSuccess }
        press { pressDPadDown() }
        focused("Видео 0.0")
    }

    @Test fun returningFromPlayerKeepsRowAndCard() {
        screen()
        focused("Видео 0.0")
        repeat(6) { press { pressDPadDown() } }
        repeat(4) { press { pressDPadRight() } }
        focused("Видео 6.4")
        val before = card.place()
        press { pressDPadCenter() }
        compose.waitUntil(5_000) { opened == "blog6" to "6.4" }
        compose.onNodeWithTag("player").assertExists()
        device.pressBack()
        focused("Видео 6.4")
        assertEquals("The card is where it was", before, card.place())
    }

    @Test fun returningFromAnAuthorKeepsTheLinkFocused() {
        screen()
        focused("Видео 0.0")
        repeat(8) { press { pressDPadRight() } }
        focused("Все видео")
        press { pressDPadRight() }
        focused("Все видео")
        press { pressDPadCenter() }
        compose.waitUntil(5_000) { opened == "blog0" to "" }
        device.pressBack()
        focused("Все видео")
        assertEquals("The header is not empty", "Видео 0.0", described())
    }

    @Test fun aBroadcastFoundLaterTakesFocusOnlyFromAnUntouchedPage() {
        val live = HomeSection.Videos("live", "Сейчас в эфире",
            listOf(VideoItem("live", "blog1", "Стрим", "Автор 1", null, live = VideoItem.Live("5 зрителей", ""))))
        screen()
        focused("Видео 0.0")
        state = HomeUiState.Content(listOf(live) + fixture.sections)
        focused("Стрим")

        state = fixture
        press { pressDPadDown() }
        press { pressDPadDown() }
        press { pressDPadRight() }
        val chosen = requireNotNull(card.label())
        state = HomeUiState.Content(listOf(live) + fixture.sections)
        compose.waitForIdle()
        focused(chosen.substringBefore(","))
    }

    @Test fun playerCoversTheWholeDisplay() {
        screen()
        focused("Видео 0.0")
        press { pressDPadCenter() }
        compose.waitUntil(5_000) { opened != null }
        compose.waitForIdle()
        val player = compose.onNodeWithTag("player").getBoundsInRoot()
        assertEquals(compose.onRoot().getBoundsInRoot(), player)
        compose.runOnIdle {
            val decor = compose.activity.window.decorView
            val density = compose.activity.resources.displayMetrics.density
            assertEquals(decor.width.toFloat(), (player.right - player.left).value * density, 1f)
            assertEquals(decor.height.toFloat(), (player.bottom - player.top).value * density, 1f)
        }
    }

    @Test fun playerArgumentsAreDecodedExactlyOnce() {
        val blog = "author+name %2F"
        val post = "post/with+percent%25"
        screen(open = { Routes.player(blog, post) })
        focused("Видео 0.0")
        press { pressDPadCenter() }
        compose.waitUntil(5_000) { opened == blog to post }
    }

    /** The test clock draws frames only while waiting; a list needs one to prepare its next cards. */
    private fun press(key: UiDevice.() -> Boolean) {
        device.key()
        compose.waitForIdle()
    }

    private fun focused(text: String) = card.assertIs(text)

    /** The video that the header is about. */
    private fun described(): String? = compose.runOnUiThread {
        fun find(view: View): HeroView? = view as? HeroView ?: (view as? ViewGroup)?.children?.firstNotNullOfOrNull(::find)
        find(compose.activity.window.decorView)?.item?.title
    }

    private fun screen(open: (Pair<String, String>) -> String = { Routes.player(it.first, it.second) }) {
        compose.setContent { BoostyTvTheme { TestHome(open) } }
        // Leave touch mode, in which nothing is focused.
        compose.waitForIdle()
    }

    @Composable
    private fun TestHome(open: (Pair<String, String>) -> String) {
        val nav = rememberNavController()
        NavHost(nav, startDestination = Routes.HOME) {
            composable(Routes.HOME) {
                HomeLayout(
                    state = state ?: fixture,
                    onVideoClick = { blog, post -> nav.navigate(open(blog to post)) },
                    onBlogClick = { nav.navigate(Routes.blog(it)) }, onSignOut = {}, onRefresh = {},
                )
            }
            composable(Routes.BLOG) { entry ->
                opened = entry.arguments?.getString("blogUrl").orEmpty() to ""
                Box(Modifier.size(10.dp))
            }
            playerDestination { blog, post ->
                opened = blog to post
                Box(Modifier.fillMaxSize().testTag("player"))
            }
        }
    }

    private val fixture: HomeUiState.Content = HomeUiState.Content((0..9).map { row ->
        HomeSection.Videos(
            id = "author:blog$row", title = "Автор $row",
            items = (0..7).map { VideoItem("$row.$it", "blog$row", "Видео $row.$it", "Автор $row", null) },
            author = AuthorItem("blog$row", "Автор $row", null),
        )
    })
}
