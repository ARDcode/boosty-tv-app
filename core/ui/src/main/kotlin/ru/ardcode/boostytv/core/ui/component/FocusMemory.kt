package ru.ardcode.boostytv.core.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable

/**
 * Remembers which card had focus, so that returning to a screen lands on it.
 *
 * Opening a video or an author removes the previous screen from composition.
 * Scroll positions are saved by Compose itself; focus is not, and without this
 * the remote would start from the first button again.
 */
@Stable
class FocusMemory internal constructor(restore: Key?) {
    data class Key(val group: String, val item: String)

    /** Set after a return, until the matching card has taken focus. */
    var pending: Key? = restore
        private set
    var current: Key? = restore
        private set

    /** True once the viewer has chosen a place, as opposed to the page choosing it. */
    var hasMoved = restore != null
        private set

    fun onFocused(group: String, item: String) {
        val key = Key(group, item)
        if (pending == null && current != null && current != key) hasMoved = true
        pending = null
        current = key
    }

    fun pendingIn(group: String): String? = pending?.takeIf { it.group == group }?.item

    fun forget() {
        pending = null
        current = null
    }
}

@Composable
fun rememberFocusMemory(): FocusMemory = rememberSaveable(
    saver = Saver(
        save = { memory -> memory.current?.let { listOf(it.group, it.item) } ?: emptyList() },
        restore = { saved: List<String> ->
            FocusMemory(if (saved.size == 2) FocusMemory.Key(saved[0], saved[1]) else null)
        },
    ),
) { FocusMemory(null) }
