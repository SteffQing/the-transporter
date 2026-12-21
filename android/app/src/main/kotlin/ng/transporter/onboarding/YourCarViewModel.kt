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
import ng.transporter.network.apiProblem
import ng.transporter.network.userMessage
import retrofit2.HttpException
import javax.inject.Inject

data class YourCarState(
    val make: String = "",
    val model: String = "",
    val color: String = "",
    val plate: String = "",
    val type: VehicleType = VehicleType.CAR,
    val seats: Int = VehicleType.CAR.maxSeats,
    val loading: Boolean = false,
    val error: String? = null,
) {
    val canContinue: Boolean
        get() = !loading && make.isNotBlank() && model.isNotBlank() && plate.isNotBlank()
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
    fun onSeats(seats: Int) = _state.update { it.copy(seats = seats.coerceIn(1, it.type.maxSeats), error = null) }

    /** A full vehicle is the best first guess; the driver takes seats away from there. */
    fun onType(type: VehicleType) = _state.update { if (it.type == type) it else it.copy(type = type, seats = type.maxSeats, error = null) }

    /** POST /v1/driver/apply, then refresh the session so the token says "driver". */
    fun submit() = viewModelScope.launch {
        val s = _state.value
        if (!s.canContinue) return@launch
        _state.update { it.copy(loading = true, error = null) }
        runCatching {
            register(
                ApplyBody(
                    vehicleMake = s.make.trim(),
                    vehicleModel = s.model.trim(),
                    vehicleColor = s.color.trim(),
                    plateNumber = s.plate.trim().uppercase(),
                    seats = s.seats,
                    vehicleType = s.type.key,
                ),
            )
            sessions.current()?.let { sessions.save(api.refresh(RefreshBody(it.refreshToken))) }
        }
            .onSuccess { _done.trySend(Unit) }
            .onFailure { e -> _state.update { it.copy(error = if (e is RefusedException) e.message else e.userMessage()) } }
        _state.update { it.copy(loading = false) }
    }

    /** A server from before vehicle types refuses the whole form because of that one field, so it gets it without. */
    private suspend fun register(body: ApplyBody) {
        try {
            api.applyAsDriver(body)
        } catch (e: HttpException) {
            val problem = e.apiProblem()?.message.orEmpty()
            if (e.code() != 400 || "unknown field" !in problem) throw RefusedException(problem.ifBlank { "Something went wrong (${e.code()})" })
            api.applyAsDriver(body.copy(vehicleType = null))
        }
    }
}

/** Carries the server's words on, because an error body can be read only once. */
private class RefusedException(message: String) : Exception(message)
