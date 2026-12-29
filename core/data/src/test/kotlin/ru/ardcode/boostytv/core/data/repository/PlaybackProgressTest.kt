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
    private val finishes = mutableMapOf<String, Any?>()
    private val site = mutableMapOf<String, Any?>()
    private var clock = 0L
    private val repository = repository()

    /** Another one over the same files is the app started again. */
    private fun repository() =
        SharedPreferencesPlaybackProgressRepository(prefs(positions), prefs(details), prefs(finishes), prefs(site)) { ++clock }

    private suspend fun unfinished() = repository.history.first().unfinished
    private suspend fun finished(from: SharedPreferencesPlaybackProgressRepository = repository) =
        from.history.first().viewed.filterValues { it.progress == null }.keys

    private fun video(id: String) = WatchedVideo(id, "v$id", "blog", "Видео \"$id\"", "Автор", null, 0, 600_000, 0, publishedAt = 1_700_000_000)

    @Test fun `a video appears after a real checkpoint, newest first, and leaves when finished`() = runBlocking {
        repository.remember(video("a"), siteSeconds = 0)
        repository.remember(video("b"), siteSeconds = 0)
        assertTrue("Opening alone is not watching", unfinished().isEmpty())

        repository.save("a", "va", 60_000, 600_000)
        repository.save("b", "vb", 90_000, 600_000)
        repository.save("a", "va", 120_000, 600_000)
        val list = unfinished()
        assertEquals(listOf("a", "b"), list.map { it.postId })
        assertEquals("Видео \"a\"", list.first().title)
        assertEquals(0.2f, list.first().fraction, 0.001f)
        assertEquals(1_700_000_000, list.first().publishedAt)

        repository.save("a", "va", 590_000, 600_000)
        assertEquals(listOf("b"), unfinished().map { it.postId })
        repository.finish("b", "vb")
        assertTrue(unfinished().isEmpty())
        assertEquals(setOf("a", "b"), finished())
    }

    @Test fun `only a video seen to the end is finished, and it stays so after a restart`() = runBlocking {
        repository.save("a", "va", 5_000, 600_000)
        repository.save("b", "vb", 560_000, 600_000)
        assertTrue(finished().isEmpty())
        repository.save("b", "vb", 575_000, 600_000)
        assertEquals(setOf("b"), finished(repository()))
        assertEquals(0L, repository.resumePositionMs("b", "vb"))
    }

    @Test fun `a finished video played again can be continued`() = runBlocking {
        repository.remember(video("a"), siteSeconds = 0)
        repository.finish("a", "va")
        repository.save("a", "va", 60_000, 600_000)
        assertEquals(listOf("a"), unfinished().map { it.postId })
        assertEquals(0.1f, repository.history.first().viewed.getValue("a").progress!!, 0.001f)
        repository.finish("a", "va")
        assertEquals(setOf("a"), finished())
    }

    @Test fun `a video watched on the site later gives up the position kept here`() = runBlocking {
        suspend fun open(site: Int): Long {
            repository.remember(video("a"), site)
            return repository.resumePositionMs("a", "va")
        }
        open(site = 100)
        repository.save("a", "va", 200_000, 600_000)
        assertEquals("Nothing happened on the site", 200_000L, open(site = 100))
        assertEquals("Boosty sent no position this time", 200_000L, open(site = 0))
        assertEquals("The old position is not news after that", 200_000L, open(site = 100))
        assertEquals("Watched further on the site", 0L, open(site = 400))
        assertTrue(unfinished().isEmpty())

        repository.finish("a", "va")
        open(site = 400)
        assertEquals(setOf("a"), finished())
        assertEquals("Started over on the site", 0L, open(site = 50))
        assertTrue(finished().isEmpty())
    }

    @Test fun `positions of earlier versions stay until the site moves on`() = runBlocking {
        positions["a:va"] = 42_000L
        repository.remember(video("a"), siteSeconds = 300)
        assertEquals(42_000L, repository.resumePositionMs("a", "va"))
        repository.remember(video("a"), siteSeconds = 310)
        assertEquals(0L, repository.resumePositionMs("a", "va"))
    }

    @Test fun `finished videos do not push out the ones to continue`() = runBlocking {
        repository.remember(video("started"), siteSeconds = 0)
        repository.save("started", "vstarted", 60_000, 600_000)
        repeat(60) {
            repository.remember(video("$it"), siteSeconds = 0)
            repository.finish("$it", "v$it")
        }
        assertEquals(listOf("started"), unfinished().map { it.postId })
        assertEquals(60, finished().size)
        assertTrue(details.size <= 6)
    }

    @Test fun `positions saved by earlier versions still resume`() = runBlocking {
        positions["old:v"] = 42_000L
        assertEquals(42_000L, repository.resumePositionMs("old", "v"))
        assertTrue("There is no title to show for them", unfinished().isEmpty())
    }

    @Test fun `signing out forgets everything`() = runBlocking {
        repository.remember(video("a"), siteSeconds = 0)
        repository.save("a", "va", 60_000, 600_000)
        repository.finish("b", "vb")
        repository.clearAll()
        assertTrue(unfinished().isEmpty())
        assertTrue(finished().isEmpty())
        assertTrue(site.isEmpty())
        assertEquals(0L, repository.resumePositionMs("a", "va"))
    }

    @Test fun `a damaged entry is skipped`() = runBlocking {
        assertNull(decodeWatchedVideo("{oops"))
        details["x:y"] = "{oops"
        positions["x:y"] = 50_000L
        assertTrue(unfinished().isEmpty())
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
