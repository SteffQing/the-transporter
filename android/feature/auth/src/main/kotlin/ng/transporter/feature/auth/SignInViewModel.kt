package ng.transporter.feature.auth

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

data class SignInState(
    val email: String = "",
    val code: String = "",
    val codeSent: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val signedIn: Boolean = false,
)

@HiltViewModel
class SignInViewModel @Inject constructor(
    private val api: TransporterApi,
    private val sessions: SessionStore,
) : ViewModel() {
    private val _state = MutableStateFlow(SignInState())
    val state: StateFlow<SignInState> = _state

    fun onEmail(v: String) = _state.update { it.copy(email = v.trim(), error = null) }
    fun onCode(v: String) = _state.update { it.copy(code = v.filter(Char::isDigit).take(6), error = null) }
    fun changeEmail() = _state.update { it.copy(codeSent = false, code = "") }

    fun sendCode() = launchAction {
        api.requestOtp(EmailBody(_state.value.email))
        _state.update { it.copy(codeSent = true) }
    }

    fun verify() = launchAction {
        val s = _state.value
        sessions.save(api.verifyOtp(VerifyBody(s.email, s.code)))
        _state.update { it.copy(signedIn = true) }
    }

    private fun launchAction(block: suspend () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            runCatching { block() }.onFailure { e -> _state.update { it.copy(error = e.userMessage()) } }
            _state.update { it.copy(loading = false) }
        }
    }
}
