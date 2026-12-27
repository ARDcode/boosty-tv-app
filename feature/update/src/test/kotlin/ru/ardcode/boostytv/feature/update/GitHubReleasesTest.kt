package ru.ardcode.boostytv.feature.update

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class GitHubReleasesTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    private lateinit var releases: GitHubReleases
    private val apk = ByteArray(300_000) { (it * 31).toByte() }
    private val sum = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }

    @Before fun setUp() {
        server.start()
        releases = GitHubReleases(server.url("/releases"), OkHttpClient())
    }
    @After fun tearDown() = server.shutdown()

    private fun release(version: String, body: String, extra: String = "") = """
        {"tag_name":"build-1","draft":false,"prerelease":false,$extra"body":"$body","assets":[
          {"name":"home.png","size":1,"browser_download_url":"${server.url("/home.png")}"},
          {"name":"boosty-tv-v$version.apk","size":${apk.size},"digest":"sha256:$sum","browser_download_url":"${server.url("/$version.apk")}"}]}"""

    private fun answer(vararg items: String) = server.enqueue(MockResponse().setBody(items.joinToString(",", "[", "]")))

    @Test fun `the newest version comes with the changes of all skipped ones`() = runBlocking {
        answer(release("0.7.2", "- Второе"), release("0.7.10", "- Третье"), release("0.7.1", "- Первое"), release("0.07", "- Старое"),
            release("9.0", "- Черновик").replace("\"draft\":false", "\"draft\":true"), """{"body":"- Без файла","assets":[]}""")
        val update = releases.newerThan("0.7.1")!!
        assertEquals("0.7.10", update.version)
        assertEquals(sum, update.sha256)
        assertEquals(listOf("0.7.10", "0.7.2"), update.changes.map { it.version })
        val request = server.takeRequest()
        assertNull("The viewer's session stays with Boosty", request.getHeader("Authorization"))
        assertEquals("BoostyTV", request.getHeader("User-Agent"))
    }

    @Test fun `the installed version being the newest is not an update`() = runBlocking {
        answer(release("0.7.2", "- x"))
        assertNull(releases.newerThan("0.7.2"))
    }

    @Test(expected = IOException::class)
    fun `a refusal is an error, not the absence of updates`(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(403).setBody("{}"))
        releases.newerThan("0.7.2")
    }

    @Test fun `a complete file is stored and progress reaches the end`() = runBlocking {
        val target = File(folder.root, "updates/new.apk")
        val progress = mutableListOf<Float>()
        server.enqueue(MockResponse().setBody(Buffer().write(apk)))
        releases.download(update(), target) { progress += it }
        assertArrayEquals(apk, target.readBytes())
        assertEquals(1f, progress.last())
        assertEquals(progress.sorted(), progress)
    }

    @Test fun `a damaged or cut file is thrown away`() = runBlocking {
        val target = File(folder.root, "new.apk")
        server.enqueue(MockResponse().setBody(Buffer().write(apk.copyOf().also { it[1000] = 0 })))
        assertTrue(runCatching { releases.download(update(), target) {} }.exceptionOrNull() is DamagedUpdateException)
        server.enqueue(MockResponse().setBody(Buffer().write(apk.copyOf(1000))))
        assertTrue(runCatching { releases.download(update(), target) {} }.exceptionOrNull() is DamagedUpdateException)
        assertFalse(target.exists())
        assertTrue(folder.root.listFiles().orEmpty().isEmpty())
    }

    @Test fun `cancelling breaks a stalled download at once and leaves nothing`() = runBlocking {
        server.enqueue(MockResponse().setBody(Buffer().write(apk)).throttleBody(10_000, 3, TimeUnit.SECONDS))
        val started = CompletableDeferred<Unit>()
        val job = launch(Dispatchers.Default) {
            releases.download(update(), File(folder.root, "new.apk")) { if (it > 0f) started.complete(Unit) }
        }
        withTimeout(5_000) { started.await() }
        withTimeout(1_000) { job.cancelAndJoin() }
        assertTrue(folder.root.listFiles().orEmpty().isEmpty())
    }

    private fun update() = AppUpdate("1.0", server.url("/a.apk").toString(), apk.size.toLong(), sum, emptyList())
}
