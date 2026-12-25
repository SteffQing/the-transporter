package ng.transporter.booking

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.model.TripDetail
import ng.transporter.network.BookBody
import ng.transporter.network.SessionStore
import ng.transporter.network.TransporterApi
import ng.transporter.network.userMessage
import ng.transporter.model.RideWalk
import javax.inject.Inject

data class RideDetailsState(
    val boardM: Int = 0,
    val alightM: Int = 0,
    val board: String = "",
    val alight: String = "",
    val seats: Int = 1,
    /** Straight-line metres from the places they chose to the pick-up and drop-off; null when not known. */
    val walk: RideWalk = RideWalk(),
    val loading: Boolean = true,
    val trip: TripDetail? = null,
    val loadError: String? = null,
    val mine: Boolean = false,
    val asking: Boolean = false,
    val askError: String? = null,
) {
    val seatsLeft: Int get() = trip?.segment?.seatsLeft ?: 0
    val totalKobo: Long get() = (trip?.segment?.priceKobo ?: 0) * seats
    val instant: Boolean get() = trip?.approval == "auto"

    /** Why this ride can't be asked for, in words, or null when it can. */
    val closed: String?
        get() = when {
            trip == null -> null
            mine -> "This is your own trip."
            trip.status == "in_progress" -> "This car has already left."
            trip.status != "published" -> "This ride isn't available any more."
            seatsLeft == 0 -> "This ride is full now."
            seatsLeft < seats -> "Only ${if (seatsLeft == 1) "1 seat is" else "$seatsLeft seats are"} left, and you need $seats."
            else -> null
        }
    val canAsk: Boolean get() = trip != null && closed == null && !asking
}

@HiltViewModel
class RideDetailsViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val api: TransporterApi,
    private val sessions: SessionStore,
) : ViewModel() {
    private val tripId = handle.get<String>("id").orEmpty()
    private val _state = MutableStateFlow(
        RideDetailsState(
            boardM = handle.get<Int>("boardM") ?: 0,
            alightM = handle.get<Int>("alightM") ?: 0,
            board = handle.get<String>("board").orEmpty(),
            alight = handle.get<String>("alight").orEmpty(),
            seats = handle.get<Int>("seats") ?: 1,
            walk = RideWalk(
                toPickupM = handle.get<Int>("walkTo")?.takeIf { it >= 0 },
                fromDropoffM = handle.get<Int>("walkFrom")?.takeIf { it >= 0 },
            ),
        ),
    )
    val state: StateFlow<RideDetailsState> = _state

    private val _booked = Channel<String>(Channel.BUFFERED)

    /** The booking this ride became. */
    val booked = _booked.receiveAsFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loading = it.trip == null, loadError = null) }
            try {
                val s = _state.value
                val trip = api.tripDetail(tripId, s.boardM, s.alightM)
                val me = sessions.current()?.userId
                _state.update { it.copy(loading = false, trip = trip, mine = trip.driverId.isNotEmpty() && trip.driverId == me) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, loadError = e.userMessage()) }
            }
        }
    }

    fun ask() {
        val s = _state.value
        if (!s.canAsk) return
        _state.update { it.copy(asking = true, askError = null) }
        viewModelScope.launch {
            try {
                val id = api.book(tripId, BookBody(s.boardM, s.alightM, s.board.take(NAME_LIMIT), s.alight.take(NAME_LIMIT), s.seats)).id
                _booked.send(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The answer can get lost after the server took the request, and asking again would be
                // refused. If there is a live booking on this trip, that is the one they wanted.
                val message = e.userMessage()
                val existing = liveBooking()
                if (existing != null) {
                    _booked.send(existing)
                } else {
                    _state.update { it.copy(askError = message) }
                    load() // seats may have gone in the meantime
                }
            } finally {
                _state.update { it.copy(asking = false) }
            }
        }
    }

    private suspend fun liveBooking(): String? = try {
        api.bookings().bookings.firstOrNull { it.tripId == tripId && it.status in LIVE }?.id
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private companion object {
        val LIVE = setOf("pending", "approved", "confirmed")
        const val NAME_LIMIT = 80 // the server's
    }
}
