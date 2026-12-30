package ru.ardcode.boostytv.navigation

import android.graphics.Rect
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import org.junit.Assert.assertTrue

/** The card with focus. Cards are plain views, which the Compose test rule does not see. */
internal class FocusedCard(private val compose: AndroidComposeTestRule<*, out ComponentActivity>) {

    fun assertIs(text: String) {
        try {
            compose.waitUntil(5_000) { label()?.substringBefore(',') == text }
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("Expected focus on $text, it is on ${label()}", e)
        }
        val place = place()
        val window = Rect().also(compose.activity.window.decorView::getGlobalVisibleRect)
        assertTrue("$text is at $place, outside of $window", !place.isEmpty && window.contains(place))
    }

    /** What the screen reader says about it; null when focus is elsewhere. */
    fun label(): String? = compose.runOnUiThread {
        compose.activity.currentFocus?.takeIf { it.isClickable }?.createAccessibilityNodeInfo()?.text?.toString()
    }

    /** Where it is once the page has stopped moving. */
    fun place(): Rect {
        var last = Rect()
        repeat(40) {
            val now = compose.runOnUiThread {
                val view = requireNotNull(compose.activity.currentFocus)
                val at = IntArray(2).also(view::getLocationInWindow)
                Rect(at[0], at[1], at[0] + (view.width * view.scaleX).toInt(), at[1] + (view.height * view.scaleY).toInt())
            }
            if (now == last) return now
            last = now
            SystemClock.sleep(80)
        }
        throw AssertionError("The page does not stop moving")
    }
}
