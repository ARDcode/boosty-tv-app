package ru.ardcode.boostytv.feature.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateTest {
    @Test fun `published versions sort in the order they came out`() {
        val order = listOf("0.01", "0.02", "0.03", "0.04", "0.06", "0.07", "0.7.1", "0.7.2", "0.7.10", "0.8", "1.0")
        assertEquals(order, order.shuffled().sortedWith(::compareVersions))
        assertEquals(0, compareVersions("0.7", "0.7.0"))
    }

    @Test fun `notes keep changes and lose markup, pictures and links out`() {
        val lines = parseNotes("""
            Новый интерфейс и прямые эфиры.

            **Плеер**

            - Новая панель. **Влево** и **вправо** перематывают; [подробнее](https://x/y).
            ### Скриншоты
            ![Тег](https://x/tags.png)
            [Поиск](https://x/1.png) · [Плеер](https://x/2.png)

            **Full Changelog**: https://github.com/x/y/compare/a...b
            [Все изменения с версии 0.6](https://github.com/x/y/compare/a...b)
        """.trimIndent())
        assertEquals(listOf(
            NoteLine.Paragraph("Новый интерфейс и прямые эфиры."),
            NoteLine.Heading("Плеер"),
            NoteLine.Bullet("Новая панель. Влево и вправо перематывают; подробнее."),
            NoteLine.Heading("Скриншоты"),
        ), lines)
        assertTrue(parseNotes("").isEmpty())
    }
}
