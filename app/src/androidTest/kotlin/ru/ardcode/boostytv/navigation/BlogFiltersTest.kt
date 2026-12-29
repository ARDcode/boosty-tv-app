package ru.ardcode.boostytv.navigation

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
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
import ru.ardcode.boostytv.feature.blog.BlogFilters
import ru.ardcode.boostytv.feature.blog.BlogScreen
import ru.ardcode.boostytv.feature.blog.BlogViewModel

class BlogFiltersTest {
    @get:Rule val compose = createComposeRule()
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Test fun searchAndTagAreCombinedAndCanBeResetAfterAnEmptyResult() {
        val repository = object : BlogRepository {
            override suspend fun blog(blogUrl: String) =
                Blog(blogUrl, "Канал", "Автор", null, null, 0, 0, true, false, null)
            override suspend fun tags(blogUrl: String) = listOf(BlogTag(17, "Обзоры"))
            override suspend fun postsPage(blogUrl: String, cursor: String?, query: String, tagId: Long?) =
                Page(emptyList<Post>(), null, true)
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
        compose.setContent { BoostyTvTheme { BlogScreen("author", { _, _ -> }, model) } }
        compose.waitUntil(5000) { compose.onAllNodesWithText("Пока нет видео").fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithText("Все теги").performSemanticsAction(SemanticsActions.RequestFocus)
        device.pressDPadCenter()
        compose.waitUntil(5000) { compose.onAllNodesWithText("Обзоры").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        // The sheet opens on the current choice and keeps the remote inside.
        device.pressDPadLeft()
        device.pressDPadDown()
        compose.onNodeWithText("Обзоры").assertIsFocused()
        device.pressDPadCenter()
        compose.waitUntil(5000) { model.filters.value.tag?.id == 17L }
        compose.waitForIdle()
        compose.onNodeWithText("Обзоры").assertIsFocused()

        // Back closes the sheet without changing anything.
        device.pressDPadCenter()
        compose.waitUntil(5000) { compose.onAllNodesWithText("Все теги").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        device.pressBack()
        compose.waitUntil(5000) { compose.onAllNodesWithText("Все теги").fetchSemanticsNodes().isEmpty() }
        assertEquals(17L, model.filters.value.tag?.id)

        compose.onNodeWithText("Поиск").performSemanticsAction(SemanticsActions.RequestFocus)
        device.pressDPadCenter()
        compose.waitUntil(5000) { compose.onAllNodesWithTag("search_field").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("search_field").performTextInput("архив")
        compose.onNodeWithTag("search_field").performImeAction()
        compose.waitUntil(5000) { model.filters.value.query == "архив" }
        assertEquals("Search keeps the tag", 17L, model.filters.value.tag?.id)
        compose.waitUntil(5000) { compose.onAllNodesWithText("Видео не найдены").fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithText("Сбросить").performSemanticsAction(SemanticsActions.RequestFocus)
        device.pressDPadCenter()
        compose.waitUntil(5000) { model.filters.value == BlogFilters() }
        compose.waitForIdle()
        compose.onNodeWithText("Поиск").assertIsFocused()
    }
}
