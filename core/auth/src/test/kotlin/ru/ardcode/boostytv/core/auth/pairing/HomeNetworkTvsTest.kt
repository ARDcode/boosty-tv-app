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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ru.ardcode.boostytv.core.domain.auth.SocialCode
import ru.ardcode.boostytv.core.domain.auth.SocialLogin
import ru.ardcode.boostytv.core.domain.auth.SocialLoginException
import ru.ardcode.boostytv.core.domain.auth.SocialProvider
import ru.ardcode.boostytv.core.domain.auth.pairing.PairingStartResult
import ru.ardcode.boostytv.core.domain.auth.pairing.TvConnectionException
import ru.ardcode.boostytv.core.domain.auth.pairing.TvSearchResult
import ru.ardcode.boostytv.core.domain.auth.pairing.WaitingTv
import ru.ardcode.boostytv.core.model.Session
import java.io.IOException
import java.net.ConnectException
import java.net.Socket
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

/** The phone against the TV's real server, the one that also serves the QR page. */
class HomeNetworkTvsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val exchanged = CopyOnWriteArrayList<SocialCode>()
    private val paired = CopyOnWriteArrayList<Session>()
    private val asked = CopyOnWriteArrayList<String>()
    private val servers = mutableListOf<PairingServer>()
    private val good = SocialCode(SocialProvider.GOOGLE, "4/0AVG7fiQ+good/code")

    private val login = object : SocialLogin {
        override suspend fun exchange(code: SocialCode, deviceId: String): Session {
            exchanged += code
            if (code.code.startsWith("4/used")) throw SocialLoginException("Код входа уже использован.")
            return Session("tv-access", "tv-refresh", 0, deviceId)
        }
    }

    @Before fun setup() {
        mockkStatic(Log::class)
        every { Log.d(any(), any<String>()) } returns 0
        every { Log.w(any(), any<String>()) } returns 0
        mockkObject(PairingCrypto)
        every { PairingCrypto.newKey() } returns ByteArray(32) { (it * 7 + 250).toByte() }
        every { PairingCrypto.encodeKey(any()) } answers { Base64.getUrlEncoder().withoutPadding().encodeToString(firstArg()) }
        every { PairingCrypto.decodeKey(any()) } answers { Base64.getUrlDecoder().decode(firstArg<String>()) }
        // Android's Base64 is the only part of the sealing missing on the JVM.
        mockkStatic(android.util.Base64::class)
        every { android.util.Base64.encodeToString(any(), any()) } answers { Base64.getEncoder().encodeToString(firstArg()) }
        every { android.util.Base64.decode(any<String>(), any()) } answers { Base64.getDecoder().decode(firstArg<String>()) }
    }

    @After fun tearDown() {
        servers.forEach { it.stop() }
        scope.cancel()
        unmockkStatic(Log::class)
        unmockkStatic(android.util.Base64::class)
        unmockkObject(PairingCrypto)
    }

    private fun tv(): Int = runBlocking {
        val address = mockk<LanAddress>()
        every { address.find() } returns LanAddress.Result.Found("127.0.0.1", "test")
        val server = PairingServer(Json, scope, address, socialLogin = login).also { servers += it }
        (server.start(onPaired = { paired += it }) as PairingStartResult.Ready).offer.port
    }

    /** A home where only the listed hosts answer, each on its own local port. */
    private fun home(vararg hosts: Pair<String, Int>, own: String = "192.168.1.20") = object : HomeNetwork {
        override val address = own
        override fun connect(host: String, port: Int, timeoutMillis: Int): Socket {
            asked += host
            return Socket("127.0.0.1", hosts.toMap()[host] ?: throw ConnectException("nobody"))
        }
    }

    @Test(timeout = 20_000)
    fun `finds the waiting tv among the neighbours and signs it in`() = runBlocking {
        val network = home("192.168.1.77" to tv())
        val tvs = HomeNetworkTvs({ network })
        val found = (tvs.find() as TvSearchResult.Found).tvs
        assertEquals(listOf(WaitingTv("192.168.1.77", 8765)), found)
        assertFalse("The phone does not ask itself", "192.168.1.20" in asked)
        assertEquals(253, asked.size)

        tvs.sendCode(found.single(), good)
        assertEquals(good, exchanged.single())
        assertEquals("tv-access", paired.single().accessToken)
    }

    @Test(timeout = 20_000)
    fun `a sign-in finished on the phone reaches the tv whole and sealed`() = runBlocking {
        val sent = java.io.ByteArrayOutputStream()
        val real = home("192.168.1.77" to tv())
        val watched = object : HomeNetwork by real {
            override fun connect(host: String, port: Int, timeoutMillis: Int): Socket {
                val socket = real.connect(host, port, timeoutMillis)
                return object : Socket() {
                    override fun getInputStream() = socket.getInputStream()
                    override fun getOutputStream() = object : java.io.FilterOutputStream(socket.getOutputStream()) {
                        override fun write(bytes: ByteArray) { sent.write(bytes); out.write(bytes) }
                    }
                    override fun setSoTimeout(timeout: Int) { socket.soTimeout = timeout }
                    override fun close() = socket.close()
                }
            }
        }
        val session = Session("phone-access", "phone-\"refresh\"", 1_900_000_000, "3f0c-device")
        HomeNetworkTvs({ watched }).sendSession(WaitingTv("192.168.1.77", 8765), session)

        assertEquals(session, paired.single())
        assertTrue("The TV does not exchange anything", exchanged.isEmpty())
        val traffic = sent.toString("UTF-8")
        assertTrue(traffic.contains("POST /pair "))
        assertFalse("Tokens must not be readable on the way", traffic.contains("phone-access") || traffic.contains("refresh"))
    }

    @Test(timeout = 20_000)
    fun `other devices on the same port are skipped`() = runBlocking {
        val printer = MiniHttpServer(0) { HttpResponse.html("<form action=\"/print\">") }
        val silent = MiniHttpServer(0) { HttpResponse.notFound() }
        try {
            val network = home("192.168.1.5" to printer.start(), "192.168.1.6" to silent.start(), "192.168.1.7" to tv())
            val found = (HomeNetworkTvs({ network }).find() as TvSearchResult.Found).tvs
            assertEquals(listOf(WaitingTv("192.168.1.7", 8765)), found)
        } finally {
            printer.stop()
            silent.stop()
        }
    }

    @Test
    fun `without a home network there is nothing to search`() = runBlocking {
        assertEquals(TvSearchResult.NoNetwork, HomeNetworkTvs({ null }).find())
        assertNull(HomeNetworkTvs({ null }).check("192.168.1.77", 8765))
    }

    @Test(timeout = 20_000)
    fun `an address from a link must be at home`() = runBlocking {
        val port = tv()
        val outside = listOf("8.8.8.8", "172.32.0.1", "100.128.0.1", "192.169.0.1", "evil.example", "010.0.0.5",
            "10.0.0", "10.0.0.256", "127.0.0.1", "")
        val home = listOf("192.168.1.77", "10.1.2.3", "172.16.0.9", "100.64.3.4")
        val tvs = HomeNetworkTvs({ home(*(outside + home).map { it to port }.toTypedArray()) })
        for (host in outside) assertNull(host, tvs.check(host, 8765))
        assertTrue("Nothing outside is even contacted", asked.isEmpty())
        for (host in home) assertEquals(WaitingTv(host, 8765), tvs.check(host, 8765))
        assertNull(tvs.check("192.168.1.77", 0))

        // Some providers give the whole home public-looking addresses.
        val odd = HomeNetworkTvs({ home("45.10.20.30" to port, own = "45.10.20.7") })
        assertEquals(WaitingTv("45.10.20.30", 9000), odd.check("45.10.20.30", 9000))
    }

    @Test(timeout = 20_000)
    fun `refusals and a tv that went away are explained`() = runBlocking {
        val network = home("192.168.1.77" to tv())
        val tvs = HomeNetworkTvs({ network })
        val tv = WaitingTv("192.168.1.77", 8765)
        assertEquals("Код входа уже использован.", failure { tvs.sendCode(tv, SocialCode(SocialProvider.GOOGLE, "4/used-0123456789")) })
        assertTrue(paired.isEmpty())

        servers.forEach { it.stop() }
        assertTrue(failure { tvs.sendCode(tv, good) }.contains("больше не ждёт"))
        assertTrue(failure { HomeNetworkTvs({ null }).sendCode(tv, good) }.contains("Wi-Fi"))
    }

    private suspend fun failure(action: suspend () -> Unit): String =
        try { action(); error("Expected a refusal") } catch (e: TvConnectionException) { e.message.orEmpty() }

    @Test(timeout = 10_000)
    fun `a cut off answer is an error, not half a page`() {
        val listener = java.net.ServerSocket(0)
        val worker = kotlin.concurrent.thread {
            listener.accept().use {
                it.getInputStream().read()
                it.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 100\r\n\r\nhalf".toByteArray())
            }
        }
        try {
            org.junit.Assert.assertThrows(IOException::class.java) {
                Socket("127.0.0.1", listener.localPort).use { MiniHttpClient.request(it, "tv", "GET", "/link") }
            }
        } finally {
            listener.close()
            worker.join()
        }
    }
}
