package ru.ardcode.boostytv.feature.player

import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.media3.common.Player
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.ardcode.boostytv.core.model.ContentBlock
import ru.ardcode.boostytv.core.model.VideoSource
import ru.ardcode.boostytv.core.ui.theme.BoostyTvTheme

/** The real player and controls under remote keys; the media is ten minutes of silence. */
@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerControlsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private var open by mutableStateOf(true)
    private var finished = false
    private lateinit var view: PlayerView
    private val player: Player get() = view.player!!

    @Test fun okPausesAndShowsControlsAndBackClosesOneLayerAtATime() {
        play()
        assertFalse("Playback starts without anything over the picture", controlsShown())
        device.pressDPadCenter()
        awaitControls(true)
        compose.runOnIdle { assertFalse(player.playWhenReady) }
        awaitFocused("Смотреть")
        // The press that opened the controls must not reach the button under it.
        SystemClock.sleep(300)
        compose.runOnIdle { assertFalse(player.playWhenReady) }

        device.pressDPadCenter()
        compose.waitUntil(3_000) { compose.runOnIdle { player.playWhenReady } }
        awaitFocused("Пауза")
        device.pressBack()
        awaitControls(false)
        assertTrue("First Back keeps the video open", open)
        device.pressBack()
        compose.waitUntil(3_000) { !open }
    }

    @Test fun controlsHideOnlyWhilePlaying() {
        play()
        device.pressDPadDown()
        awaitControls(true)
        compose.waitUntil(8_000) { !controlsShown() }
        device.pressDPadCenter()
        awaitControls(true)
        SystemClock.sleep(5_000)
        assertTrue("A paused video keeps its controls", controlsShown())
    }

    @Test fun arrowsCollectIntoOneSeek() {
        play()
        val before = compose.runOnIdle { player.currentPosition }
        repeat(3) { device.pressDPadRight() }
        assertFalse("Seeking shows the timeline only", controlsShown())
        assertTrue(compose.onAllNodesWithTag("timeline").fetchSemanticsNodes().isNotEmpty())
        compose.waitUntil(4_000) { compose.runOnIdle { player.currentPosition >= before + 29_000 } }
        compose.runOnIdle { assertTrue(player.currentPosition < before + 45_000) }
        compose.waitUntil(4_000) { compose.onAllNodesWithTag("timeline").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun mediaKeysWorkAndTheScreenStaysOnOnlyDuringPlayback() {
        play()
        // Allow a device run to exercise its real inactivity timeout before any remote input.
        SystemClock.sleep(InstrumentationRegistry.getArguments().getString("playbackIdleMs")?.toLong() ?: 0L)
        assertTrue(device.isScreenOn)
        compose.waitUntil(3_000) { compose.runOnIdle { view.keepScreenOn } }
        device.pressKeyCode(KeyEvent.KEYCODE_MEDIA_PAUSE)
        compose.waitUntil(3_000) { compose.runOnIdle { !player.playWhenReady && !view.keepScreenOn } }
        device.pressKeyCode(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)
        compose.waitUntil(3_000) { compose.runOnIdle { player.currentPosition >= 29_000 } }
        device.pressKeyCode(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        compose.waitUntil(3_000) { compose.runOnIdle { player.isPlaying && view.keepScreenOn } }
    }

    @Test fun speedPanelHoldsFocusAppliesChoiceAndReturnsToItsButton() {
        play()
        device.pressDPadUp()
        awaitControls(true)
        awaitFocused("Пауза")
        repeat(4) { device.pressDPadRight() }
        compose.onNodeWithText("Скорость: обычная").assertIsFocused()
        device.pressDPadCenter()
        compose.waitUntil(3_000) { compose.onAllNodesWithText("1,5×").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        compose.onNodeWithText("Обычная").assertIsFocused()
        device.pressDPadLeft()
        device.pressDPadDown()
        compose.onNodeWithText("1,25×").assertIsFocused()
        device.pressDPadCenter()
        compose.waitUntil(3_000) { compose.runOnIdle { player.playbackParameters.speed == 1.25f } }
        compose.waitForIdle()
        compose.onNodeWithText("Скорость: 1,25×").assertIsFocused()
        assertTrue("Back was not needed and the video is open", open)
    }

    @Test fun backClosesAPanelFirstAndTheControlsNext() {
        play()
        device.pressDPadUp()
        awaitFocused("Пауза")
        repeat(4) { device.pressDPadRight() }
        device.pressDPadCenter()
        compose.waitUntil(3_000) { compose.onAllNodesWithText("1,5×").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        device.pressBack()
        compose.waitUntil(3_000) { compose.onAllNodesWithText("1,5×").fetchSemanticsNodes().isEmpty() }
        compose.waitForIdle()
        compose.onNodeWithText("Скорость: обычная").assertIsFocused()
        device.pressBack()
        awaitControls(false)
        assertTrue(open)
    }

    @Test fun finishedVideoOffersToStartOver() {
        play(startMs = 598_500)
        compose.waitUntil(8_000) { finished }
        awaitFocused("Смотреть сначала")
        compose.runOnIdle { assertFalse(view.keepScreenOn) }
        device.pressDPadCenter()
        compose.waitUntil(3_000) { compose.runOnIdle { player.isPlaying && player.currentPosition < 10_000 } }
    }

    @Test fun pictureAreaFillsTheWindow() {
        play()
        compose.runOnIdle {
            val decor = compose.activity.window.decorView
            assertEquals(decor.width to decor.height, view.width to view.height)
        }
    }

    private fun play(startMs: Long = 0) {
        val source = VideoSource(VideoSource.Kind.Progressive, "test", 1, "high")
        val video = ContentBlock.Video("v", null, "Test", 600, null, null, null, null, null, listOf(source), true)
        val ready = PlayerUiState.Ready("p", "v", "Тестовое видео", video, listOf(source), startMs, "Автор")
        compose.setContent {
            BoostyTvTheme {
                if (open) {
                    androidx.activity.compose.BackHandler { open = false }
                    VideoSurface(ready, { _, _ -> }, { finished = true }) { SilenceMediaSource(600_000_000L) }
                } else Box {}
            }
        }
        compose.waitUntil(15_000) {
            compose.runOnIdle {
                val found = (compose.activity.window.decorView as ViewGroup).find()
                if (found != null) view = found
                found?.player?.isPlaying == true
            }
        }
    }

    private fun View.find(): PlayerView? = when (this) {
        is PlayerView -> this
        is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).find() }
        else -> null
    }

    private fun controlsShown() =
        compose.onAllNodesWithContentDescription("С начала").fetchSemanticsNodes().isNotEmpty()

    private fun awaitControls(shown: Boolean) = compose.waitUntil(3_000) { controlsShown() == shown }

    private fun awaitFocused(description: String) = compose.waitUntil(4_000) {
        runCatching { compose.onNodeWithContentDescription(description).assertIsFocused() }.isSuccess
    }
}
