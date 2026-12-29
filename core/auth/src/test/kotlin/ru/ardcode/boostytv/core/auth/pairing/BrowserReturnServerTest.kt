package ru.ardcode.boostytv.core.auth.pairing

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ardcode.boostytv.core.domain.auth.SocialCode
import ru.ardcode.boostytv.core.domain.auth.SocialProvider
import ru.ardcode.boostytv.core.domain.auth.pairing.BrowserSignIn
import java.io.IOException
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

class BrowserReturnServerTest {
    private val server = BrowserReturnServer("ru.ardcode.boostytv")
    private val results = CopyOnWriteArrayList<BrowserSignIn.Result>()

    @After fun tearDown() = server.stop()

    /** The state and port inside the address the browser is sent to. */
    private fun attempt(provider: SocialProvider = SocialProvider.GOOGLE): Pair<String, Int> = runBlocking {
        val query = URI(server.start(provider) { results += it }).rawQuery
        val state = query.split('&').first { it.startsWith("state=") }.removePrefix("state=")
            .let { URLDecoder.decode(it, "UTF-8") }
        val port = Regex(""""redirectToLocalhost":"127\.0\.0\.1:(\d+)"""")
            .find(String(Base64.getDecoder().decode(state)))!!.groupValues[1].toInt()
        state to port
    }

    private fun get(port: Int, path: String): HttpResponse =
        Socket("127.0.0.1", port).use { MiniHttpClient.request(it, "127.0.0.1:$port", "GET", path) }

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")

    @Test(timeout = 10_000)
    fun `the browser brings the code back once`() {
        val (state, port) = attempt()
        val path = "/app/oauth_redirect?state=${enc(state)}&code=4%2F0AVG7fiQ-good-code&scope=email"
        repeat(2) {
            val page = get(port, path)
            assertEquals(200, page.status)
            assertTrue(page.body.contains("Вход получен"))
            assertTrue(page.body.contains("package=ru.ardcode.boostytv;"))
            assertFalse("The code must not stay on the page", page.body.contains("good-code"))
        }
        assertEquals(
            listOf<BrowserSignIn.Result>(BrowserSignIn.Result.Code(SocialCode(SocialProvider.GOOGLE, "4/0AVG7fiQ-good-code"))),
            results,
        )
    }

    @Test(timeout = 10_000)
    fun `a twitch code is reported as twitch`() {
        val (state, port) = attempt(SocialProvider.TWITCH)
        get(port, "/app/oauth_redirect?code=tw1tchc0de0123456789abcdef&state=${enc(state)}")
        assertEquals(
            listOf<BrowserSignIn.Result>(BrowserSignIn.Result.Code(SocialCode(SocialProvider.TWITCH, "tw1tchc0de0123456789abcdef"))),
            results,
        )
    }

    @Test(timeout = 10_000)
    fun `a cancelled sign-in is told apart from an error`() {
        val (state, port) = attempt()
        assertTrue(get(port, "/app/oauth_redirect?error=access_denied&state=${enc(state)}").body.contains("Вход не выполнен"))
        assertEquals(listOf<BrowserSignIn.Result>(BrowserSignIn.Result.Cancelled), results)
    }

    @Test(timeout = 10_000)
    fun `other pages, other attempts and stray requests are refused`() {
        val (old, _) = attempt()
        val (_, port) = attempt()
        assertEquals(400, get(port, "/app/oauth_redirect?state=${enc(old)}&code=4%2F0AVG7fiQ-other-code").status)
        assertEquals(400, get(port, "/app/oauth_redirect?code=4%2F0AVG7fiQ-other-code").status)
        assertEquals(404, get(port, "/favicon.ico").status)
        assertTrue(results.isEmpty())
    }

    @Test(timeout = 10_000)
    fun `nobody listens after the sign-in is over`() {
        val (_, port) = attempt()
        server.stop()
        assertThrows(IOException::class.java) { get(port, "/app/oauth_redirect") }
    }
}
