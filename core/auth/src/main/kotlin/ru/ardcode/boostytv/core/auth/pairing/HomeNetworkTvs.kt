package ru.ardcode.boostytv.core.auth.pairing

import android.net.Network
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import ru.ardcode.boostytv.core.domain.auth.BoostySocialOAuth
import ru.ardcode.boostytv.core.domain.auth.SocialCode
import ru.ardcode.boostytv.core.domain.auth.pairing.PairingOffer
import ru.ardcode.boostytv.core.domain.auth.pairing.TvConnection
import ru.ardcode.boostytv.core.domain.auth.pairing.TvConnectionException
import ru.ardcode.boostytv.core.domain.auth.pairing.TvSearchResult
import ru.ardcode.boostytv.core.domain.auth.pairing.WaitingTv
import ru.ardcode.boostytv.core.model.Session
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URLEncoder

/**
 * Finds TVs with an open sign-in screen and hands them the sign-in.
 *
 * It simply asks the neighbours in the phone's own /24: the TV always listens
 * on the same port. That needs nothing new from the TV, so TVs that have not
 * been updated and Apple TV are found as well, and it works behind routers
 * that drop multicast. A TV in a bigger network is reached through its QR code.
 *
 * The TV is recognised, and its one-time key read, from the very page a
 * browser gets at `/link`.
 */
internal class HomeNetworkTvs(
    /** The network this phone is on right now, or null. */
    private val currentNetwork: () -> HomeNetwork?,
    private val port: Int = TV_PORT,
) : TvConnection {

    @OptIn(ExperimentalCoroutinesApi::class)
    private val lookups = Dispatchers.IO.limitedParallelism(PARALLEL_LOOKUPS)

    override suspend fun find(): TvSearchResult {
        val network = withContext(Dispatchers.IO) { currentNetwork() } ?: return TvSearchResult.NoNetwork
        val tvs = coroutineScope {
            neighbours(network.address).map { host ->
                async(lookups) {
                    WaitingTv(host, port).takeIf { pairingPath(network, it, LOOKUP_TIMEOUT_MILLIS) != null }
                }
            }.awaitAll()
        }
        return TvSearchResult.Found(tvs.filterNotNull())
    }

    override suspend fun check(host: String, port: Int): WaitingTv? = withContext(Dispatchers.IO) {
        // The address may come from a link on any web page. A code must never
        // leave the home network, whatever that link says.
        val network = currentNetwork() ?: return@withContext null
        if (port !in 1..65535 || !isHomeAddress(host, network.address)) return@withContext null
        WaitingTv(host, port).takeIf { pairingPath(network, it, CHECK_TIMEOUT_MILLIS) != null }
    }

    override suspend fun sendCode(tv: WaitingTv, code: SocialCode) {
        val address = URLEncoder.encode(BoostySocialOAuth.redirectAddress(code), "UTF-8")
        deliver(tv) { pagePath -> pagePath + PairingServer.CODE_SUFFIX to "url=$address" }
    }

    override suspend fun sendSession(tv: WaitingTv, session: Session) = deliver(tv) { pagePath ->
        // The shape Boosty's own site keeps it in, which is what the bookmark sends.
        val auth = buildJsonObject {
            put("accessToken", session.accessToken)
            put("refreshToken", session.refreshToken)
            put("expiresAt", session.expiresAt)
        }
        val payload = buildJsonObject {
            put("auth", auth.toString())
            put("clientId", session.deviceId)
        }
        val key = PairingCrypto.decodeKey(pagePath.removePrefix("${PairingPage.PAIR_PREFIX}/"))
        PairingServer.SEALED_PATH to PairingCrypto.seal(key, payload.toString())
    }

    /** @param message where to post what, given the TV's current `/p/{key}`. */
    private suspend fun deliver(tv: WaitingTv, message: (String) -> Pair<String, String>) = withContext(Dispatchers.IO) {
        // Read again rather than remembered: reopening the screen on the TV
        // replaces the key.
        val network = currentNetwork() ?: throw TvConnectionException(NO_NETWORK)
        val path = pairingPath(network, tv, CHECK_TIMEOUT_MILLIS) ?: throw TvConnectionException(NOT_WAITING)
        val (target, body) = message(path)
        val response = try {
            network.request(tv, CHECK_TIMEOUT_MILLIS, EXCHANGE_TIMEOUT_MILLIS, "POST", target, body)
        } catch (e: IOException) {
            Log.w(TAG, "The TV did not answer: ${e::class.java.simpleName}")
            throw TvConnectionException("Телевизор не ответил. Проверьте, открыт ли на нём экран с QR-кодом, и повторите вход.")
        }
        if (response.status != 200) {
            throw TvConnectionException(response.body.takeIf { it != "rejected" && it.length in 1..300 && '<' !in it }
                ?: "Телевизор не принял вход. Откройте на нём экран с QR-кодом заново и повторите.")
        }
    }

    /** `/p/{key}` of a TV that can finish a Google sign-in, or null when nobody like that answers. */
    private fun pairingPath(network: HomeNetwork, tv: WaitingTv, timeoutMillis: Int): String? = try {
        val page = network.request(tv, timeoutMillis, CHECK_TIMEOUT_MILLIS, "GET", PairingOffer.LINK_PATH, null)
        if (page.status == 200) CODE_FORM.find(page.body)?.groupValues?.get(1) else null
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        null // The usual answer: nothing is there.
    } catch (e: RuntimeException) {
        Log.d(TAG, "Lookup failed: ${e::class.java.simpleName}")
        null
    }

    private fun HomeNetwork.request(
        tv: WaitingTv, connectMillis: Int, readMillis: Int, method: String, path: String, body: String?,
    ): HttpResponse = connect(tv.host, tv.port, connectMillis).use { socket ->
        socket.soTimeout = readMillis
        MiniHttpClient.request(socket, tv.address, method, path, body)
    }

    /** Private ranges, 100.64.0.0/10 that some providers give the whole home, and the phone's own neighbours. */
    private fun isHomeAddress(host: String, own: String): Boolean {
        val parts = octets(host) ?: return false
        val (a, b) = parts
        return a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 100 && b in 64..127) ||
            octets(own)?.take(3) == parts.take(3)
    }

    internal companion object {
        /** `pairingPort` of the released TV apps, Android and Apple alike. */
        const val TV_PORT = 8765
        private const val TAG = "HomeNetworkTvs"
        private const val PARALLEL_LOOKUPS = 64
        private const val LOOKUP_TIMEOUT_MILLIS = 700
        private const val CHECK_TIMEOUT_MILLIS = 4_000

        /** Longer than the TV itself waits for Boosty. */
        private const val EXCHANGE_TIMEOUT_MILLIS = 40_000
        private const val NO_NETWORK = "Телефон не подключён к домашней сети. Включите Wi-Fi и повторите."
        private const val NOT_WAITING =
            "Телевизор больше не ждёт вход. Откройте на нём экран с QR-кодом и повторите."

        /** The page's form for a pasted address: the code is posted to the same place. */
        private val CODE_FORM = Regex("""<form id="code-form"[^>]* action="(/p/[A-Za-z0-9_-]{20,100})/code"""")

        /** Every other address in the same /24. */
        internal fun neighbours(own: String): List<String> {
            val parts = octets(own) ?: return emptyList()
            val prefix = parts.take(3).joinToString(".")
            return (1..254).filter { it != parts[3] }.map { "$prefix.$it" }
        }

        /** Plain numbers only: a name, or a number with a leading zero, could lead somewhere else. */
        private fun octets(host: String): List<Int>? = host.split('.')
            .map { part -> part.toIntOrNull()?.takeIf { it in 0..255 && it.toString() == part } ?: return null }
            .takeIf { it.size == 4 }
    }
}

/** The phone's own address at home and a way to its neighbours. */
internal interface HomeNetwork {
    val address: String

    /** @throws IOException when nothing answers within [timeoutMillis]. */
    fun connect(host: String, port: Int, timeoutMillis: Int): Socket
}

/** Connections stay on the home network even while the phone's VPN is on. */
internal class AndroidHomeNetwork private constructor(
    override val address: String,
    private val network: Network?,
) : HomeNetwork {

    override fun connect(host: String, port: Int, timeoutMillis: Int): Socket {
        val socket = Socket()
        try {
            // A VPN may forbid going around it. Then the ordinary way is the only one left.
            network?.let { runCatching { it.bindSocket(socket) } }
            socket.connect(InetSocketAddress(host, port), timeoutMillis)
            return socket
        } catch (t: Throwable) {
            runCatching { socket.close() }
            throw t
        }
    }

    companion object {
        fun current(lan: LanAddress): HomeNetwork? = (lan.find() as? LanAddress.Result.Found)
            ?.let { AndroidHomeNetwork(it.ip, lan.networkOf(it.ip)) }
    }
}
