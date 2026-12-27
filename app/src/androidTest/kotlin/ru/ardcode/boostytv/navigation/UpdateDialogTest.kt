package ru.ardcode.boostytv.navigation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.ardcode.boostytv.core.ui.component.PillButton
import ru.ardcode.boostytv.core.ui.theme.BoostyTvTheme
import ru.ardcode.boostytv.feature.update.AppUpdate
import ru.ardcode.boostytv.feature.update.NoteLine
import ru.ardcode.boostytv.feature.update.UpdateDialog
import ru.ardcode.boostytv.feature.update.UpdateUiState
import ru.ardcode.boostytv.feature.update.VersionChanges

/** The update window with a remote: every step has to have a focused button. */
@RunWith(AndroidJUnit4::class)
class UpdateDialogTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    private fun update(lines: Int) = AppUpdate("0.8", "", 3_288_111, null,
        listOf(VersionChanges("0.8", List(lines) { NoteLine.Bullet("Изменение $it") })))
    private var state by mutableStateOf<UpdateUiState>(UpdateUiState.None)

    private fun screen(lines: Int) {
        val offer = UpdateUiState.Offer(update(lines), "0.7", needsPermission = true)
        state = offer
        compose.setContent {
            BoostyTvTheme {
                val page = remember { FocusRequester() }
                Box(Modifier.fillMaxSize()) { PillButton("Страница", {}, Modifier.focusRequester(page)) }
                LaunchedEffect(Unit) { page.requestFocus() }
                if (state != UpdateUiState.None) UpdateDialog(state,
                    onInstall = { state = UpdateUiState.Downloading(offer.update, 0f) },
                    onPostpone = { state = UpdateUiState.None },
                    onCancel = { state = offer.copy(problem = "Ошибка") })
            }
        }
    }

    private fun focused(text: String) = compose.waitUntil(5_000) {
        compose.onAllNodes(hasText(text) and isFocused()).fetchSemanticsNodes().size == 1
    }
    private fun press(key: UiDevice.() -> Unit) { device.key(); device.waitForIdle(); compose.waitForIdle() }

    @Test fun everyStepKeepsAFocusedButtonAndBackClosesTheWindow() {
        screen(lines = 2)
        focused("Обновить")
        press { pressDPadUp() }
        focused("Обновить")
        press { pressDPadCenter() }
        focused("Отмена")
        press { pressDPadCenter() }
        focused("Повторить")
        compose.onNodeWithText("Ошибка").assertIsDisplayed()
        press { pressDPadRight() }
        focused("Позже")
        press { pressDPadLeft() }
        focused("Повторить")
        press { pressBack() }
        assertEquals(UpdateUiState.None, state)
        focused("Страница")
    }

    @Test fun longChangesScrollAndLeadBackToTheButtons() {
        screen(lines = 40)
        focused("Обновить")
        press { pressDPadUp() }
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("changes") and isFocused()).fetchSemanticsNodes().size == 1
        }
        var presses = 0
        while (compose.onAllNodes(hasText("Обновить") and isFocused()).fetchSemanticsNodes().isEmpty()) {
            check(++presses < 30) { "The list never let the focus go" }
            press { pressDPadDown() }
        }
        assertEquals("The list scrolled first", true, presses > 3)
        compose.onNodeWithText("Изменение 39").assertIsDisplayed()
    }
}
