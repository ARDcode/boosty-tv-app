package ru.ardcode.boostytv.core.ui.component

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.ardcode.boostytv.core.model.ContentBlock
import ru.ardcode.boostytv.core.model.Post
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

    @Test fun `remaining time is rounded down to whole minutes`() {
        assertEquals("Осталось 12 мин", formatRemaining(0, 12 * 60_000L + 59_000))
        assertEquals("Осталось 1 ч 5 мин", formatRemaining(60_000, 66 * 60_000L))
        assertEquals("Осталось меньше минуты", formatRemaining(90_000, 100_000))
        assertEquals("", formatRemaining(90_000, 0))
    }

    @Test fun `locked posts are marked`() =
        assertEquals(VideoItem.State.Locked, post("x", access = false).toVideoItem().state)
}
