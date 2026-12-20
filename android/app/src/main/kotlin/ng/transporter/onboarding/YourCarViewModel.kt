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
import ng.transporter.network.ApplyBody
import ng.transporter.network.RefreshBody
import ng.transporter.network.SessionStore
import ng.transporter.network.TransporterApi
import ng.transporter.network.userMessage
import javax.inject.Inject

data class YourCarState(
    val make: String = "",
    val model: String = "",
    val color: String = "",
    val plate: String = "",
    val seats: String = "4",
    val loading: Boolean = false,
    val error: String? = null,
) {
    val seatsValue: Int? get() = seats.toIntOrNull()
    val canContinue: Boolean
        get() = !loading && make.isNotBlank() && model.isNotBlank() && plate.isNotBlank() &&
            OnboardingValidation.isValidSeats(seatsValue)
}

@HiltViewModel
class YourCarViewModel @Inject constructor(
    private val api: TransporterApi,
    private val sessions: SessionStore,
) : ViewModel() {
    private val _state = MutableStateFlow(YourCarState())
    val state: StateFlow<YourCarState> = _state
    private val _done = Channel<Unit>(Channel.BUFFERED)
    val done = _done.receiveAsFlow()

    fun onMake(v: String) = _state.update { it.copy(make = v, error = null) }
    fun onModel(v: String) = _state.update { it.copy(model = v, error = null) }
    fun onColor(v: String) = _state.update { it.copy(color = v, error = null) }
    fun onPlate(v: String) = _state.update { it.copy(plate = v.uppercase(), error = null) }
    fun onSeats(v: String) = _state.update { it.copy(seats = v.filter(Char::isDigit).take(2), error = null) }

    /** POST /v1/driver/apply, then refresh the session so the token says "driver". */
    fun submit() = viewModelScope.launch {
        val s = _state.value
        val seats = s.seatsValue
        if (!s.canContinue || seats == null) return@launch
        _state.update { it.copy(loading = true, error = null) }
        runCatching {
            api.applyAsDriver(
                ApplyBody(
                    vehicleMake = s.make.trim(),
                    vehicleModel = s.model.trim(),
                    vehicleColor = s.color.trim(),
                    plateNumber = s.plate.trim().uppercase(),
                    seats = seats,
                ),
            )
            sessions.current()?.let { sessions.save(api.refresh(RefreshBody(it.refreshToken))) }
        }
            .onSuccess { _done.trySend(Unit) }
            .onFailure { e -> _state.update { it.copy(error = e.userMessage()) } }
        _state.update { it.copy(loading = false) }
    }
}
