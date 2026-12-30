package ru.ardcode.boostytv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FramePaceTest {
    private val pace = FramePace()

    @Test fun `a slow tv is recognized after a full window`() {
        assertFalse((1 until FramePace.WINDOW).any { pace.isTooSlow(120) })
        assertTrue(pace.isTooSlow(120))
    }

    @Test fun `occasional long frames change nothing`() {
        assertFalse((1..1_000).any { pace.isTooSlow(if (it % 4 == 0) 300 else 16) })
    }

    @Test fun `old frames are forgotten`() {
        repeat(FramePace.SLOW_FRAMES - 1) { assertFalse(pace.isTooSlow(200)) }
        repeat(FramePace.WINDOW) { assertFalse(pace.isTooSlow(16)) }
        repeat(FramePace.SLOW_FRAMES - 1) { assertFalse(pace.isTooSlow(200)) }
    }
}
