package ru.ardcode.boostytv.core.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * How much the interface moves.
 *
 * An animation needs a new frame every 16 ms. A TV that takes ten times as long
 * shows a few random frames of it and answers the remote only afterwards, so
 * there everything goes to its final place at once.
 */
object Motion {
    var isReduced by mutableStateOf(false)
}
