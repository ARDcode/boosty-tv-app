package ru.ardcode.boostytv.feature.pairing.companion

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ru.ardcode.boostytv.core.domain.auth.PhoneChallenge
import ru.ardcode.boostytv.core.domain.auth.PhoneLogin
import ru.ardcode.boostytv.core.domain.auth.PhoneLoginException
import ru.ardcode.boostytv.core.domain.auth.SocialCode
import ru.ardcode.boostytv.core.domain.auth.SocialLogin
import ru.ardcode.boostytv.core.domain.auth.SocialLoginException
import ru.ardcode.boostytv.core.domain.auth.SocialProvider
import ru.ardcode.boostytv.core.domain.auth.pairing.BrowserSignIn
import ru.ardcode.boostytv.core.domain.auth.pairing.TvConnection
import ru.ardcode.boostytv.core.domain.auth.pairing.TvConnectionException
import ru.ardcode.boostytv.core.domain.auth.pairing.TvSearchResult
import ru.ardcode.boostytv.core.domain.auth.pairing.WaitingTv
import ru.ardcode.boostytv.core.model.Session
import ru.ardcode.boostytv.feature.pairing.companion.CompanionState.Step

@OptIn(ExperimentalCoroutinesApi::class)
class CompanionSignInViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val tv = WaitingTv("192.168.1.77", 8765)
    private val other = WaitingTv("192.168.1.80", 8765)
    private val code = SocialCode(SocialProvider.GOOGLE, "4/code")

    private var waiting = listOf<WaitingTv>()
    private var network = true
    private var refusal: String? = null
    private var searches = 0
    private val sent = mutableListOf<Pair<WaitingTv, SocialCode>>()
    private var answer: ((BrowserSignIn.Result) -> Unit)? = null
    private var held = false
    private val sessions = mutableListOf<Pair<WaitingTv, Session>>()
    private var exchangeFailure: Exception? = null
    private var codes = 0

    private val model by lazy {
        CompanionSignInViewModel(
            connection = object : TvConnection {
                override suspend fun find(): TvSearchResult {
                    searches++
                    val seen = waiting
                    delay(1_000)
                    return if (network) TvSearchResult.Found(seen) else TvSearchResult.NoNetwork
                }
                override suspend fun check(host: String, port: Int): WaitingTv? =
                    WaitingTv(host, port).takeIf { it in waiting }
                override suspend fun sendCode(tv: WaitingTv, code: SocialCode) {
                    delay(500)
                    refusal?.let { throw TvConnectionException(it) }
                    sent += tv to code
                }
                override suspend fun sendSession(tv: WaitingTv, session: Session) {
                    delay(500)
                    refusal?.let { throw TvConnectionException(it) }
                    sessions += tv to session
                }
            },
            browser = object : BrowserSignIn {
                override suspend fun start(provider: SocialProvider, onResult: (BrowserSignIn.Result) -> Unit): String {
                    answer = onResult
                    return if (provider == SocialProvider.GOOGLE) "https://accounts.google.com/" else "https://id.twitch.tv/"
                }
                override fun stop() { answer = null }
            },
            wait = object : SignInWait {
                override fun begin() { held = true }
                override fun end() { held = false }
            },
            socialLogin = object : SocialLogin {
                override suspend fun exchange(code: SocialCode, deviceId: String): Session {
                    exchangeFailure?.let { throw it }
                    return Session("${code.provider.slug}-access", "refresh", 0, deviceId)
                }
            },
            phoneLogin = object : PhoneLogin {
                override suspend fun requestCode(phone: String, deviceId: String): PhoneChallenge {
                    codes++
                    return PhoneChallenge("challenge")
                }
                override suspend fun confirmCode(phone: String, challenge: String, smsCode: String, deviceId: String): Session {
                    if (smsCode != "123456") throw PhoneLoginException("Неверный код")
                    return Session("phone-access", "refresh", 0, deviceId)
                }
            },
        )
    }
    private val events = mutableListOf<CompanionEvent>()

    @Before fun setup() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    /** The screen is visible for the whole test. */
    private fun screen(body: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        backgroundScope.launch { model.events.collect { events += it } }
        backgroundScope.launch { model.searchWhileVisible() }
        runCurrent()
        body()
    }

    private val step get() = model.state.value.step

    @Test fun `finds the tv once its screen is open, then signs it in without another tap`() = screen {
        advanceTimeBy(1_100)
        assertNull(model.state.value.chosen)
        model.signIn(SocialProvider.GOOGLE)
        assertEquals("Nothing to sign in yet", Step.Choosing, step)

        waiting = listOf(tv)
        advanceTimeBy(5_000)
        assertEquals(tv, model.state.value.chosen)

        model.signIn(SocialProvider.GOOGLE); runCurrent()
        assertTrue(step is Step.InBrowser)
        assertTrue("Android must not freeze the app now", held)
        assertEquals(listOf<CompanionEvent>(CompanionEvent.OpenBrowser("https://accounts.google.com/")), events)

        answer!!(BrowserSignIn.Result.Code(code)); runCurrent()
        assertEquals(CompanionEvent.ReturnToApp, events.last())
        assertEquals(Step.Sending, step)
        advanceTimeBy(600)
        assertEquals(Step.Done, step)
        assertEquals(listOf(tv to code), sent)
        assertFalse(held)
    }

    @Test fun `a found tv is only checked, the network is not searched again`() = screen {
        waiting = listOf(tv)
        advanceTimeBy(4_000)
        val before = searches
        advanceTimeBy(60_000)
        assertEquals(before, searches)

        waiting = emptyList()
        advanceTimeBy(7_000)
        assertNull("The TV left its sign-in screen", model.state.value.chosen)
    }

    @Test fun `several tvs wait for a choice`() = screen {
        waiting = listOf(tv, other)
        advanceTimeBy(4_000)
        assertNull(model.state.value.chosen)
        model.choose(other)
        advanceTimeBy(20_000)
        assertEquals(other, model.state.value.chosen)
    }

    @Test fun `a refusal is shown and the sign-in can be repeated`() = screen {
        waiting = listOf(tv)
        refusal = "Код входа уже использован."
        advanceTimeBy(4_000)
        model.signIn(SocialProvider.GOOGLE); runCurrent()
        answer!!(BrowserSignIn.Result.Code(code)); advanceTimeBy(600)
        assertEquals(Step.Failed("Код входа уже использован."), step)
        assertFalse(held)

        refusal = null
        model.signIn(SocialProvider.GOOGLE); runCurrent()
        answer!!(BrowserSignIn.Result.Code(code)); advanceTimeBy(600)
        assertEquals(Step.Done, step)
    }

    @Test fun `cancelling in google and in the app both stop the wait`() = screen {
        waiting = listOf(tv)
        advanceTimeBy(4_000)
        model.signIn(SocialProvider.GOOGLE); runCurrent()
        answer!!(BrowserSignIn.Result.Cancelled); runCurrent()
        assertEquals(Step.Failed("Вход отменён."), step)
        assertEquals(CompanionEvent.ReturnToApp, events.last())

        model.signIn(SocialProvider.GOOGLE); runCurrent()
        val late = answer!!
        model.reset(); runCurrent()
        assertFalse(held)
        late(BrowserSignIn.Result.Code(code)); advanceTimeBy(1_000)
        assertTrue("A code that comes after cancelling is dropped", sent.isEmpty())
    }

    @Test fun `the scanned tv wins over a search that is still running`() = screen {
        waiting = listOf(other)
        advanceTimeBy(300)
        waiting = listOf(tv, other)
        model.openTv(tv.host, tv.port); runCurrent()
        assertEquals(tv, model.state.value.chosen)
        advanceTimeBy(10_000)
        assertEquals(tv, model.state.value.chosen)
        assertEquals(listOf(tv), model.state.value.tvs)
    }

    @Test fun `twitch is finished on the phone, the tv gets a ready session`() = screen {
        waiting = listOf(tv)
        advanceTimeBy(4_000)
        model.signIn(SocialProvider.TWITCH); runCurrent()
        assertEquals(Step.InBrowser("https://id.twitch.tv/", SocialProvider.TWITCH), step)
        answer!!(BrowserSignIn.Result.Code(SocialCode(SocialProvider.TWITCH, "tw"))); advanceTimeBy(600)
        assertEquals(Step.Done, step)
        assertTrue("Older TVs would take it for a Google code", sent.isEmpty())
        assertEquals(tv, sessions.single().first)
        assertEquals("twitch-access", sessions.single().second.accessToken)
    }

    @Test fun `boosty refusing twitch is explained and nothing is sent`() = screen {
        waiting = listOf(tv)
        advanceTimeBy(4_000)
        for ((failure, message) in listOf(
            SocialLoginException("Boosty не принял вход.") to "Boosty не принял вход.",
            IllegalStateException("odd answer") to "Не удалось завершить вход. Попробуйте ещё раз.",
        )) {
            exchangeFailure = failure
            model.signIn(SocialProvider.TWITCH); runCurrent()
            answer!!(BrowserSignIn.Result.Code(SocialCode(SocialProvider.TWITCH, "tw"))); runCurrent()
            assertEquals(Step.Failed(message), step)
        }
        assertTrue(sessions.isEmpty())
    }

    private fun TestScope.typeNumber() {
        model.openPhoneNumber()
        model.changePhone("+79990000000"); model.submitPhone(); runCurrent()
    }

    @Test fun `a phone number signs the tv in`() = screen {
        model.openPhoneNumber()
        assertEquals("No TV yet", Step.Choosing, step)
        waiting = listOf(tv)
        advanceTimeBy(5_000)

        typeNumber()
        assertEquals(Step.PhoneNumber, step)
        model.changeCode("000000"); model.submitPhone(); runCurrent()
        assertEquals("Неверный код", model.phone.value.error)
        assertEquals("A typo keeps the form", Step.PhoneNumber, step)

        model.changeCode("123456"); model.submitPhone(); runCurrent()
        assertEquals(Step.Sending, step)
        advanceTimeBy(600)
        assertEquals(Step.Done, step)
        assertEquals("phone-access", sessions.single().second.accessToken)
        assertEquals(1, codes)

        // The next TV starts from an empty form and gets a session of its own.
        model.reset(); advanceTimeBy(5_000)
        model.openPhoneNumber()
        assertFalse(model.phone.value.success)
        model.changePhone("+79990000000"); model.submitPhone(); runCurrent()
        model.changeCode("123456"); model.submitPhone(); advanceTimeBy(600)
        assertEquals(2, sessions.map { it.second.deviceId }.toSet().size)
    }

    @Test fun `going back keeps the number and the code on its way`() = screen {
        waiting = listOf(tv)
        advanceTimeBy(4_000)
        typeNumber()
        model.closePhoneNumber()
        assertEquals(Step.Choosing, step)
        model.openPhoneNumber()
        assertTrue(model.phone.value.codeRequested)
        assertEquals("+79990000000", model.phone.value.phone)
    }

    @Test fun `a tv that fell asleep does not cost another code`() = screen {
        waiting = listOf(tv)
        advanceTimeBy(4_000)
        typeNumber()
        refusal = "Телевизор больше не ждёт вход."
        model.changeCode("123456"); model.submitPhone(); advanceTimeBy(600)
        assertEquals(Step.Failed("Телевизор больше не ждёт вход.", canResend = true), step)

        refusal = null
        model.resend(); advanceTimeBy(600)
        assertEquals(Step.Done, step)
        assertEquals(1, codes)
        assertEquals("phone-access", sessions.single().second.accessToken)

        model.reset(); advanceTimeBy(5_000)
        model.resend(); advanceTimeBy(600)
        assertEquals("A delivered session is forgotten", 1, sessions.size)
    }

    @Test fun `scanning again replaces a sign-in left in the browser`() = screen {
        waiting = listOf(other)
        advanceTimeBy(4_000)
        model.signIn(SocialProvider.GOOGLE); runCurrent()
        assertTrue(step is Step.InBrowser)

        waiting = listOf(tv, other)
        model.openTv(tv.host, tv.port); runCurrent()
        assertEquals(Step.Choosing, step)
        assertEquals(tv, model.state.value.chosen)
        assertFalse(held)
    }

    @Test fun `a scanned tv that does not answer is named`() = screen {
        model.openTv("192.168.1.99", 8765)
        advanceTimeBy(5_000)
        assertEquals("192.168.1.99:8765", model.state.value.unreachable)
        assertNull(model.state.value.chosen)
    }

    @Test fun `a phone without wi-fi says so and recovers`() = screen {
        network = false
        advanceTimeBy(4_000)
        assertTrue(model.state.value.noNetwork)
        network = true
        waiting = listOf(tv)
        advanceTimeBy(5_000)
        assertFalse(model.state.value.noNetwork)
        assertEquals(tv, model.state.value.chosen)
    }
}
