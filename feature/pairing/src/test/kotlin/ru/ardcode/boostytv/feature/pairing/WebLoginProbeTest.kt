package ru.ardcode.boostytv.feature.pairing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLEncoder

/**
 * evaluateJavascript hands back the script's result JSON-encoded. Getting the
 * unwrapping wrong presents as a sign-in that never completes -- the page has
 * succeeded and the app simply cannot read it.
 */
class WebLoginProbeTest {

    /** What the page script produces, wrapped the way evaluateJavascript wraps it. */
    private fun probeResult(auth: String, clientId: String): String {
        fun component(v: String) = URLEncoder.encode(v, "UTF-8")
            .replace("+", "%20") // encodeURIComponent encodes spaces as %20
        return "\"" + component(auth) + "|" + component(clientId) + "\""
    }

    @Test
    fun `reads both values from the wrapped probe result`() {
        val auth = """{"accessToken":"a.b.c","refreshToken":"r","expiresAt":1900000000}"""
        val values = WebLoginProbe.sessionValues(probeResult(auth, "abc-123"))
        assertEquals(auth to "abc-123", values)
    }

    @Test
    fun `a pipe inside a value does not split it`() {
        val values = WebLoginProbe.sessionValues(probeResult("x|y", "id"))
        assertEquals("x|y" to "id", values)
    }

    @Test
    fun `nothing is reported before sign-in finishes`() {
        assertNull(WebLoginProbe.sessionValues(probeResult("", "")))
        assertNull(WebLoginProbe.sessionValues(probeResult("{}", "")))
        assertNull(WebLoginProbe.sessionValues(probeResult("", "id")))
    }

    @Test
    fun `null, empty and garbage results are safe`() {
        assertNull(WebLoginProbe.sessionValues(null))
        assertNull(WebLoginProbe.sessionValues("null"))
        assertNull(WebLoginProbe.sessionValues("\"\""))
        assertNull(WebLoginProbe.sessionValues("\"%E0%A4%A\""))
    }

    @Test
    fun `a quoted client id is unwrapped`() {
        val values = WebLoginProbe.sessionValues(probeResult("{\"accessToken\":\"a\"}", "\"abc\""))
        assertEquals("abc", values?.second)
    }

    @Test
    fun `google refusal is recognised in english and russian`() {
        assertTrue(WebLoginProbe.isGoogleRefusal("accounts.google.com",
            "Couldn’t sign you in\nThis browser or app may not be secure."))
        assertTrue(WebLoginProbe.isGoogleRefusal("accounts.google.com",
            "Не удалось выполнить вход. Этот браузер или приложение может быть небезопасным."))
        assertTrue(WebLoginProbe.isGoogleRefusal("accounts.google.com", "Error 403: disallowed_useragent"))
    }

    @Test
    fun `an ordinary google page is not a refusal`() {
        assertFalse(WebLoginProbe.isGoogleRefusal("accounts.google.com", "Sign in\nEmail or phone\nNext"))
    }

    @Test
    fun `refusal wording on another site is ignored`() {
        assertFalse(WebLoginProbe.isGoogleRefusal("boosty.to", "This browser or app may not be secure"))
    }
}
