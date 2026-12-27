package ru.ardcode.boostytv.core.ui.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverPlaceTest {
    @Test fun `a usual banner spans the screen uncropped`() {
        val place = placeCover(1920, 240, 1920f, 400f)!!
        assertEquals(CoverPlace(left = 0f, height = 240f, srcTop = 0, srcHeight = 240), place)
    }

    @Test fun `a tall picture is cropped rather than shrunk`() {
        val place = placeCover(1920, 1080, 1920f, 400f)!!
        assertEquals(400f, place.height, 0f)
        assertEquals(400, place.srcHeight)
        assertTrue(place.srcTop in 1 until (1080 - 400) / 2)
    }

    @Test fun `a small picture keeps to the right instead of being blown up`() {
        val place = placeCover(600, 100, 3840f, 800f)!!
        assertEquals(3840f - 600 * 2.2f, place.left, 0.5f)
        assertEquals(220f, place.height, 0.5f)
        assertNull(placeCover(0, 0, 100f, 100f))
    }
}
