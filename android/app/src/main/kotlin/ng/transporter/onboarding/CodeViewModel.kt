package ng.transporter.onboarding

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.model.Session
import ng.transporter.network.ConsentBody
import ng.transporter.network.EmailBody
import ng.transporter.network.SessionStore
import ng.transporter.network.TransporterApi
import ng.transporter.network.UpdateMeBody
import ng.transporter.network.VerifyBody
import ng.transporter.network.userMessage
import retrofit2.HttpException
import javax.inject.Inject

data class CodeState(
    val code: String = "",
    val loading: Boolean = false,
    val error: String? = null,
    val wrongCode: Boolean = false,
    val secondsLeft: Int = RESEND_SECONDS,
) {
    val canVerify: Boolean get() = code.length == 6 && !loading
    val canResend: Boolean get() = secondsLeft == 0 && !loading

    companion object {
        /** The backend allows one code per minute; match it so Resend never hits a 429. */
        const val RESEND_SECONDS = 60
    }
}

@HiltViewModel
class CodeViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val api: TransporterApi,
    private val sessions: SessionStore,
    private val draft: OnboardingDraft,
) : ViewModel() {
    val mode: String = savedState.get<String>("mode") ?: Routes.MODE_SIGNUP
    val email: String get() = draft.email

    private val _state = MutableStateFlow(CodeState())
    val state: StateFlow<CodeState> = _state
    private val _navigate = Channel<String>(Channel.BUFFERED)
    val navigate = _navigate.receiveAsFlow()

    private var timer: Job? = null

    init { startResendTimer() }

    private fun startResendTimer() {
        timer?.cancel()
        _state.update { it.copy(secondsLeft = CodeState.RESEND_SECONDS) }
        timer = viewModelScope.launch {
            while (_state.value.secondsLeft > 0) {
                delay(1_000)
                _state.update { it.copy(secondsLeft = (it.secondsLeft - 1).coerceAtLeast(0)) }
            }
        }
    }

    fun onCode(value: String) {
        val digits = value.filter(Char::isDigit).take(6)
        _state.update { it.copy(code = digits, error = null, wrongCode = false) }
    }

    fun verify() = viewModelScope.launch {
        val s = _state.value
        if (!s.canVerify) return@launch
        _state.update { it.copy(loading = true, error = null, wrongCode = false) }
        runCatching { api.verifyOtp(VerifyBody(draft.email, s.code)) }
            .onSuccess { session ->
                sessions.save(session)
                if (mode == Routes.MODE_SIGNUP) finishSignup()
                val next = when {
                    mode == Routes.MODE_SIGNUP && draft.role == OnboardingValidation.ROLE_DRIVER -> Routes.NEXT_DRIVER_ID
                    mode == Routes.MODE_SIGNUP -> Routes.NEXT_DONE_RIDER
                    session.role == OnboardingValidation.ROLE_DRIVER -> Routes.NEXT_DRIVER_HOME
                    else -> Routes.NEXT_RIDER_HOME
                }
                val noPasskey = runCatching { api.passkeys().passkeys.isEmpty() }.getOrDefault(false)
                _navigate.trySend(if (noPasskey) Routes.passkeyOffer(next) else Routes.destination(next))
            }
            .onFailure { e ->
                if (e is HttpException && e.code() == 401) {
                    _state.update {
                        it.copy(error = "Incorrect code, please check and try again.", wrongCode = true)
                    }
                } else {
                    _state.update { it.copy(error = e.userMessage()) }
                }
            }
        _state.update { it.copy(loading = false) }
    }

    /** After a new account's first verify: save name + phone and record privacy consent. */
    private suspend fun finishSignup() {
        runCatching {
            api.updateMe(
                UpdateMeBody(
                    fullName = draft.fullName.takeIf { it.isNotBlank() },
                    phone = draft.phone.takeIf { it.isNotBlank() },
                ),
            )
        }
        recordPrivacyConsent()
    }

    private suspend fun recordPrivacyConsent() {
        repeat(2) {
            val version = draft.privacyVersion
                ?: runCatching { api.legalDocument(OnboardingValidation.PRIVACY_DOCUMENT) }
                    .getOrNull()?.also { draft.privacyVersion = it.version }?.version
                ?: return
            val accepted = runCatching {
                api.acceptConsent(ConsentBody(OnboardingValidation.PRIVACY_DOCUMENT, version))
            }.isSuccess
            if (accepted) return
            draft.privacyVersion = null // notice was updated; fetch the latest and try once more
        }
    }

    fun resend() = viewModelScope.launch {
        if (!_state.value.canResend) return@launch
        _state.update { it.copy(loading = true, error = null, wrongCode = false) }
        runCatching { api.requestOtp(EmailBody(draft.email)) }
            .onSuccess {
                _state.update { it.copy(code = "") }
                startResendTimer()
            }
            .onFailure { e -> _state.update { it.copy(error = e.userMessage()) } }
        _state.update { it.copy(loading = false) }
    }
}
