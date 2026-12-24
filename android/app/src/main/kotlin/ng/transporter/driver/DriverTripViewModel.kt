package ng.transporter.driver

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.model.DriverBookingRequest
import ng.transporter.model.DriverPublishedTrip
import ng.transporter.model.LatLng
import ng.transporter.model.PlannedStop
import ng.transporter.model.ServerEvent
import ng.transporter.network.BoardBody
import ng.transporter.network.RealtimeClient
import ng.transporter.network.TransporterApi
import ng.transporter.network.userMessage
import retrofit2.HttpException
import javax.inject.Inject

const val BOARDING_CODE_LENGTH = 4

data class DriverTripState(
    val loading: Boolean = true,
    /** Loading failed and there is nothing to show yet. */
    val error: String? = null,
    val trip: DriverPublishedTrip? = null,
    val bookings: List<DriverBookingRequest> = emptyList(),
    /** Who the driver chose to pick up next; otherwise the earliest pick-up. */
    val chosenId: String? = null,
    /** At the pick-up, asking the rider for their code. */
    val atPickup: Boolean = false,
    val code: String = "",
    val codeError: String? = null,
    /** Riders whose code the server stopped accepting after too many tries. */
    val lockedIds: Set<String> = emptySet(),
    val busy: Boolean = false,
    /** What just happened, or why the server refused. */
    val notice: String? = null,
    /** The road from the driver to the next stop. */
    val leg: List<LatLng> = emptyList(),
    /** The live connection is up. While it is down, riders can't see where the driver is. */
    val connected: Boolean = true,
) {
    private val byPickup: List<DriverBookingRequest> get() = bookings.sortedBy { it.board.at }

    val waiting: List<DriverBookingRequest> get() = byPickup.filter { it.isWaiting }
    val missing: List<DriverBookingRequest>
        get() = byPickup.filter { it.status == "confirmed" && it.boardedAt == null && it.noShowAt != null }
    val onBoard: List<DriverBookingRequest> get() = byPickup.filter { it.onBoard || (isOver && it.status == "completed") }

    /** The rider to pick up now, or null once only the destination is left. */
    val next: DriverBookingRequest?
        get() = (waiting + missing).firstOrNull { it.id == chosenId } ?: waiting.firstOrNull()

    val nextStop: PlannedStop? get() = next?.board ?: trip?.destination
    val isLocked: Boolean get() = next?.id in lockedIds
    val isOver: Boolean get() = trip?.status == "completed"
    val isLive: Boolean get() = trip?.status == "in_progress"
}

/** A trip in progress, from the driver's seat: pick-ups, boarding codes, no-shows and the end. */
@HiltViewModel
class DriverTripViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val api: TransporterApi,
    realtime: RealtimeClient,
) : ViewModel() {
    private val tripId: String = checkNotNull(savedState["id"])
    private val _state = MutableStateFlow(DriverTripState())
    val state: StateFlow<DriverTripState> = _state

    private var driverAt: LatLng? = null
    private var legTo: PlannedStop? = null
    private var legJob: Job? = null

    init {
        load()
        viewModelScope.launch {
            // A rider paid or cancelled, or the trip was ended for the driver. After a dropped
            // connection anything may have changed, and those events are not sent again.
            realtime.events.collect { e ->
                if ((e is ServerEvent.PlannedTripChanged && e.tripId == tripId) || e is ServerEvent.Reconnected) refresh()
            }
        }
        viewModelScope.launch {
            realtime.connected.collect { up -> _state.update { it.copy(connected = up) } }
        }
    }

    fun load() = viewModelScope.launch {
        _state.update { it.copy(loading = true, error = null) }
        refresh()
        _state.update { it.copy(loading = false) }
    }

    private suspend fun refresh() {
        try {
            val trip = api.driverTrips().trips.firstOrNull { it.id == tripId }
            if (trip == null) {
                _state.update { it.copy(error = "We couldn't find this trip.") }
                return
            }
            val bookings = api.driverTripBookings(tripId).bookings
            _state.update { it.copy(trip = trip, bookings = bookings, error = null) }
            findLeg()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { if (it.trip == null) it.copy(error = e.userMessage()) else it.copy(notice = e.userMessage()) }
        }
    }

    /** The driver's position. The road is drawn from the first one; the map follows the rest by itself. */
    fun driverMoved(at: LatLng) {
        val first = driverAt == null
        driverAt = at
        if (first) {
            legTo = null
            findLeg()
        }
    }

    private fun findLeg() {
        val s = _state.value
        val to = s.nextStop?.takeIf { it.hasCoords && s.isLive } ?: return
        if (to == legTo) return
        val from = driverAt
            ?: s.trip?.origin?.takeIf { it.hasCoords && it != to }?.let { LatLng(it.lat, it.lng) }
            ?: return
        legTo = to
        legJob?.cancel()
        _state.update { it.copy(leg = emptyList()) }
        legJob = viewModelScope.launch {
            // Only a drawing: the pins still show and Directions still works without it.
            val road = try {
                api.route(from.lat, from.lng, to.lat, to.lng).geometry.map { LatLng(it.lat, it.lng) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            _state.update { it.copy(leg = road) }
        }
    }

    fun start() = act { api.startTrip(tripId) }

    fun choose(rider: DriverBookingRequest) {
        _state.update { it.copy(chosenId = rider.id, atPickup = false, code = "", codeError = null, notice = null) }
        findLeg()
    }

    /** The rider reported missing turned up: straight to their code. */
    fun turnedUp(rider: DriverBookingRequest) {
        choose(rider)
        arrive()
    }

    fun arrive() = _state.update { it.copy(atPickup = it.next != null, code = "", codeError = null, notice = null) }
    fun leavePickup() = _state.update { it.copy(atPickup = false, code = "", codeError = null, notice = null) }

    fun type(digit: Int) {
        val s = _state.value
        if (s.busy || s.isLocked || s.code.length >= BOARDING_CODE_LENGTH) return
        _state.update { it.copy(code = it.code + digit, codeError = null, notice = null) }
        if (_state.value.code.length == BOARDING_CODE_LENGTH) board()
    }

    fun erase() = _state.update { if (it.busy) it else it.copy(code = it.code.dropLast(1), codeError = null) }

    private fun board() {
        val rider = _state.value.next ?: return
        val code = _state.value.code
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                api.boardPassenger(rider.id, BoardBody(code))
                _state.update { it.copy(atPickup = false, chosenId = null, notice = "${rider.firstName} is on board.") }
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val status = (e as? HttpException)?.code()
                val reason = if (status == WRONG_CODE) "That code doesn't match." else e.userMessage()
                _state.update {
                    it.copy(codeError = reason, lockedIds = if (status == TOO_MANY_TRIES) it.lockedIds + rider.id else it.lockedIds)
                }
                if (status == CONFLICT) refresh()
            }
            _state.update { it.copy(busy = false, code = "") }
        }
    }

    /** Reports the rider missing. The server decides if it's allowed yet and says why when it isn't. */
    fun noShow() {
        val rider = _state.value.next ?: return
        act {
            api.reportNoShow(rider.id)
            _state.update { it.copy(atPickup = false, chosenId = null, notice = "${rider.firstName} is marked as not there.") }
        }
    }

    fun complete() = act {
        val done = api.completeTrip(tripId)
        _state.update { it.copy(trip = done, atPickup = false) }
    }

    private fun act(call: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, notice = null) }
        viewModelScope.launch {
            try {
                call()
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val reason = e.userMessage()
                if ((e as? HttpException)?.code() == CONFLICT) refresh()
                _state.update { it.copy(notice = reason) }
            }
            _state.update { it.copy(busy = false) }
        }
    }

    private companion object {
        const val WRONG_CODE = 400
        const val CONFLICT = 409
        const val TOO_MANY_TRIES = 429
    }
}
