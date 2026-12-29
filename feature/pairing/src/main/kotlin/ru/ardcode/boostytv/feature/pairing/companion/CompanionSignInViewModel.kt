package ru.ardcode.boostytv.feature.pairing.companion

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.ardcode.boostytv.core.domain.auth.PhoneLogin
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
import ru.ardcode.boostytv.feature.pairing.PhoneLoginFlow
import java.util.UUID
import javax.inject.Inject

data class CompanionState(
    /** TVs that wait for a sign-in right now. */
    val tvs: List<WaitingTv> = emptyList(),
    val chosen: WaitingTv? = null,
    /** The phone is not on a home network. */
    val noNetwork: Boolean = false,
    /** Address from a QR code that does not answer. */
    val unreachable: String? = null,
    val step: Step = Step.Choosing,
) {
    sealed interface Step {
        data object Choosing : Step

        /** @param canResend the account is signed in already, only the TV has not got it. */
        data class Failed(val message: String, val canResend: Boolean = false) : Step

        /** The number and the code are typed here. See [CompanionSignInViewModel.phone]. */
        data object PhoneNumber : Step
        data object Starting : Step

        /** The browser is in front, the app waits for the code. */
        data class InBrowser(val url: String, val provider: SocialProvider) : Step
        data object Sending : Step
        data object Done : Step
    }

    val canChoose: Boolean get() = step is Step.Choosing || step is Step.Failed

    /** A moment that is over by itself and must not be interrupted. */
    val isBusy: Boolean get() = step is Step.Starting || step is Step.Sending
}

sealed interface CompanionEvent {
    data class OpenBrowser(val url: String) : CompanionEvent

    /** Signed in: close the browser tab above the app. */
    data object ReturnToApp : CompanionEvent
}

internal val SocialProvider.title: String
    get() = when (this) {
        SocialProvider.GOOGLE -> "Google"
        SocialProvider.TWITCH -> "Twitch"
    }

/** Keeps the app running while the browser is in front. */
interface SignInWait {
    fun begin()
    fun end()
}

/**
 * The phone's side of the sign-in: find the TV, sign in here, let the TV in.
 *
 * With Google the TV finishes the sign-in itself. Every other way ends on the
 * phone and the TV gets a ready session: TVs that have not been updated know
 * no other provider, but all of them accept that.
 */
@HiltViewModel
class CompanionSignInViewModel @Inject constructor(
    private val connection: TvConnection,
    private val browser: BrowserSignIn,
    private val wait: SignInWait,
    private val socialLogin: SocialLogin,
    phoneLogin: PhoneLogin,
) : ViewModel() {

    private val _state = MutableStateFlow(CompanionState())
    val state = _state.asStateFlow()

    private val _events = Channel<CompanionEvent>(Channel.BUFFERED)
    val events: Flow<CompanionEvent> = _events.receiveAsFlow()

    private val phoneFlow = PhoneLoginFlow(phoneLogin, viewModelScope, ::sendSession)
    val phone = phoneFlow.state

    /**
     * Signed in, but not yet on the TV. Kept so that a TV that went to sleep
     * meanwhile does not cost another code by SMS. In memory only.
     */
    private var unsent: Session? = null

    /** The TV whose QR code was scanned. It wins over whatever the search finds. */
    private var linked: Pair<String, Int>? = null

    /** Runs while the screen is visible, so an unseen app never touches the network. */
    suspend fun searchWhileVisible() {
        while (true) {
            if (_state.value.canChoose) refresh()
            delay(if (_state.value.chosen == null) SEARCH_PAUSE_MILLIS else RECHECK_PAUSE_MILLIS)
        }
    }

    /** From the button on the page behind the QR code. A sign-in left unfinished in the browser is dropped. */
    fun openTv(host: String, port: Int) {
        if (_state.value.isBusy || phone.value.busy) return
        stopWaiting()
        linked = host to port
        _state.value = CompanionState()
        viewModelScope.launch { refresh() }
    }

    fun choose(tv: WaitingTv) = _state.update { if (it.canChoose) it.copy(chosen = tv) else it }

    fun signIn(provider: SocialProvider) {
        if (!_state.value.canChoose || _state.value.chosen == null) return
        unsent = null
        _state.update { it.copy(step = CompanionState.Step.Starting) }
        viewModelScope.launch {
            val url = try {
                browser.start(provider) { result -> viewModelScope.launch { onBrowserResult(result) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@launch fail("Не удалось начать вход: ${e.message ?: e::class.java.simpleName}")
            }
            wait.begin()
            _state.update { it.copy(step = CompanionState.Step.InBrowser(url, provider)) }
            _events.send(CompanionEvent.OpenBrowser(url))
        }
    }

    fun openBrowserAgain() {
        val step = _state.value.step as? CompanionState.Step.InBrowser ?: return
        viewModelScope.launch { _events.send(CompanionEvent.OpenBrowser(step.url)) }
    }

    fun openPhoneNumber() {
        if (!_state.value.canChoose || _state.value.chosen == null) return
        unsent = null
        if (phone.value.success) phoneFlow.reset()
        _state.update { it.copy(step = CompanionState.Step.PhoneNumber) }
    }

    fun changePhone(value: String) = phoneFlow.changePhone(value)
    fun changeCode(value: String) = phoneFlow.changeCode(value)
    fun submitPhone() = phoneFlow.submit()

    /** What was typed stays: the code may already be on its way. */
    fun closePhoneNumber() {
        if (_state.value.step != CompanionState.Step.PhoneNumber || phone.value.busy) return
        _state.update { it.copy(step = CompanionState.Step.Choosing) }
    }

    fun resend() {
        val session = unsent ?: return
        if (!_state.value.canChoose || _state.value.chosen == null) return
        viewModelScope.launch { sendSession(session) }
    }

    fun browserMissing() = fail("На телефоне не нашёлся браузер. Установите Chrome или другой браузер и повторите.")

    /** Back to choosing, both from a waiting browser and after a finished sign-in. */
    fun reset() {
        if (_state.value.isBusy) return
        stopWaiting()
        unsent = null
        _state.value = CompanionState()
        viewModelScope.launch { refresh() }
    }

    private suspend fun onBrowserResult(result: BrowserSignIn.Result) {
        val step = _state.value.step as? CompanionState.Step.InBrowser ?: return
        _events.send(CompanionEvent.ReturnToApp)
        when (result) {
            is BrowserSignIn.Result.Code ->
                if (step.provider == SocialProvider.GOOGLE) deliver { connection.sendCode(it, result.code) }
                else exchangeHere(result.code)
            BrowserSignIn.Result.Cancelled -> fail("Вход отменён.")
            is BrowserSignIn.Result.Failed -> fail("${step.provider.title} вернул ошибку «${result.error}». Попробуйте ещё раз.")
        }
    }

    private suspend fun exchangeHere(code: SocialCode) {
        _state.update { it.copy(step = CompanionState.Step.Sending) }
        val session = try {
            socialLogin.exchange(code, UUID.randomUUID().toString())
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocialLoginException) {
            return fail(e.message.orEmpty())
        } catch (_: Exception) {
            return fail("Не удалось завершить вход. Попробуйте ещё раз.")
        }
        sendSession(session)
    }

    private suspend fun sendSession(session: Session) {
        unsent = session
        deliver { connection.sendSession(it, session) }
    }

    private suspend fun deliver(send: suspend (WaitingTv) -> Unit) {
        val tv = _state.value.chosen ?: return fail("Телевизор больше не ждёт вход.")
        _state.update { it.copy(step = CompanionState.Step.Sending) }
        try {
            send(tv)
        } catch (e: TvConnectionException) {
            return fail(e.message.orEmpty())
        }
        unsent = null
        stopWaiting()
        linked = null
        _state.update { it.copy(step = CompanionState.Step.Done) }
    }

    private fun fail(message: String) {
        stopWaiting()
        _state.update { it.copy(step = CompanionState.Step.Failed(message, canResend = unsent != null)) }
    }

    private fun stopWaiting() {
        browser.stop()
        wait.end()
    }

    private suspend fun refresh() {
        val asked = linked
        val tv = asked?.let { (host, port) -> connection.check(host, port) }
        if (tv != null) return show(TvSearchResult.Found(listOf(tv)), asked)
        // One TV that still waits needs no new look at the whole network.
        val chosen = _state.value.chosen
        if (chosen != null && connection.check(chosen.host, chosen.port) != null) return
        show(connection.find(), asked)
    }

    private fun show(result: TvSearchResult, asked: Pair<String, Int>?) = _state.update { state ->
        // A slow search must not change the TV under a sign-in that has begun,
        // nor hide the TV whose QR code was scanned in the meantime.
        if (!state.canChoose || linked != asked) return@update state
        val tvs = (result as? TvSearchResult.Found)?.tvs.orEmpty()
        state.copy(
            tvs = tvs,
            chosen = tvs.firstOrNull { it == state.chosen } ?: tvs.singleOrNull(),
            noNetwork = result is TvSearchResult.NoNetwork,
            unreachable = asked?.let { (host, port) -> "$host:$port" }?.takeIf { tvs.isEmpty() },
        )
    }

    override fun onCleared() {
        stopWaiting()
        super.onCleared()
    }

    private companion object {
        const val SEARCH_PAUSE_MILLIS = 1_500L
        const val RECHECK_PAUSE_MILLIS = 5_000L
    }
}
