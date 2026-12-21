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
import ng.transporter.network.ConsentBody
import ng.transporter.network.LegalDocument
import ng.transporter.network.TransporterApi
import ng.transporter.network.userMessage
import javax.inject.Inject

enum class IdCheckStep { INTRO, CONSENT, STARTING, WAITING, SUBMITTED, APPROVED, REJECTED }

data class DriverIdState(
    val step: IdCheckStep = IdCheckStep.INTRO,
    val consent: LegalDocument? = null,
    val note: String = "",
    val loading: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class DriverIdViewModel @Inject constructor(private val api: TransporterApi) : ViewModel() {
    private val _state = MutableStateFlow(DriverIdState())
    val state: StateFlow<DriverIdState> = _state

    private val _openUrl = Channel<String>(Channel.BUFFERED)
    val openUrl = _openUrl.receiveAsFlow()

    private val _openUpload = Channel<Unit>(Channel.BUFFERED)

    /** The team checks IDs by hand: go to the slip and selfie form. */
    val openUpload = _openUpload.receiveAsFlow()
    private var uploading = false

    /** "Verify my ID": fetch the identity-check consent text to show first. */
    fun verify() = viewModelScope.launch {
        if (_state.value.loading) return@launch
        _state.update { it.copy(loading = true, error = null) }
        runCatching {
            val status = api.verification()
            if (status.ninMethod == METHOD_UPLOAD) {
                val nin = status.checks.firstOrNull { it.kind == "nin" }?.status
                if (!settled(nin)) {
                    uploading = true
                    _openUpload.trySend(Unit)
                }
            } else {
                // The form asks for consent itself; the partner's page can't.
                val doc = api.legalDocument(OnboardingValidation.IDENTITY_DOCUMENT)
                _state.update { it.copy(step = IdCheckStep.CONSENT, consent = doc) }
            }
        }
            .onFailure { e -> _state.update { it.copy(error = e.userMessage()) } }
        _state.update { it.copy(loading = false) }
    }

    fun cancelConsent() {
        _state.update { it.copy(step = IdCheckStep.INTRO, consent = null) }
    }

    /** After agreeing to the identity check: record consent, get the one-time link, open it. */
    fun acceptConsentAndStart() = viewModelScope.launch {
        val doc = _state.value.consent ?: return@launch
        if (_state.value.loading) return@launch
        _state.update { it.copy(step = IdCheckStep.STARTING, loading = true, error = null) }
        runCatching {
            api.acceptConsent(ConsentBody(OnboardingValidation.IDENTITY_DOCUMENT, doc.version))
            api.startNin()
        }
            .onSuccess { link ->
                _state.update { it.copy(step = IdCheckStep.WAITING) }
                _openUrl.trySend(link.url)
            }
            .onFailure { e ->
                _state.update {
                    it.copy(step = IdCheckStep.INTRO, consent = null, error = e.userMessage())
                }
            }
        _state.update { it.copy(loading = false) }
    }

    /** Ask the backend how the NIN check went ("Check status", and when returning to the app). */
    fun checkStatus() = viewModelScope.launch {
        val s = _state.value
        if (s.step != IdCheckStep.WAITING || s.loading) return@launch
        _state.update { it.copy(loading = true, error = null) }
        runCatching { api.verification() }
            .onSuccess { status ->
                val nin = status.checks.firstOrNull { it.kind == "nin" }
                when (nin?.status) {
                    "approved" -> _state.update { it.copy(step = IdCheckStep.APPROVED) }
                    "rejected" -> _state.update { it.copy(step = IdCheckStep.REJECTED, note = nin.note) }
                    else -> Unit // still submitted / being reviewed
                }
            }
            .onFailure { e -> _state.update { it.copy(error = e.userMessage()) } }
        _state.update { it.copy(loading = false) }
    }

    /** Sent or approved means there is nothing left to do here. */
    private fun settled(nin: String?): Boolean {
        val step = when (nin) {
            "approved" -> IdCheckStep.APPROVED
            "submitted" -> IdCheckStep.SUBMITTED
            else -> return false
        }
        _state.update { it.copy(step = step) }
        return true
    }

    fun onResumed() {
        if (_state.value.step == IdCheckStep.WAITING) checkStatus()
        if (uploading) backFromUpload()
    }

    private fun backFromUpload() = viewModelScope.launch {
        // If this fails they can tap Verify my ID again, which asks the same thing.
        runCatching { api.verification() }.onSuccess { status ->
            if (settled(status.checks.firstOrNull { it.kind == "nin" }?.status)) uploading = false
        }
    }

    private companion object {
        const val METHOD_UPLOAD = "upload" // the server's word
    }

    fun tryAgain() {
        _state.value = DriverIdState()
        verify()
    }
}
