package ng.transporter.driver

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.model.DriverBookingRequest
import ng.transporter.network.RateBody
import ng.transporter.network.TransporterApi
import ng.transporter.network.userMessage
import javax.inject.Inject

data class DriverRequestsState(
    val loading: Boolean = true,
    val bookings: List<DriverBookingRequest> = emptyList(),
    val busyId: String? = null,
    val error: String? = null,
)

@HiltViewModel
class DriverRequestsViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val api: TransporterApi,
) : ViewModel() {
    private val tripId: String = checkNotNull(savedState["id"])
    private val _state = MutableStateFlow(DriverRequestsState())
    val state: StateFlow<DriverRequestsState> = _state

    init { load() }

    fun load() = viewModelScope.launch {
        _state.update { it.copy(loading = true, error = null) }
        runCatching { api.driverTripBookings(tripId).bookings }
            .onSuccess { bookings -> _state.update { it.copy(loading = false, bookings = bookings) } }
            .onFailure { e -> _state.update { it.copy(loading = false, error = e.userMessage()) } }
    }

    fun approve(id: String) = mutate(id) { api.approveBooking(id) }
    fun decline(id: String) = mutate(id) { api.declineBooking(id) }
    fun rate(id: String, stars: Int) = mutate(id) { api.rate(id, RateBody(stars)) }

    private fun mutate(id: String, action: suspend () -> Unit) = viewModelScope.launch {
        _state.update { it.copy(busyId = id, error = null) }
        runCatching { action() }
            .onFailure { e -> _state.update { it.copy(error = e.userMessage()) } }
        runCatching { api.driverTripBookings(tripId).bookings }
            .onSuccess { bookings -> _state.update { it.copy(bookings = bookings, busyId = null) } }
            .onFailure { e -> _state.update { it.copy(busyId = null, error = e.userMessage()) } }
    }
}
