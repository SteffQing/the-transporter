package ng.transporter.driver.trip

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.core.model.PickupPoint
import ng.transporter.core.model.ServerEvent
import ng.transporter.core.model.TripStatus
import ng.transporter.core.model.TripView
import ng.transporter.core.network.CancelBody
import ng.transporter.core.network.RealtimeClient
import ng.transporter.core.network.TransporterApi
import ng.transporter.core.network.userMessage
import javax.inject.Inject

data class DriverTripState(
    val trip: TripView? = null,
    val pickup: PickupPoint? = null,
    val dropoff: PickupPoint? = null,
    val loading: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class DriverTripViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val api: TransporterApi,
    realtime: RealtimeClient,
) : ViewModel() {
    private val tripId: String = checkNotNull(savedState["id"])
    private val _state = MutableStateFlow(DriverTripState())
    val state: StateFlow<DriverTripState> = _state

    init {
        load()
        viewModelScope.launch {
            // e.g. the rider cancels
            realtime.events.collect { e -> if (e is ServerEvent.TripUpdated && e.trip.id == tripId) load() }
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
                )
            }
        }.onFailure { e -> _state.update { it.copy(error = e.userMessage()) } }
    }

    /** The one button on screen moves the trip to its next stage. */
    fun next() = action {
        when (_state.value.trip?.status) {
            TripStatus.MATCHED -> api.arrived(tripId)
            TripStatus.DRIVER_ARRIVED -> api.startTrip(tripId)
            TripStatus.IN_PROGRESS -> api.completeTrip(tripId)
            else -> Unit
        }
    }

    fun cancel(reason: String) = action { api.cancelTrip(tripId, CancelBody(reason)) }

    private fun action(block: suspend () -> Unit) = viewModelScope.launch {
        _state.update { it.copy(loading = true, error = null) }
        runCatching { block() }.onFailure { e -> _state.update { it.copy(error = e.userMessage()) } }
        load().join()
        _state.update { it.copy(loading = false) }
    }
}
