package ru.ardcode.boostytv.feature.pairing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import ru.ardcode.boostytv.core.domain.auth.SessionDecoder
import ru.ardcode.boostytv.core.domain.auth.SessionManager
import ru.ardcode.boostytv.core.domain.auth.TokenStore
import ru.ardcode.boostytv.core.model.Session

@OptIn(ExperimentalCoroutinesApi::class)
class WebLoginViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val store = object : TokenStore {
        override val session = MutableStateFlow<Session?>(null)
        override suspend fun peek() = session.value
        override suspend fun save(session: Session) { this.session.value = session }
        override suspend fun clear() { session.value = null }
    }
    private val sessions = SessionManager(store, { error("No refresh in a login test") })
    private var decodes = 0
    private val decoder = SessionDecoder { auth, clientId ->
        decodes++
        require(auth.startsWith("{")) { "not a session" }
        Session("access", "refresh", 1_900_000_000, clientId)
    }

    private fun sample(auth: String, clientId: String) =
        "\"" + java.net.URLEncoder.encode(auth, "UTF-8") + "|" + clientId + "\""

    @Before fun before() = Dispatchers.setMain(dispatcher)
    @After fun after() = Dispatchers.resetMain()

    @Test fun `stored session is captured and saved once`() = runTest(dispatcher) {
        val model = WebLoginViewModel(sessions, decoder)
        model.onStorageSampled(sample("{\"accessToken\":\"a\"}", "device-1"))
        model.onStorageSampled(sample("{\"accessToken\":\"a\"}", "device-1"))
        runCurrent()

        assertEquals(WebLoginUiState.Success, model.state.value)
        assertEquals("device-1", store.peek()?.deviceId)
        assertEquals("a duplicate sample must not decode again", 1, decodes)
    }

    @Test fun `empty storage keeps waiting`() = runTest(dispatcher) {
        val model = WebLoginViewModel(sessions, decoder)
        model.onStorageSampled("\"|\"")
        model.onStorageSampled(null)
        runCurrent()

        assertEquals(WebLoginUiState.Browsing, model.state.value)
        assertNull(store.peek())
    }

    @Test fun `half-written storage is ignored until it decodes`() = runTest(dispatcher) {
        val model = WebLoginViewModel(sessions, decoder)
        model.onStorageSampled(sample("partial", "device-1"))
        runCurrent()
        assertEquals(WebLoginUiState.Browsing, model.state.value)

        model.onStorageSampled(sample("{\"accessToken\":\"a\"}", "device-1"))
        runCurrent()
        assertEquals(WebLoginUiState.Success, model.state.value)
    }

    @Test fun `google refusal is reported and retry returns to browsing`() = runTest(dispatcher) {
        val model = WebLoginViewModel(sessions, decoder)
        model.onGoogleRefused()
        assertEquals(WebLoginUiState.GoogleRefused, model.state.value)

        model.retry()
        assertEquals(WebLoginUiState.Browsing, model.state.value)
    }

    @Test fun `a refusal arriving after success is ignored`() = runTest(dispatcher) {
        val model = WebLoginViewModel(sessions, decoder)
        model.onStorageSampled(sample("{\"accessToken\":\"a\"}", "device-1"))
        runCurrent()
        model.onGoogleRefused()
        assertEquals(WebLoginUiState.Success, model.state.value)
    }
}
