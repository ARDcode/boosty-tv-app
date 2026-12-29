package ru.ardcode.boostytv.core.ui.component

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.ardcode.boostytv.core.model.ContentBlock
import ru.ardcode.boostytv.core.model.Post
import ru.ardcode.boostytv.core.model.VideoSource
import ru.ardcode.boostytv.core.model.ViewedHere
import java.util.Calendar

class VideoItemTest {
    private fun post(title: String, vararg blocks: ContentBlock, access: Boolean = true) =
        Post("p", 1, title, "blog", "Автор", 0, access, false, false, false, null, blocks.toList(), emptyList())

    private fun at(year: Int, month: Int, day: Int, hour: Int) =
        Calendar.getInstance().apply { clear(); set(year, month, day, hour, 0) }.timeInMillis

    @Test fun `an empty title falls back to the first line of text`() {
        assertEquals("Название", post(" Название ").displayTitle)
        assertEquals("Первая строка",
            post("", ContentBlock.Text("\n  ", null), ContentBlock.Text("\nПервая строка\nвторая", null)).displayTitle)
        assertEquals("Без названия", post("").displayTitle)
    }

    @Test fun `dates are relative only when close`() {
        val now = at(2026, Calendar.JANUARY, 1, 1)
        fun published(time: Long) = formatPublished(time / 1000, now)
        assertEquals("Сегодня", published(at(2026, Calendar.JANUARY, 1, 0)))
        assertEquals("Вчера", published(at(2025, Calendar.DECEMBER, 31, 23)))
        assertEquals("", published(0))
        assert(published(at(2025, Calendar.AUGUST, 30, 12)).endsWith("2025"))
    }

    @Test fun `a video is finished when Boosty or this TV says so, until it is started again`() {
        fun item(position: Int?, duration: Int = 600) = post("x", ContentBlock.Video("v", null, null, duration, null, null, null, null,
            position, listOf(VideoSource(VideoSource.Kind.Progressive, "https://x/v.mp4", 5, "high")), true)).toVideoItem()
        // The site stores the position once a minute: an hour seen to the end may lack its last one.
        assertEquals(listOf(false, false, false, true, true),
            listOf(null, 0, 3700, 3777, 3862).map { item(it, duration = 3862).isFinished })
        assertEquals(0.25f to 0f, item(150).progress to item(600).progress)
        // That is most of a short clip, though, and nothing is known without a duration.
        assertEquals(listOf(false, true), listOf(20, 38).map { item(it, duration = 40).isFinished })
        assertEquals(false, item(100, duration = 0).isFinished)

        val seenHere = item(150).withHistory(ViewedHere(null, 150, at = 1))
        assertEquals(true to 0f, seenHere.isFinished to seenHere.progress)
        assertEquals(true, item(600).withHistory(null).isFinished)
        assertEquals("Finished on the site later", true, item(600).withHistory(ViewedHere(0.3f, 150, at = 1)).isFinished)
        val again = item(600).withHistory(ViewedHere(0.3f, 600, at = 1))
        assertEquals(false to 0.3f, again.isFinished to again.progress)
    }

    @Test fun `locked posts are marked`() =
        assertEquals(VideoItem.State.Locked, post("x", access = false).toVideoItem().state)
}
