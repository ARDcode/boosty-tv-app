package ru.ardcode.boostytv.feature.pairing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import ru.ardcode.boostytv.core.domain.auth.PhoneLogin
import ru.ardcode.boostytv.core.domain.auth.PhoneLoginException
import ru.ardcode.boostytv.core.domain.auth.SessionManager
import ru.ardcode.boostytv.core.model.Session
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.UUID
import javax.inject.Inject

data class PhoneLoginState(
    val phone: String = "+7",
    val code: String = "",
    val codeRequested: Boolean = false,
    val resendIn: Int = 0,
    val busy: Boolean = false,
    val success: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
) {
    val canSubmit: Boolean get() = !busy && !success && normalizePhone(phone) != null &&
        (!codeRequested || code.length == 6 || (code.isEmpty() && resendIn == 0))
    val button: String get() = when {
        busy -> "Подождите…"
        !codeRequested -> "Получить код"
        code.isEmpty() && resendIn == 0 -> "Получить код повторно"
        else -> "Войти"
    }
}

internal fun normalizePhone(value: String): String? {
    val digits = value.filter { it in '0'..'9' }
    if (digits.length !in 8..15) return null
    // "8 999…" pasted after the ready "+7".
    if (value.trim().startsWith("+78") && digits.length == 12) return "+7" + digits.drop(2)
    return "+" + if (!value.trim().startsWith('+') && digits.length == 11 && digits.startsWith('8')) "7" + digits.drop(1) else digits
}

/** On the TV itself: the session is for this device. */
@HiltViewModel
class PhoneLoginViewModel @Inject constructor(phoneLogin: PhoneLogin, sessions: SessionManager) : ViewModel() {
    private val flow = PhoneLoginFlow(phoneLogin, viewModelScope, sessions::signIn)
    val state = flow.state

    fun changePhone(value: String) = flow.changePhone(value)
    fun changeCode(value: String) = flow.changeCode(value)
    fun submit() = flow.submit()
}

/**
 * Number, code, session -- the same on the TV and on a phone that signs a TV in.
 * @param onSession what the finished session is for.
 */
internal class PhoneLoginFlow(
    private val phoneLogin: PhoneLogin,
    private val scope: CoroutineScope,
    private val onSession: suspend (Session) -> Unit,
) {
    private val _state = MutableStateFlow(PhoneLoginState())
    val state = _state.asStateFlow()
    private var deviceId = UUID.randomUUID().toString()
    private var verificationId: String? = null
    private var resendTimer: Job? = null

    /** For another account or TV: nothing of the finished sign-in is used again. */
    fun reset() {
        if (_state.value.busy) return
        verificationId = null
        resendTimer?.cancel()
        deviceId = UUID.randomUUID().toString()
        _state.value = PhoneLoginState()
    }

    fun changePhone(value: String) {
        if (_state.value.busy) return
        // A whole number pasted after the ready "+7" replaces it.
        val cleaned = value.filter { it in '0'..'9' || it == '+' }
            .let { it.substring(it.lastIndexOf('+').coerceAtLeast(0)) }.take(16)
        if (cleaned == _state.value.phone) return
        verificationId = null
        resendTimer?.cancel()
        _state.value = PhoneLoginState(phone = cleaned)
    }

    fun changeCode(value: String) {
        if (!_state.value.busy) _state.value = _state.value.copy(
            code = value.filter { it in '0'..'9' }.take(6), error = null)
    }

    fun submit() {
        val current = _state.value
        if (!current.canSubmit) return
        val phone = normalizePhone(current.phone) ?: return
        _state.value = current.copy(busy = true, error = null)
        scope.launch {
            try {
                val id = verificationId
                if (id == null || current.code.isEmpty()) {
                    verificationId = phoneLogin.requestCode(phone, deviceId).verificationId
                    _state.value = current.copy(busy = false, codeRequested = true, code = "", resendIn = 120,
                        error = null, notice = "Введите код из SMS, Telegram или WhatsApp.")
                    resendTimer?.cancel()
                    resendTimer = launch {
                        while (_state.value.resendIn > 0) {
                            delay(1_000)
                            _state.value = _state.value.copy(resendIn = (_state.value.resendIn - 1).coerceAtLeast(0))
                        }
                    }
                } else {
                    val session = phoneLogin.confirmCode(phone, id, current.code, deviceId)
                    onSession(session)
                    verificationId = null
                    resendTimer?.cancel()
                    _state.value = PhoneLoginState(phone = "", success = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = when (e) {
                    is PhoneLoginException -> e.message
                    is IOException -> "Не удалось подключиться к Boosty. Проверьте сеть и повторите."
                    else -> "Не удалось завершить вход. Попробуйте ещё раз."
                }
                _state.value = _state.value.copy(busy = false, error = message)
            }
        }
    }
}
