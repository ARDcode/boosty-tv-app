package ru.ardcode.boostytv.core.ui.component

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp

/**
 * Keeps the focused item at a fixed [distance] from the start of the list, so
 * the eye stays in one place and the content moves under the focus.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PinFocusToStart(distance: Dp, content: @Composable () -> Unit) {
    val px = with(LocalDensity.current) { distance.toPx() }
    val spec = remember(px) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - px
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}
