package ru.ardcode.boostytv.core.ui.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CountedTest {
    private fun posts(count: Int) = counted(count, "публикация", "публикации", "публикаций")

    @Test fun `russian plural forms`() {
        assertEquals("1 публикация", posts(1))
        assertEquals("3 публикации", posts(3))
        assertEquals("12 публикаций", posts(12))
        assertEquals("21 публикация", posts(21))
        assertEquals("100 публикаций", posts(100))
        assertNull(posts(0))
    }
}
