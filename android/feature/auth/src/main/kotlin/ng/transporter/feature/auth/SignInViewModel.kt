package ng.transporter.feature.auth

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.core.network.EmailBody
import ng.transporter.core.network.SessionStore
import ng.transporter.core.network.TransporterApi
import ng.transporter.core.network.VerifyBody
import ng.transporter.core.network.userMessage
import javax.inject.Inject

enum class SignInStep { EMAIL, CODE, OFFER_PASSKEY, DONE }

data class SignInState(
    val step: SignInStep = SignInStep.EMAIL,
    val email: String = "",
    val code: String = "",
    val loading: Boolean = false,
    val error: String? = null,
)

/**
 * Passkey first (one tap, no typing). Email code for new users and recovery;
 * after an email sign-in we offer to add a passkey so next time is one tap.
 */
@HiltViewModel
class SignInViewModel @Inject constructor(
    private val api: TransporterApi,
    private val sessions: SessionStore,
    private val passkeys: Passkeys,
) : ViewModel() {
    private val _state = MutableStateFlow(SignInState())
    val state: StateFlow<SignInState> = _state

    fun onEmail(v: String) = _state.update { it.copy(email = v.trim(), error = null) }
    fun onCode(v: String) = _state.update { it.copy(code = v.filter(Char::isDigit).take(6), error = null) }
    fun changeEmail() = _state.update { it.copy(step = SignInStep.EMAIL, code = "") }

    fun signInWithPasskey(activity: Activity) = launchAction {
        val session = passkeys.signIn(activity) ?: return@launchAction
        sessions.save(session)
        _state.update { it.copy(step = SignInStep.DONE) }
    }

    fun sendCode() = launchAction {
        api.requestOtp(EmailBody(_state.value.email))
        _state.update { it.copy(step = SignInStep.CODE) }
    }

    fun verify() = launchAction {
        val s = _state.value
        sessions.save(api.verifyOtp(VerifyBody(s.email, s.code)))
        _state.update { it.copy(step = SignInStep.OFFER_PASSKEY) }
    }

    fun addPasskey(activity: Activity) = launchAction {
        passkeys.create(activity)
        _state.update { it.copy(step = SignInStep.DONE) }
    }

    fun skipPasskey() = _state.update { it.copy(step = SignInStep.DONE) }

    private fun launchAction(block: suspend () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            runCatching { block() }.onFailure { e ->
                _state.update { it.copy(error = if (e is PasskeyException) e.message else e.userMessage()) }
            }
            _state.update { it.copy(loading = false) }
        }
    }
}
