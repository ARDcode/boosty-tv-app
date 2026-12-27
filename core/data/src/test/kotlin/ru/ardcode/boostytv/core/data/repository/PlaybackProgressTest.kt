package ru.ardcode.boostytv.core.data.repository

import android.content.SharedPreferences
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ardcode.boostytv.core.domain.repository.WatchedVideo

class PlaybackProgressTest {
    private val positions = mutableMapOf<String, Any?>()
    private val details = mutableMapOf<String, Any?>()
    private var clock = 0L
    private val repository = SharedPreferencesPlaybackProgressRepository(prefs(positions), prefs(details)) { ++clock }

    private fun video(id: String) = WatchedVideo(id, "v$id", "blog", "Видео \"$id\"", "Автор", null, 0, 600_000, 0, publishedAt = 1_700_000_000)

    @Test fun `a video appears after a real checkpoint, newest first, and leaves when finished`() = runBlocking {
        repository.remember(video("a"))
        repository.remember(video("b"))
        assertTrue("Opening alone is not watching", repository.unfinished.first().isEmpty())

        repository.save("a", "va", 60_000, 600_000)
        repository.save("b", "vb", 90_000, 600_000)
        repository.save("a", "va", 120_000, 600_000)
        val list = repository.unfinished.first()
        assertEquals(listOf("a", "b"), list.map { it.postId })
        assertEquals("Видео \"a\"", list.first().title)
        assertEquals(0.2f, list.first().fraction, 0.001f)
        assertEquals(1_700_000_000, list.first().publishedAt)

        repository.save("a", "va", 590_000, 600_000)
        assertEquals(listOf("b"), repository.unfinished.first().map { it.postId })
        repository.clear("b", "vb")
        assertTrue(repository.unfinished.first().isEmpty())
    }

    @Test fun `positions saved by earlier versions still resume`() = runBlocking {
        positions["old:v"] = 42_000L
        assertEquals(42_000L, repository.resumePositionMs("old", "v"))
        assertTrue("There is no title to show for them", repository.unfinished.first().isEmpty())
    }

    @Test fun `signing out forgets everything`() = runBlocking {
        repository.remember(video("a"))
        repository.save("a", "va", 60_000, 600_000)
        repository.clearAll()
        assertTrue(repository.unfinished.first().isEmpty())
        assertEquals(0L, repository.resumePositionMs("a", "va"))
    }

    @Test fun `a damaged entry is skipped`() = runBlocking {
        assertNull(decodeWatchedVideo("{oops"))
        details["x:y"] = "{oops"
        positions["x:y"] = 50_000L
        assertTrue(repository.unfinished.first().isEmpty())
    }

    private fun prefs(store: MutableMap<String, Any?>): SharedPreferences {
        val editor = mockk<SharedPreferences.Editor>()
        every { editor.putLong(any(), any()) } answers { store[firstArg()] = secondArg<Long>(); editor }
        every { editor.putString(any(), any()) } answers { store[firstArg()] = secondArg<String>(); editor }
        every { editor.remove(any()) } answers { store.remove(firstArg<String>()); editor }
        every { editor.clear() } answers { store.clear(); editor }
        every { editor.apply() } returns Unit
        return mockk {
            every { edit() } returns editor
            every { all } answers { store.toMap() }
            every { getLong(any(), any()) } answers { store[firstArg()] as? Long ?: secondArg() }
            every { getString(any(), any()) } answers { store[firstArg()] as? String ?: secondArg() }
        }
    }
}
