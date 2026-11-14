package ng.transporter.driver.home

import android.annotation.SuppressLint
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import ng.transporter.core.model.ServerEvent
import ng.transporter.core.model.TripOffer
import ng.transporter.core.network.LatLngBody
import ng.transporter.core.network.RealtimeClient
import ng.transporter.core.network.TransporterApi
import ng.transporter.core.network.userMessage
import ng.transporter.driver.location.LocationService
import javax.inject.Inject

data class DriverHomeState(
    val online: Boolean = false,
    val offer: TripOffer? = null,
    val secondsLeft: Int = 0,
    val loading: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class DriverHomeViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: TransporterApi,
    realtime: RealtimeClient,
) : ViewModel() {
    private val _state = MutableStateFlow(DriverHomeState())
    val state: StateFlow<DriverHomeState> = _state

    private val _openTrip = Channel<String>(Channel.BUFFERED)
    val openTrip = _openTrip.receiveAsFlow()

    private var countdown: Job? = null

    init {
        viewModelScope.launch {
            runCatching {
                api.trips().trips.firstOrNull { it.status.isOpen }?.let { _openTrip.send(it.id) }
                _state.update { it.copy(online = api.driverMe().online) }
            }
        }
        viewModelScope.launch {
            realtime.events.collect { e ->
                when (e) {
                    is ServerEvent.Offer -> showOffer(e.offer)
                    is ServerEvent.OfferExpired -> if (_state.value.offer?.trip?.id == e.tripId) clearOffer()
                    else -> Unit
                }
            }
        }
    }

    /** Call only after location permission is granted. */
    @SuppressLint("MissingPermission")
    fun goOnline() = action {
        val loc = LocationServices.getFusedLocationProviderClient(context)
            .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null).await()
            ?: error("Couldn't get your location. Is GPS on?")
        api.goOnline(LatLngBody(loc.latitude, loc.longitude))
        LocationService.start(context)
        _state.update { it.copy(online = true) }
    }

    fun goOffline() = action {
        api.goOffline()
        LocationService.stop(context)
        _state.update { it.copy(online = false) }
    }

    fun accept() = action {
        val offer = _state.value.offer ?: return@action
        clearOffer()
        api.acceptTrip(offer.trip.id)
        _openTrip.send(offer.trip.id)
    }

    fun decline() = action {
        val offer = _state.value.offer ?: return@action
        clearOffer()
        api.declineTrip(offer.trip.id)
    }

    private fun showOffer(offer: TripOffer) {
        countdown?.cancel()
        _state.update { it.copy(offer = offer, secondsLeft = offer.expiresInS) }
        countdown = viewModelScope.launch {
            while (_state.value.secondsLeft > 0) {
                delay(1_000)
                _state.update { it.copy(secondsLeft = it.secondsLeft - 1) }
            }
            clearOffer()
        }
    }

    private fun clearOffer() {
        countdown?.cancel()
        _state.update { it.copy(offer = null, secondsLeft = 0) }
    }

    private fun action(block: suspend () -> Unit) = viewModelScope.launch {
        _state.update { it.copy(loading = true, error = null) }
        runCatching { block() }.onFailure { e ->
            _state.update { it.copy(error = if (e is IllegalStateException) e.message else e.userMessage()) }
        }
        _state.update { it.copy(loading = false) }
    }
}
