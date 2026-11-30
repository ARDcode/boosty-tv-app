package ru.ardcode.boostytv.navigation

import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import ru.ardcode.boostytv.core.domain.repository.BlogRepository
import ru.ardcode.boostytv.core.domain.repository.BlogTag
import ru.ardcode.boostytv.core.model.Blog
import ru.ardcode.boostytv.core.model.Page
import ru.ardcode.boostytv.core.model.Post
import ru.ardcode.boostytv.core.ui.theme.BoostyTvTheme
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
        val model = BlogViewModel(repository)
        compose.setContent { BoostyTvTheme { BlogScreen("author", {}, {}, model) } }
        device.pressDPadRight()
        compose.waitForIdle()
        compose.onNodeWithText("Все теги").performSemanticsAction(SemanticsActions.RequestFocus)
        device.pressDPadCenter()
        compose.waitForIdle()
        compose.waitUntil(5000) {
            compose.onAllNodesWithText("Обзоры").fetchSemanticsNodes().isNotEmpty()
        }
        device.pressDPadDown()
        device.pressDPadCenter()
        compose.waitUntil(5000) { model.filters.value.tag?.id == 17L }
        compose.waitUntil(5000) {
            compose.onAllNodesWithText("Все теги").fetchSemanticsNodes().isEmpty()
        }
        device.pressDPadCenter()
        compose.waitUntil(5000) {
            compose.onAllNodesWithText("Все теги").fetchSemanticsNodes().isNotEmpty()
        }
        device.pressBack()
        compose.waitForIdle()
        assertEquals(17L, model.filters.value.tag?.id)
        compose.onNodeWithText("Поиск").performSemanticsAction(SemanticsActions.RequestFocus)
        device.pressDPadCenter()
        compose.waitForIdle()
        val input = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000)
        input.text = "архив"
        if (device.hasObject(By.pkg("com.google.android.inputmethod.latin"))) device.pressBack()
        device.wait(Until.findObject(By.res("android", "button1")), 5000).click()
        compose.waitUntil(5000) { model.filters.value.query == "архив" }
        assertEquals(17L, model.filters.value.tag?.id)
        device.wait(Until.gone(By.clazz("android.widget.EditText")), 5000)
        device.pressDPadRight() // Leave touch mode after UI Automator tapped the native dialog button.
        compose.waitForIdle()
        compose.onNodeWithText("Сбросить").apply {
            performSemanticsAction(SemanticsActions.RequestFocus)
            assertIsFocused()
        }
        device.pressDPadCenter()
        compose.waitUntil(5000) { model.filters.value.query.isEmpty() }
        compose.runOnIdle {
            assertEquals("", model.filters.value.query)
            assertEquals(null, model.filters.value.tag)
        }
    }
}
