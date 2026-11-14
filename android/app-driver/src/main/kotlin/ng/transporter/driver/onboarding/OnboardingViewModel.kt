package ng.transporter.driver.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.core.network.ApplyBody
import ng.transporter.core.network.RefreshBody
import ng.transporter.core.network.SessionStore
import ng.transporter.core.network.TransporterApi
import ng.transporter.core.network.UpdateMeBody
import ng.transporter.core.network.userMessage
import retrofit2.HttpException
import javax.inject.Inject

enum class OnboardingStep { CHECKING, APPLY, PENDING, SUSPENDED, APPROVED }

data class OnboardingState(
    val step: OnboardingStep = OnboardingStep.CHECKING,
    val fullName: String = "",
    val phone: String = "+234",
    val make: String = "",
    val model: String = "",
    val color: String = "",
    val plate: String = "",
    val seats: Int = 4,
    val loading: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val api: TransporterApi,
    private val sessions: SessionStore,
) : ViewModel() {
    private val _state = MutableStateFlow(OnboardingState())
    val state: StateFlow<OnboardingState> = _state

    init { check() }

    /** Where is this account in onboarding? 404 from /driver/me means "not applied yet". */
    fun check() = viewModelScope.launch {
        _state.update { it.copy(loading = true, error = null) }
        val session = sessions.current()
        if (session?.role != "driver") {
            _state.update { it.copy(step = OnboardingStep.APPLY, loading = false) }
            return@launch
        }
        runCatching { api.driverMe() }
            .onSuccess { me ->
                val step = when (me.driver.status) {
                    "approved" -> OnboardingStep.APPROVED
                    "suspended" -> OnboardingStep.SUSPENDED
                    else -> OnboardingStep.PENDING
                }
                _state.update { it.copy(step = step) }
            }
            .onFailure { e ->
                if (e is HttpException && e.code() == 404) _state.update { it.copy(step = OnboardingStep.APPLY) }
                else _state.update { it.copy(error = e.userMessage()) }
            }
        _state.update { it.copy(loading = false) }
    }

    fun update(f: (OnboardingState) -> OnboardingState) = _state.update(f)

    fun submit() = viewModelScope.launch {
        val s = _state.value
        _state.update { it.copy(loading = true, error = null) }
        runCatching {
            api.updateMe(UpdateMeBody(fullName = s.fullName.trim(), phone = s.phone.trim()))
            api.applyAsDriver(ApplyBody(s.make, s.model, s.color, s.plate, s.seats))
            // Role changed to "driver" on the server; get a token that says so.
            sessions.current()?.let { sessions.save(api.refresh(RefreshBody(it.refreshToken))) }
        }.onSuccess {
            _state.update { it.copy(step = OnboardingStep.PENDING) }
        }.onFailure { e ->
            _state.update { it.copy(error = e.userMessage()) }
        }
        _state.update { it.copy(loading = false) }
    }
}
