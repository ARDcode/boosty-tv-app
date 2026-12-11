package ru.ardcode.boostytv.feature.pairing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ru.ardcode.boostytv.core.domain.auth.SessionDecoder
import ru.ardcode.boostytv.core.domain.auth.SessionManager
import javax.inject.Inject

sealed interface WebLoginUiState {
    /** Boosty's page is open; waiting for the user to finish signing in. */
    data object Browsing : WebLoginUiState
    data object Saving : WebLoginUiState
    data object Success : WebLoginUiState

    /** Google refused to sign in inside an embedded browser. */
    data object GoogleRefused : WebLoginUiState

    data class Failed(val message: String) : WebLoginUiState
}

@HiltViewModel
class WebLoginViewModel @Inject constructor(
    private val sessionManager: SessionManager,
    private val decoder: SessionDecoder,
) : ViewModel() {

    private val _state = MutableStateFlow<WebLoginUiState>(WebLoginUiState.Browsing)
    val state: StateFlow<WebLoginUiState> = _state.asStateFlow()

    /**
     * Called about once a second with whatever the page's storage holds. Most
     * calls are no-ops: the values only appear once Boosty has finished the
     * sign-in, and a half-written value simply fails to decode and is ignored
     * until the next sample.
     */
    fun onStorageSampled(raw: String?) {
        if (_state.value != WebLoginUiState.Browsing) return
        val (auth, clientId) = WebLoginProbe.sessionValues(raw) ?: return
        val session = runCatching { decoder.decode(auth, clientId) }.getOrNull() ?: return

        _state.value = WebLoginUiState.Saving
        viewModelScope.launch {
            _state.value = try {
                sessionManager.signIn(session)
                WebLoginUiState.Success
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                WebLoginUiState.Failed("Не удалось сохранить вход. Попробуйте ещё раз.")
            }
        }
    }

    fun onGoogleRefused() {
        if (_state.value == WebLoginUiState.Browsing) _state.value = WebLoginUiState.GoogleRefused
    }

    fun onPageLoadFailed() {
        if (_state.value == WebLoginUiState.Browsing) {
            _state.value = WebLoginUiState.Failed("Не удалось открыть Boosty. Проверьте подключение к сети.")
        }
    }

    fun retry() {
        _state.value = WebLoginUiState.Browsing
    }
}
