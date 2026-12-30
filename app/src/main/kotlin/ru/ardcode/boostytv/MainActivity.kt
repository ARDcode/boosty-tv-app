package ru.ardcode.boostytv

import android.annotation.SuppressLint
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.tv.material3.MaterialTheme
import dagger.hilt.android.AndroidEntryPoint
import ru.ardcode.boostytv.core.ui.theme.BoostyTvTheme
import ru.ardcode.boostytv.navigation.BoostyNavHost

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val frames by lazy { FrameWatch(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        fillDisplay()
        frames.start()
        setContent {
            AppWindow { BoostyNavHost() }
        }
    }

    override fun onDestroy() {
        frames.stop()
        super.onDestroy()
    }

    /**
     * A held key repeats twenty times a second whether or not the screen keeps
     * up. Late repeats are dropped: queued up, they would go on moving the
     * focus long after the key was released.
     */
    @SuppressLint("RestrictedApi") // A mistake of the library: the method is Activity's own.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val isLate = SystemClock.uptimeMillis() - event.eventTime > LATE_REPEAT_MS
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0 && isLate) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // The keyboard and other apps bring the bars back on some boxes.
        if (hasFocus) fillDisplay()
    }

    /** Uses every pixel, including where a box keeps status or navigation bars. */
    private fun fillDisplay() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private companion object { const val LATE_REPEAT_MS = 60L }
}

/**
 * Theme and page colour for the whole window.
 *
 * Deliberately not the TV library's Surface: it draws its content into an
 * offscreen layer. Video is seen through a hole cut in the window, and before
 * Android 12 the hole does not get through such a layer -- the viewer hears
 * the sound over a black screen. Nothing above the player may use one.
 */
@Composable
internal fun AppWindow(content: @Composable () -> Unit) {
    BoostyTvTheme {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() }
    }
}
