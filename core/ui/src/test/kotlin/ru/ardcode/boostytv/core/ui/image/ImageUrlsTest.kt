package ru.ardcode.boostytv.core.ui.image

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageUrlsTest {
    @Test fun `boosty pictures are requested at the next step above the drawn width`() {
        assertEquals("https://images.boosty.to/image/a?change_time=1&mw=480",
            sizedImageUrl("https://images.boosty.to/image/a?change_time=1", 416))
        assertEquals("https://images.boosty.to/image/a?mw=1280", sizedImageUrl("https://images.boosty.to/image/a", 4000))
    }

    @Test fun `signed and already sized addresses are left alone`() {
        val signed = "https://iv.okcdn.ru/videoPreview?id=1&type=39&tkn=x"
        assertEquals(signed, sizedImageUrl(signed, 416))
        val sized = "https://images.boosty.to/image/a?mw=200"
        assertEquals(sized, sizedImageUrl(sized, 416))
        // The host has to match, not merely occur somewhere in the address.
        val other = "https://example.com/?u=https://images.boosty.to/a"
        assertEquals(other, sizedImageUrl(other, 416))
    }
}
