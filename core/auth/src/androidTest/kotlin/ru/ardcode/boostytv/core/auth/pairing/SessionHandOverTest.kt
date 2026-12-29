package ru.ardcode.boostytv.core.auth.pairing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import ru.ardcode.boostytv.core.domain.auth.pairing.PairingStartResult
import ru.ardcode.boostytv.core.domain.auth.pairing.WaitingTv
import ru.ardcode.boostytv.core.model.Session
import java.util.concurrent.CopyOnWriteArrayList

/** A sign-in finished on the phone, with Android's own Base64, ciphers and network rules. */
class SessionHandOverTest {
    private val lan = LanAddress(ApplicationProvider.getApplicationContext<Context>())
    private val phone = HomeNetworkTvs({ AndroidHomeNetwork.current(lan) })
    private val session = Session("test-access", "test-refresh", 1_900_000_000, "00000000-0000-4000-8000-000000000000")

    @Test fun theTvReceivesExactlyWhatThePhoneHas() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val server = PairingServer(Json, scope, lan)
        val paired = CopyOnWriteArrayList<Session>()
        try {
            val offer = (server.start(onPaired = { paired += it }) as PairingStartResult.Ready).offer
            phone.sendSession(WaitingTv(offer.host, offer.port), session)
            assertEquals(listOf(session), paired)
        } finally {
            server.stop()
            scope.cancel()
        }
    }

    /**
     * Opt-in, for a TV app running elsewhere, such as the Apple TV simulator:
     * `-e tv 10.0.2.2:8765`. Signs that TV in with an account that does not exist.
     */
    @Test fun anotherTvAcceptsIt() = runBlocking {
        val tv = InstrumentationRegistry.getArguments().getString("tv")
        assumeTrue("No TV given", tv != null)
        phone.sendSession(WaitingTv(tv!!.substringBefore(':'), tv.substringAfter(':').toInt()), session)
    }
}
