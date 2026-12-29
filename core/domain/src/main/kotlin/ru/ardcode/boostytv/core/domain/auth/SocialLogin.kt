package ru.ardcode.boostytv.core.domain.auth

import ru.ardcode.boostytv.core.model.Session
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Sign-in with Google through Boosty's own OAuth client,
 * finished by the TV instead of the browser.
 *
 * How Boosty's web client does it (checked against boosty.to on 2026-12-11):
 *  1. The provider sends the browser back to [BoostySocialOAuth.REDIRECT_URI]
 *     with `code` and `state`.
 *  2. That page decodes `state` (base64 of a JSON object), looks up its
 *     `providerCode` and calls `GET api.boosty.to/oauth/<provider>/token`
 *     with `code`, `redirect_uri` and `state=web:<deviceId>`. No client secret
 *     is involved: Boosty's server does the provider exchange.
 *
 * The TV builds the provider URL itself with a `providerCode` Boosty does not
 * know. Boosty's page then stops before step 2 and the one-time code stays
 * unused in the address bar. The user copies that address to the TV pairing
 * page and the TV makes the step 2 call with its own device id, so it gets a
 * session of its own rather than a copy of the browser's.
 *
 * On an Android phone with this app installed nothing has to be copied:
 * Boosty's page also reads `redirectToLocalhost` from `state` (their developers
 * use it) and, before step 2, sends the browser on to that address when it is
 * this very device. The app listens there and hands the code to the TV.
 * Checked on 2026-12-28; see [BoostySocialOAuth.appState].
 */
interface SocialLogin {
    /** @throws SocialLoginException with a user-facing message. */
    suspend fun exchange(code: SocialCode, deviceId: String): Session
}

/**
 * Only a safe, user-facing message; never include the code or a token.
 *
 * @param offline Boosty was not reached at all. Both the TV and a phone make
 *   this call, so whoever shows the message says whose connection to check.
 */
class SocialLoginException(message: String, val offline: Boolean = false) : Exception(message)

enum class SocialProvider(
    /** Path segment of Boosty's token endpoint: `/oauth/<tokenPath>/token`. */
    val tokenPath: String,
    internal val authorizeUrl: String,
    internal val clientId: String,
    internal val scope: String,
    internal val extraParams: List<Pair<String, String>>,
) {
    /**
     * The only one on the page behind the QR code, which keeps that page
     * obvious. Boosty's YouTube button is the same Google client with an extra
     * scope.
     */
    GOOGLE(
        tokenPath = "google",
        authorizeUrl = "https://accounts.google.com/o/oauth2/v2/auth",
        clientId = BoostySocialOAuth.GOOGLE_CLIENT_ID,
        scope = "email profile",
        extraParams = listOf("access_type" to "offline", "prompt" to "select_account"),
    ),

    /** Offered by the app on a phone only. */
    TWITCH(
        tokenPath = "twitch",
        authorizeUrl = "https://id.twitch.tv/oauth2/authorize",
        clientId = BoostySocialOAuth.TWITCH_CLIENT_ID,
        scope = "user:read:email",
        extraParams = emptyList(),
    ),
    ;

    /** Lower-case name used in URLs of the pairing page. */
    val slug: String get() = name.lowercase()

    companion object {
        fun fromSlug(slug: String): SocialProvider? = entries.firstOrNull { it.slug == slug.lowercase() }
    }
}

data class SocialCode(val provider: SocialProvider, val code: String) {
    override fun toString(): String = "SocialCode(provider=$provider, code=<${code.length} chars>)"
}

object BoostySocialOAuth {
    /** Registered with every provider by Boosty; it cannot point anywhere else. */
    const val REDIRECT_URI = "https://boosty.to/app/oauth_redirect"

    /** Public client id from boosty.to's page configuration. */
    const val GOOGLE_CLIENT_ID = "353651211265-fujjmvvpmj7odovb2lj5mp1f3bi7juoq.apps.googleusercontent.com"

    /** Public client id from the same place. */
    const val TWITCH_CLIENT_ID = "0ygho4mm643mcotz0al01wdvzs69n9"

    /**
     * Prefix of the `providerCode` written into `state`. Any value Boosty
     * does not recognise keeps its redirect page from spending the code.
     */
    private const val PROVIDER_PREFIX = "boostytv-"

    /** The provider's sign-in page, ready to open in the phone's browser. */
    fun authorizeUrl(provider: SocialProvider, deviceId: String): String =
        authorizeUrlWithState(provider, state(provider, deviceId))

    /** The same page for a browser on a phone where the app waits for the code. See [appState]. */
    fun authorizeUrlWithState(provider: SocialProvider, state: String): String {
        val params = listOf(
            "client_id" to provider.clientId,
            "redirect_uri" to REDIRECT_URI,
            "response_type" to "code",
            "scope" to provider.scope,
            "state" to state,
        ) + provider.extraParams
        return provider.authorizeUrl + "?" + params.joinToString("&") { (key, value) ->
            "${encode(key)}=${encode(value)}"
        }
    }

    /**
     * Same shape as Boosty's own state (base64 of a JSON object), so its
     * redirect page parses it without error and then finds no such provider.
     */
    fun state(provider: SocialProvider, deviceId: String): String {
        val safeDevice = deviceId.filter { it.isLetterOrDigit() || it == '-' }
        val json = """{"unregId":"web:$safeDevice","providerCode":"$PROVIDER_PREFIX${provider.slug}"}"""
        return Base64.encode(json.toByteArray(Charsets.UTF_8))
    }

    /**
     * A state that makes Boosty's page send the browser to the app on this
     * phone. The provider has to be one Boosty knows, or the page stops before
     * looking at the address. [nonce] ties the answer to this attempt: another
     * app or page on the phone cannot slip in a code of its own.
     */
    fun appState(provider: SocialProvider, deviceId: String, port: Int, nonce: String): String {
        require(port in 1..65535) { "Invalid port" }
        require(nonce.isNotEmpty() && nonce.all { it.isLetterOrDigit() || it == '-' }) { "Invalid nonce" }
        val safeDevice = deviceId.filter { it.isLetterOrDigit() || it == '-' }
        val json = """{"unregId":"web:$safeDevice","providerCode":"${provider.slug}",""" +
            """"redirectToLocalhost":"127.0.0.1:$port","nonce":"$nonce"}"""
        return Base64.encode(json.toByteArray(Charsets.UTF_8))
    }

    /** The address [parse] understands, for handing a received code to a TV of any version. */
    fun redirectAddress(code: SocialCode): String = "$REDIRECT_URI?code=${encode(code.code)}"

    /** What Boosty's token endpoint expects as `state`: `<device_os>:<device_id>`. */
    fun unregId(deviceId: String): String = "web:$deviceId"

    sealed interface Parsed {
        data class Code(val value: SocialCode) : Parsed

        /** The provider reported an error instead of a code, for example a cancelled sign-in. */
        data class ProviderError(val error: String) : Parsed

        data object NotRecognised : Parsed
    }

    /**
     * Reads what the user pasted: the whole address of Boosty's redirect page
     * (query or fragment form), or just the code.
     */
    fun parse(input: String, fallback: SocialProvider = SocialProvider.GOOGLE): Parsed {
        val text = input.trim().trim('"', '\'', '<', '>')
        if (text.isEmpty()) return Parsed.NotRecognised

        val params = parameters(text)
        if (params == null) {
            // Not an address: accept a bare code.
            if (text.any { it.isWhitespace() } || text.length < MIN_CODE_LENGTH || text.length > MAX_CODE_LENGTH) {
                return Parsed.NotRecognised
            }
            return Parsed.Code(SocialCode(fallback, decode(text)))
        }

        val code = params["code"]?.takeIf { it.isNotBlank() }
        if (code == null) {
            return params["error"]?.takeIf { it.isNotBlank() }?.let(Parsed::ProviderError)
                ?: Parsed.NotRecognised
        }
        if (code.length > MAX_CODE_LENGTH || code.any { it.isWhitespace() }) return Parsed.NotRecognised
        val provider = params["state"]?.let(::providerFromState) ?: fallback
        return Parsed.Code(SocialCode(provider, code))
    }

    /** Reads what the browser brought to the app; anything without this attempt's [expectedState] is ignored. */
    fun parseAppReturn(query: String, expectedState: String, provider: SocialProvider): Parsed {
        val address = "?$query"
        return if (parameters(address)?.get("state") == expectedState) parse(address, provider) else Parsed.NotRecognised
    }

    /** The provider recorded in a state this app created, or null. */
    internal fun providerFromState(state: String): SocialProvider? {
        // A '+' in base64 turns into a space when a query is decoded loosely.
        val bytes = Base64.decode(state.trim().replace(' ', '+')) ?: return null
        val json = String(bytes, Charsets.UTF_8)
        val providerCode = PROVIDER_CODE.find(json)?.groupValues?.get(1) ?: return null
        if (!providerCode.startsWith(PROVIDER_PREFIX)) return null
        return SocialProvider.fromSlug(providerCode.removePrefix(PROVIDER_PREFIX))
    }

    /** Query and fragment parameters of an address, or null when [text] is not one. */
    private fun parameters(text: String): Map<String, String>? {
        val looksLikeAddress = text.contains("://") || text.startsWith("boosty.to/") ||
            text.contains("oauth_redirect") || text.startsWith("?") || text.contains("code=")
        if (!looksLikeAddress) return null
        val queryStart = text.indexOfAny(charArrayOf('?', '#'))
        val tail = if (queryStart >= 0) text.substring(queryStart + 1) else text
        val result = LinkedHashMap<String, String>()
        for (pair in tail.split('&', '#', '?')) {
            val index = pair.indexOf('=')
            if (index <= 0) continue
            val key = decode(pair.substring(0, index))
            if (key !in result) result[key] = decode(pair.substring(index + 1))
        }
        return result
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value.replace("+", "%2B"), "UTF-8") }.getOrDefault(value)

    private val PROVIDER_CODE = Regex("\"providerCode\"\\s*:\\s*\"([^\"]+)\"")
    private const val MIN_CODE_LENGTH = 16
    private const val MAX_CODE_LENGTH = 512
}

/**
 * Standard base64 with padding. java.util.Base64 only exists from Android 8
 * and this module is plain Kotlin, so it carries its own few lines.
 */
internal object Base64 {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun encode(bytes: ByteArray): String = buildString {
        var index = 0
        while (index < bytes.size) {
            val b0 = bytes[index].toInt() and 0xFF
            val b1 = if (index + 1 < bytes.size) bytes[index + 1].toInt() and 0xFF else -1
            val b2 = if (index + 2 < bytes.size) bytes[index + 2].toInt() and 0xFF else -1
            append(ALPHABET[b0 shr 2])
            append(ALPHABET[((b0 and 0x03) shl 4) or (if (b1 < 0) 0 else b1 shr 4)])
            append(if (b1 < 0) '=' else ALPHABET[((b1 and 0x0F) shl 2) or (if (b2 < 0) 0 else b2 shr 6)])
            append(if (b2 < 0) '=' else ALPHABET[b2 and 0x3F])
            index += 3
        }
    }

    /** Accepts missing padding and the URL-safe alphabet; null when not base64. */
    fun decode(text: String): ByteArray? {
        val clean = text.trimEnd('=').replace('-', '+').replace('_', '/')
        if (clean.length % 4 == 1) return null
        val out = java.io.ByteArrayOutputStream(clean.length * 3 / 4)
        var buffer = 0
        var bits = 0
        for (char in clean) {
            val value = ALPHABET.indexOf(char)
            if (value < 0) return null
            buffer = (buffer shl 6) or value
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }
}
