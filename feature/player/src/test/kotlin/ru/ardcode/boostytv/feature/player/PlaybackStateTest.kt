package ru.ardcode.boostytv.feature.player

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.ardcode.boostytv.core.model.ContentBlock

class PlaybackStateTest {
    @Test fun `clock starts at zero and grows hours only when needed`() {
        assertEquals("0:00", formatClock(-5))
        assertEquals("0:07", formatClock(7_999))
        assertEquals("1:05:48", formatClock(3_948_000))
    }

    @Test fun `a held key seeks faster and a single press stays precise`() {
        assertEquals(listOf(10_000L, 30_000L, 60_000L), listOf(0, 6, 20).map(::seekStepMs))
    }

    @Test fun `speed labels`() {
        assertEquals(listOf("0,5×", "Обычная", "1,25×", "2×"), listOf(0.5f, 1f, 1.25f, 2f).map(::speedLabel))
    }

    @Test fun `a video finished on another device starts over`() {
        fun video(position: Int?) = ContentBlock.Video("v", null, null, 600, null, null, null, null, position, emptyList(), true)
        assertEquals(120_000L, boostyResumeMs(video(120)))
        assertEquals(530_000L, boostyResumeMs(video(530)))
        assertEquals(0L, boostyResumeMs(video(590)))
        assertEquals(0L, boostyResumeMs(video(null)))
    }
}
