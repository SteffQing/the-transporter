package ng.transporter.rider

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.model.LatLng
import ng.transporter.model.PickupPoint
import ng.transporter.model.ServerEvent
import ng.transporter.model.TripView
import ng.transporter.network.CancelBody
import ng.transporter.network.RealtimeClient
import ng.transporter.network.TransporterApi
import ng.transporter.network.userMessage
import javax.inject.Inject

data class TripState(
    val trip: TripView? = null,
    val pickup: PickupPoint? = null,
    val dropoff: PickupPoint? = null,
    val driverLocation: LatLng? = null,
    val error: String? = null,
)

@HiltViewModel
class TripViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val api: TransporterApi,
    realtime: RealtimeClient,
) : ViewModel() {
    private val tripId: String = checkNotNull(savedState["id"])
    private val _state = MutableStateFlow(TripState())
    val state: StateFlow<TripState> = _state

    init {
        load()
        viewModelScope.launch {
            realtime.events.collect { e ->
                when (e) {
                    is ServerEvent.TripUpdated -> if (e.trip.id == tripId) load() // re-fetch: includes driver details
                    is ServerEvent.DriverLocation -> _state.update { it.copy(driverLocation = e.location) }
                    else -> Unit
                }
            }
        }
    }

    fun load() = viewModelScope.launch {
        runCatching {
            val trip = api.trip(tripId)
            val points = api.pickupPoints().points
            _state.update {
                it.copy(
                    trip = trip,
                    pickup = points.find { p -> p.id == trip.pickupPointId },
                    dropoff = points.find { p -> p.id == trip.dropoffPointId },
                    driverLocation = trip.driverLocation ?: it.driverLocation,
                    error = null,
                )
            }
        }.onFailure { e -> _state.update { it.copy(error = e.userMessage()) } }
    }

    fun cancel() = viewModelScope.launch {
        runCatching { api.cancelTrip(tripId, CancelBody()) }
            .onSuccess { load() }
            .onFailure { e -> _state.update { it.copy(error = e.userMessage()) } }
    }
}
