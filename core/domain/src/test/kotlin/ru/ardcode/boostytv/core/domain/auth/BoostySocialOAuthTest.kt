package ru.ardcode.boostytv.core.domain.auth

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import java.net.URLDecoder

class BoostySocialOAuthTest {
    private val device = "5a0c7f1e-2b2d-4c38-9d0e-0a6f0f6f1c11"

    private fun query(url: String): Map<String, String> = URI(url).rawQuery.split('&').associate {
        val (key, value) = it.split('=', limit = 2)
        key to URLDecoder.decode(value, "UTF-8")
    }

    @Test
    fun `google address uses boosty client and redirect with a state boosty does not know`() {
        val url = BoostySocialOAuth.authorizeUrl(SocialProvider.GOOGLE, device)
        assertTrue(url.startsWith("https://accounts.google.com/o/oauth2/v2/auth?"))
        val params = query(url)
        assertEquals(BoostySocialOAuth.GOOGLE_CLIENT_ID, params["client_id"])
        assertEquals("https://boosty.to/app/oauth_redirect", params["redirect_uri"])
        assertEquals("code", params["response_type"])
        assertEquals("email profile", params["scope"])

        // Boosty's redirect page runs atob + JSON.parse on it; it must parse
        // but name a provider Boosty does not have.
        val json = String(Base64.decode(params.getValue("state"))!!, Charsets.UTF_8)
        assertEquals("""{"unregId":"web:$device","providerCode":"boostytv-google"}""", json)
    }

    @Test
    fun `pasted redirect address yields the code and the provider from state`() {
        val state = BoostySocialOAuth.state(SocialProvider.GOOGLE, device)
        val pasted = "https://boosty.to/app/oauth_redirect?state=${java.net.URLEncoder.encode(state, "UTF-8")}" +
            "&code=4%2F0AVG7fiQabcdefghijklmnop&scope=email%20profile&authuser=0&prompt=consent"
        val parsed = BoostySocialOAuth.parse(pasted) as BoostySocialOAuth.Parsed.Code
        assertEquals(SocialCode(SocialProvider.GOOGLE, "4/0AVG7fiQabcdefghijklmnop"), parsed.value)
    }

    @Test
    fun `unencoded state and fragment form are accepted`() {
        val state = BoostySocialOAuth.state(SocialProvider.GOOGLE, device)
        val pasted = "  boosty.to/app/oauth_redirect#code=4/0AVG7fiQ+abc0123456789&state=$state  "
        val parsed = BoostySocialOAuth.parse(pasted) as BoostySocialOAuth.Parsed.Code
        assertEquals(SocialCode(SocialProvider.GOOGLE, "4/0AVG7fiQ+abc0123456789"), parsed.value)
    }

    @Test
    fun `a bare code is accepted, percent-encoded or not`() {
        for (pasted in listOf("4/0AVG7fiQabcdefghijklmnop", "4%2F0AVG7fiQabcdefghijklmnop")) {
            val parsed = BoostySocialOAuth.parse(pasted) as BoostySocialOAuth.Parsed.Code
            assertEquals(SocialCode(SocialProvider.GOOGLE, "4/0AVG7fiQabcdefghijklmnop"), parsed.value)
        }
    }

    @Test
    fun `provider errors and unrelated text are reported, not exchanged`() {
        assertEquals(
            BoostySocialOAuth.Parsed.ProviderError("access_denied"),
            BoostySocialOAuth.parse("https://boosty.to/app/oauth_redirect?error=access_denied&state=x"),
        )
        assertEquals(BoostySocialOAuth.Parsed.NotRecognised, BoostySocialOAuth.parse("https://boosty.to/"))
        assertEquals(BoostySocialOAuth.Parsed.NotRecognised, BoostySocialOAuth.parse("hello there"))
        assertEquals(BoostySocialOAuth.Parsed.NotRecognised, BoostySocialOAuth.parse(""))
    }

    @Test
    fun `state written by boosty itself is not taken for ours`() {
        val boostyState = Base64.encode("""{"unregId":"web:x","providerCode":"google"}""".toByteArray())
        assertNull(BoostySocialOAuth.providerFromState(boostyState))
    }

    @Test
    fun `state for the app on this phone names a known provider and the local address`() {
        val state = BoostySocialOAuth.appState(SocialProvider.GOOGLE, device, 41234, "nonce-1")
        // Boosty's page stops at an unknown provider before it looks at the address.
        assertEquals(
            """{"unregId":"web:$device","providerCode":"google","redirectToLocalhost":"127.0.0.1:41234","nonce":"nonce-1"}""",
            String(Base64.decode(state)!!, Charsets.UTF_8),
        )
        val params = query(BoostySocialOAuth.authorizeUrlWithState(SocialProvider.GOOGLE, state))
        assertEquals(state, params["state"])
        assertEquals("https://boosty.to/app/oauth_redirect", params["redirect_uri"])
    }

    @Test
    fun `twitch uses boosty client and its code is not taken for a google one`() {
        val state = BoostySocialOAuth.appState(SocialProvider.TWITCH, device, 41234, "nonce-1")
        val url = BoostySocialOAuth.authorizeUrlWithState(SocialProvider.TWITCH, state)
        assertTrue(url.startsWith("https://id.twitch.tv/oauth2/authorize?"))
        val params = query(url)
        assertEquals(BoostySocialOAuth.TWITCH_CLIENT_ID, params["client_id"])
        assertEquals("user:read:email", params["scope"])
        assertTrue(String(Base64.decode(state)!!, Charsets.UTF_8).contains(""""providerCode":"twitch""""))

        val answer = "code=tw1tchc0de0123456789abcdef&scope=user%3Aread%3Aemail&state=${java.net.URLEncoder.encode(state, "UTF-8")}"
        assertEquals(
            BoostySocialOAuth.Parsed.Code(SocialCode(SocialProvider.TWITCH, "tw1tchc0de0123456789abcdef")),
            BoostySocialOAuth.parseAppReturn(answer, state, SocialProvider.TWITCH),
        )
    }

    @Test
    fun `only the answer to this very attempt is read`() {
        val state = BoostySocialOAuth.appState(SocialProvider.GOOGLE, device, 41234, "nonce-1")
        val other = BoostySocialOAuth.appState(SocialProvider.GOOGLE, device, 41234, "nonce-2")
        fun query(state: String) = "state=${java.net.URLEncoder.encode(state, "UTF-8")}&code=4%2F0AVG7fiQabcdefghijklmnop"
        val code = SocialCode(SocialProvider.GOOGLE, "4/0AVG7fiQabcdefghijklmnop")

        assertEquals(BoostySocialOAuth.Parsed.Code(code), BoostySocialOAuth.parseAppReturn(query(state), state, SocialProvider.GOOGLE))
        assertEquals(BoostySocialOAuth.Parsed.NotRecognised, BoostySocialOAuth.parseAppReturn(query(other), state, SocialProvider.GOOGLE))
        assertEquals(BoostySocialOAuth.Parsed.NotRecognised, BoostySocialOAuth.parseAppReturn("code=4%2F0AVG7fiQabcdefgh", state, SocialProvider.GOOGLE))
        assertEquals(BoostySocialOAuth.Parsed.NotRecognised, BoostySocialOAuth.parseAppReturn("", state, SocialProvider.GOOGLE))
        // What the phone sends on is what every TV version already reads.
        assertEquals(BoostySocialOAuth.Parsed.Code(code), BoostySocialOAuth.parse(BoostySocialOAuth.redirectAddress(code)))
    }

    @Test
    fun `base64 round trips every padding length`() {
        for (size in 0..7) {
            val bytes = ByteArray(size) { (it * 37 + 200).toByte() }
            assertArrayEquals(bytes, Base64.decode(Base64.encode(bytes)))
        }
        assertEquals("eyJhIjoxfQ==", Base64.encode("""{"a":1}""".toByteArray()))
        assertNull(Base64.decode("not base64!"))
    }
}
