package ru.ardcode.boostytv.core.ui.shelf

import android.view.View
import androidx.compose.ui.focus.FocusRequester

/**
 * Takes focus from the rows to a Compose element. [compose] is the view that
 * holds the elements: it has to be the focused one first, or keys would still
 * go to the card.
 */
fun FocusRequester.requestFocusFromShelves(compose: View) {
    compose.requestFocus()
    runCatching { requestFocus() }
}
