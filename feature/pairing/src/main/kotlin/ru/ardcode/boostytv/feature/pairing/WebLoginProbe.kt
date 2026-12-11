package ru.ardcode.boostytv.feature.pairing

import java.net.URLDecoder

/**
 * Pure helpers for the on-TV web sign-in. Kept free of Android types so they
 * can be unit-tested on the JVM.
 */
internal object WebLoginProbe {

    /**
     * Reads Boosty's stored session from the page.
     *
     * Each value goes through encodeURIComponent and the two are joined with
     * '|'. That keeps the result trivially parseable without a JSON library:
     * encodeURIComponent never emits quotes, backslashes or '|', so the
     * JSON-string wrapper evaluateJavascript adds is just a pair of quotes.
     */
    const val READ_SESSION_JS = """
        (function () {
          try {
            var a = localStorage.getItem('auth') || '';
            var c = localStorage.getItem('_clientId') || '';
            return encodeURIComponent(a) + '|' + encodeURIComponent(c);
          } catch (e) { return ''; }
        })();
    """

    /**
     * Opens Boosty's own sign-in dialog so the user lands straight on the
     * provider buttons instead of the marketing page. Returns what it did.
     */
    const val OPEN_LOGIN_DIALOG_JS = """
        (function () {
          try {
            if (localStorage.getItem('auth')) return 'signed-in';
            var nodes = document.querySelectorAll('button, a');
            for (var i = 0; i < nodes.length; i++) {
              var t = (nodes[i].innerText || '').trim();
              var label = t.toLowerCase();
              if (label === 'войти' || label === 'log in' || label === 'sign in') {
                nodes[i].click(); return 'clicked';
              }
            }
            return 'not-found';
          } catch (e) { return 'error'; }
        })();
    """

    /** Host and the first part of the visible text, for spotting Google's refusal page. */
    const val READ_PAGE_JS = """
        (function () {
          try {
            var text = document.body ? document.body.innerText.slice(0, 4000) : '';
            return encodeURIComponent(location.host) + '|' + encodeURIComponent(text);
          } catch (e) { return ''; }
        })();
    """

    /** Splits the `a|b` result of the scripts above into its two decoded parts. */
    fun splitPair(raw: String?): Pair<String, String> {
        val unwrapped = raw?.trim()?.removeSurrounding("\"").orEmpty()
        if (unwrapped.isEmpty() || unwrapped == "null") return "" to ""
        val separator = unwrapped.indexOf('|')
        if (separator < 0) return decode(unwrapped) to ""
        return decode(unwrapped.substring(0, separator)) to decode(unwrapped.substring(separator + 1))
    }

    /** Boosty's stored values, or null until both are present. */
    fun sessionValues(raw: String?): Pair<String, String>? {
        val (auth, clientId) = splitPair(raw)
        val authValue = auth.takeIf { it.isNotBlank() && it != "null" } ?: return null
        val clientValue = clientId.trim().trim('"').takeIf { it.isNotBlank() && it != "null" } ?: return null
        return authValue to clientValue
    }

    /**
     * True when Google has refused to sign in inside an embedded browser.
     *
     * Google shows a dedicated page for this rather than an HTTP error, so the
     * only signal is its wording, matched loosely in English and Russian.
     */
    fun isGoogleRefusal(host: String, text: String): Boolean {
        if (!host.endsWith("google.com")) return false
        val lower = text.lowercase()
        return GOOGLE_REFUSAL_MARKERS.any { it in lower }
    }

    private val GOOGLE_REFUSAL_MARKERS = listOf(
        "disallowed_useragent",
        "may not be secure",
        "browser or app may not be secure",
        "может быть небезопасн",
        "небезопасным",
        "couldn't sign you in",
        "couldn’t sign you in",
        "не удалось выполнить вход",
    )

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
}
