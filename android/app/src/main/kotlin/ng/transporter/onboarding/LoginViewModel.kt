package ng.transporter.onboarding

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.auth.PasskeyException
import ng.transporter.auth.Passkeys
import ng.transporter.model.Session
import ng.transporter.network.EmailBody
import ng.transporter.network.SessionStore
import ng.transporter.network.TransporterApi
import ng.transporter.network.userMessage
import javax.inject.Inject

data class LoginState(
    val email: String = "",
    val passkeyLoading: Boolean = false,
    val codeLoading: Boolean = false,
    val error: String? = null,
) {
    val loading: Boolean get() = passkeyLoading || codeLoading
    val canSendCode: Boolean get() = !loading && OnboardingValidation.isValidEmail(email)
}

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val api: TransporterApi,
    private val sessions: SessionStore,
    private val passkeys: Passkeys,
    private val draft: OnboardingDraft,
) : ViewModel() {
    private val _state = MutableStateFlow(LoginState())
    val state: StateFlow<LoginState> = _state
    private val _navigate = Channel<String>(Channel.BUFFERED)
    val navigate = _navigate.receiveAsFlow()

    fun onEmail(value: String) = _state.update { it.copy(email = value.trim(), error = null) }

    /** One-tap sign-in with a saved passkey (unlocked by fingerprint/face/screen lock). */
    fun signInWithPasskey(activity: Activity) = viewModelScope.launch {
        if (_state.value.loading) return@launch
        _state.update { it.copy(passkeyLoading = true, error = null) }
        runCatching { passkeys.signIn(activity) }
            .onSuccess { session ->
                if (session != null) {
                    sessions.save(session)
                    _navigate.trySend(homeRoute(session))
                }
            }
            .onFailure { e ->
                _state.update { it.copy(error = if (e is PasskeyException) e.message else e.userMessage()) }
            }
        _state.update { it.copy(passkeyLoading = false) }
    }

    /** Fallback: email a 6-digit code, verified on the code screen. */
    fun sendCode() = viewModelScope.launch {
        val s = _state.value
        if (!s.canSendCode) return@launch
        _state.update { it.copy(codeLoading = true, error = null) }
        runCatching { api.requestOtp(EmailBody(s.email.trim())) }
            .onSuccess {
                draft.email = s.email.trim()
                _navigate.trySend(Routes.code(Routes.MODE_LOGIN))
            }
            .onFailure { e -> _state.update { it.copy(error = e.userMessage()) } }
        _state.update { it.copy(codeLoading = false) }
    }

    private fun homeRoute(session: Session) =
        if (session.role == OnboardingValidation.ROLE_DRIVER) Routes.DRIVER_HOME else Routes.RIDER_HOME
}
