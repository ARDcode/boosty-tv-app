package ru.ardcode.boostytv.core.auth.pairing

import android.util.Log
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ardcode.boostytv.core.domain.auth.BoostySocialOAuth
import ru.ardcode.boostytv.core.domain.auth.SocialCode
import ru.ardcode.boostytv.core.domain.auth.SocialLogin
import ru.ardcode.boostytv.core.domain.auth.SocialLoginException
import ru.ardcode.boostytv.core.domain.auth.SocialProvider
import ru.ardcode.boostytv.core.domain.auth.pairing.PairingStartResult
import ru.ardcode.boostytv.core.model.Session
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.CopyOnWriteArrayList

class PairingServerSocialTest {

    private class FakeSocialLogin : SocialLogin {
        val calls = CopyOnWriteArrayList<Pair<SocialCode, String>>()
        override suspend fun exchange(code: SocialCode, deviceId: String): Session {
            calls += code to deviceId
            if (code.code.startsWith("4/used")) throw SocialLoginException("Код входа уже использован.")
            return Session("tv-access", "tv-refresh", 0, deviceId)
        }
    }

    private fun request(port: Int, path: String, body: String? = null): Pair<Int, String> {
        val connection = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 2_000
            connection.readTimeout = 5_000
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = connection.responseCode
            val stream = if (code < 400) connection.inputStream else connection.errorStream
            code to (stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: "")
        } finally {
            connection.disconnect()
        }
    }

    @Test(timeout = 10_000)
    fun `pasted redirect address is exchanged by the tv with its own device id`() = runBlocking {
        mockkObject(PairingCrypto)
        mockkStatic(Log::class)
        every { Log.d(any(), any<String>()) } returns 0
        every { Log.w(any(), any<String>()) } returns 0
        every { PairingCrypto.newKey() } returns ByteArray(32)
        every { PairingCrypto.encodeKey(any()) } returns "C".repeat(43)
        val address = mockk<LanAddress>()
        every { address.find() } returns LanAddress.Result.Found("127.0.0.1", "test")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val social = FakeSocialLogin()
        val server = PairingServer(Json, scope, address, socialLogin = social)
        val paired = CopyOnWriteArrayList<Session>()
        try {
            val offer = (server.start(onPaired = { paired += it }) as PairingStartResult.Ready).offer
            val codePath = "/p/${offer.encodedKey}/code"

            val (_, page) = request(offer.port, "/link")
            assertTrue(page.contains("action=\"$codePath\""))
            assertTrue(page.contains("href=\"https://accounts.google.com/o/oauth2/v2/auth?client_id="))
            assertFalse("The social block must be visible", page.contains("id=\"social\" class=\"card\" hidden"))
            assertFalse(page.contains("%%"))

            // Wrong key: never reaches the exchange.
            assertEquals(404, request(offer.port, "/p/${"D".repeat(43)}/code", "url=x").first)

            val (notCode, notCodeText) = request(offer.port, codePath, "url=" + enc("https://boosty.to/"))
            assertEquals(400, notCode)
            assertTrue(notCodeText.contains("нет кода"))

            val (used, usedText) = request(offer.port, codePath, "url=" + enc("4/used-code-0123456789"))
            assertEquals(400, used)
            assertEquals("Код входа уже использован.", usedText)
            assertTrue(paired.isEmpty())

            val state = BoostySocialOAuth.state(SocialProvider.GOOGLE, "ignored")
            val pasted = "https://boosty.to/app/oauth_redirect?state=${enc(state)}&code=4%2F0AVG7fiQ-good-code&scope=email"
            assertEquals(200, request(offer.port, codePath, "url=" + enc(pasted)).first)

            val (exchanged, deviceId) = social.calls.last()
            assertEquals(SocialCode(SocialProvider.GOOGLE, "4/0AVG7fiQ-good-code"), exchanged)
            assertEquals(1, paired.size)
            assertEquals(deviceId, paired.single().deviceId)
            assertTrue("The TV uses its own UUID", Regex("[0-9a-f-]{36}").matches(deviceId))
        } finally {
            server.stop()
            scope.cancel()
            unmockkObject(PairingCrypto)
            unmockkStatic(Log::class)
        }
    }

    @Test
    fun `page without a social login keeps only the bookmark route`() {
        val page = PairingPage.html("E".repeat(43))
        assertTrue(page.contains("id=\"social\" class=\"card\" hidden"))
        assertFalse(page.contains("%%"))
    }

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")
}
