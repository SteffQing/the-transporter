package ng.transporter.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.network.EmailBody
import ng.transporter.network.TransporterApi
import ng.transporter.network.VerifyBody
import ng.transporter.network.orThrow
import ng.transporter.network.userMessage
import ng.transporter.onboarding.OnboardingValidation
import retrofit2.HttpException
import javax.inject.Inject

enum class EmailStep { ENTER, CODE }

data class EmailState(
    /** The address on the account now; null until loaded. */
    val current: String? = null,
    val step: EmailStep = EmailStep.ENTER,
    val newEmail: String = "",
    /** Where the code went, once it has. */
    val sentTo: String = "",
    val code: String = "",
    val sending: Boolean = false,
    val confirming: Boolean = false,
    /** Until a new code may be asked for. */
    val secondsLeft: Int = 0,
    /** What is wrong with the address they typed. */
    val problem: String? = null,
    val error: String? = null,
    val wrongCode: Boolean = false,
    /** The new address, once the code was right. */
    val changedTo: String? = null,
) {
    val canSend: Boolean get() = !sending && OnboardingValidation.isValidEmail(newEmail)
    val canConfirm: Boolean get() = !confirming && !sending && code.length == 6 && changedTo == null
    val canResend: Boolean get() = !sending && !confirming && secondsLeft == 0

    companion object {
        /** The server sends one code a minute; match it so Send again never hits a refusal. */
        const val RESEND_SECONDS = 60
    }
}

@HiltViewModel
class EmailViewModel @Inject constructor(private val api: TransporterApi) : ViewModel() {
    private val _state = MutableStateFlow(EmailState())
    val state: StateFlow<EmailState> = _state

    private var timer: Job? = null

    init { load() }

    private fun load() {
        viewModelScope.launch {
            try {
                val me = api.me()
                _state.update { it.copy(current = me.email) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The page still works; the server refuses an address that is already theirs.
            }
        }
    }

    fun onEmail(value: String) = _state.update { it.copy(newEmail = value, problem = null, error = null) }

    fun onCode(value: String) = _state.update { it.copy(code = value.filter(Char::isDigit).take(6), error = null, wrongCode = false) }

    /** Step 1: ask for a code at the new address. */
    fun sendCode() {
        val s = _state.value
        if (!s.canSend) return
        val email = s.newEmail.trim()
        if (email.equals(s.current, ignoreCase = true)) {
            _state.update { it.copy(problem = "That is the email you already use.") }
            return
        }
        request(email)
    }

    /** Asks for another code at the same address, once the wait is over. */
    fun resend() {
        val s = _state.value
        if (s.step != EmailStep.CODE || !s.canResend) return
        request(s.sentTo)
    }

    private fun request(email: String) {
        _state.update { it.copy(sending = true, problem = null, error = null, wrongCode = false) }
        viewModelScope.launch {
            try {
                api.requestEmailChange(EmailBody(email)).orThrow()
                _state.update { it.copy(step = EmailStep.CODE, sentTo = email, code = "") }
                startTimer()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = e.userMessage()
                _state.update { if (it.step == EmailStep.ENTER) it.copy(problem = message) else it.copy(error = message) }
            } finally {
                _state.update { it.copy(sending = false) }
            }
        }
    }

    private fun startTimer() {
        timer?.cancel()
        _state.update { it.copy(secondsLeft = EmailState.RESEND_SECONDS) }
        timer = viewModelScope.launch {
            while (_state.value.secondsLeft > 0) {
                delay(1_000)
                _state.update { it.copy(secondsLeft = (it.secondsLeft - 1).coerceAtLeast(0)) }
            }
        }
    }

    /** Step 2: the code from the new inbox. */
    fun confirm() {
        val s = _state.value
        if (!s.canConfirm) return
        _state.update { it.copy(confirming = true, error = null, wrongCode = false) }
        viewModelScope.launch {
            try {
                val done = api.confirmEmailChange(VerifyBody(s.sentTo, s.code))
                timer?.cancel()
                _state.update { it.copy(changedTo = done.email, current = done.email, secondsLeft = 0) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is HttpException && (e.code() == 400 || e.code() == 401)) {
                    _state.update { it.copy(code = "", error = "That code didn't work. Check it, or send a new one.", wrongCode = true) }
                } else {
                    _state.update { it.copy(error = e.userMessage()) }
                }
            } finally {
                _state.update { it.copy(confirming = false) }
            }
        }
    }

    /** Back to the first step to type another address. */
    fun useDifferentEmail() = _state.update {
        it.copy(step = EmailStep.ENTER, newEmail = "", code = "", problem = null, error = null, wrongCode = false)
    }
}
