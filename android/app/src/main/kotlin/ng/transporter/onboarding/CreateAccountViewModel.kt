package ng.transporter.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.network.EmailBody
import ng.transporter.network.TransporterApi
import ng.transporter.network.userMessage
import javax.inject.Inject

data class CreateAccountState(
    val fullName: String = "",
    val email: String = "",
    val phone: String = "",
    val loading: Boolean = false,
    val error: String? = null,
    /** They tried to go on, so say what is missing. Never before: nobody likes red while typing. */
    val tried: Boolean = false,
) {
    val nameProblem: String? get() = if (tried && !OnboardingValidation.isValidName(fullName)) "Enter your full name." else null
    val emailProblem: String? get() = if (tried && !OnboardingValidation.isValidEmail(email)) "Enter an email like tunde@example.com." else null
    val phoneProblem: String?
        get() = if (tried && OnboardingValidation.normalizePhone(phone) == null) "Enter a Nigerian number like 0803 123 4567." else null

    val canContinue: Boolean
        get() = !loading &&
            OnboardingValidation.isValidName(fullName) &&
            OnboardingValidation.isValidEmail(email) &&
            OnboardingValidation.normalizePhone(phone) != null
}

@HiltViewModel
class CreateAccountViewModel @Inject constructor(
    private val api: TransporterApi,
    private val draft: OnboardingDraft,
) : ViewModel() {
    private val _state = MutableStateFlow(
        CreateAccountState(fullName = draft.fullName, email = draft.email, phone = draft.phone),
    )
    val state: StateFlow<CreateAccountState> = _state

    private val _sent = Channel<Unit>(Channel.BUFFERED)
    val sent = _sent.receiveAsFlow()

    init {
        // Fetch the privacy notice early so its version can be recorded as
        // accepted right after the account is verified.
        viewModelScope.launch {
            runCatching { api.legalDocument(OnboardingValidation.PRIVACY_DOCUMENT) }
                .onSuccess { draft.privacyVersion = it.version }
        }
    }

    fun onFullName(value: String) = _state.update { it.copy(fullName = value, error = null) }
    fun onEmail(value: String) = _state.update { it.copy(email = value.trim(), error = null) }
    fun onPhone(value: String) = _state.update { it.copy(phone = value, error = null) }

    /** Sends the 6-digit code to the email; the account is created when the code is verified. */
    fun continueWithEmail() = viewModelScope.launch {
        val s = _state.value
        val phone = OnboardingValidation.normalizePhone(s.phone)
        if (s.loading) return@launch
        if (!s.canContinue || phone == null) {
            _state.update { it.copy(tried = true) }
            return@launch
        }
        _state.update { it.copy(loading = true, error = null) }
        runCatching { api.requestOtp(EmailBody(s.email.trim())) }
            .onSuccess {
                draft.fullName = s.fullName.trim()
                draft.phone = phone
                draft.email = s.email.trim()
                _sent.trySend(Unit)
            }
            .onFailure { e -> _state.update { it.copy(error = e.userMessage()) } }
        _state.update { it.copy(loading = false) }
    }
}
