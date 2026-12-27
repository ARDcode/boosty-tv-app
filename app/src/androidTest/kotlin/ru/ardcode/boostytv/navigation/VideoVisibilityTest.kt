package ru.ardcode.boostytv.navigation

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.ardcode.boostytv.AppWindow

/**
 * Video lies behind the window and is seen through a hole the SurfaceView cuts
 * in it. Before Android 12 that is a plain "clear", which reaches only the
 * nearest offscreen layer: with one anywhere above the player there is sound
 * but no picture. Newer versions carry the hole through layers and hide the
 * mistake, so this repeats the old behaviour on any device.
 */
@RunWith(AndroidJUnit4::class)
class VideoVisibilityTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun videoIsVisibleOnAndroidVersionsBefore12() {
        compose.setContent {
            AppWindow {
                val nav = rememberNavController()
                NavHost(nav, startDestination = Routes.HOME) {
                    composable(Routes.HOME) {
                        LaunchedEffect(Unit) { nav.navigate(Routes.player("author", "post")) }
                    }
                    playerDestination { _, _ ->
                        AndroidView(::LegacySurfaceView, Modifier.fillMaxSize())
                    }
                }
            }
        }
        compose.waitForIdle()
        var seen = 0
        repeat(20) {
            val screen = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            seen = screen.getPixel(screen.width / 2, screen.height / 2)
            if (seen == Color.RED) return
            Thread.sleep(150)
        }
        assertEquals("The picture is covered by the window", Integer.toHexString(Color.RED), Integer.toHexString(seen))
    }

    /** Draws one red frame; cuts its hole the way Android 6 to 11 do. */
    private class LegacySurfaceView(context: Context) : SurfaceView(context), SurfaceHolder.Callback {
        init { holder.addCallback(this) }

        override fun draw(canvas: Canvas) = cutHole(canvas)
        override fun dispatchDraw(canvas: Canvas) = cutHole(canvas)
        private fun cutHole(canvas: Canvas) = canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

        override fun surfaceCreated(holder: SurfaceHolder) = Unit
        override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            holder.lockCanvas()?.let {
                it.drawColor(Color.RED)
                holder.unlockCanvasAndPost(it)
            }
        }
    }
}
