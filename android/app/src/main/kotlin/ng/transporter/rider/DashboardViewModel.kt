package ng.transporter.rider

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.model.DriverPublishedTrip
import ng.transporter.model.PassengerBooking
import ng.transporter.network.RefreshBody
import ng.transporter.network.SessionStore
import ng.transporter.network.TransporterApi
import ng.transporter.network.userMessage
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import javax.inject.Inject

/** Which Search card field the location screen is filling. */
enum class LocationField { FROM, TO }

/** A trip can be searched from today up to 29 days ahead: 30 selectable days. */
const val SEARCH_WINDOW_DAYS = 30L

fun searchWindow(today: LocalDate = LocalDate.now()): ClosedRange<LocalDate> =
    today..today.plusDays(SEARCH_WINDOW_DAYS - 1)

/** "Today", "Tomorrow" or "Mon 22 Dec" for the Date field. */
fun dateLabel(date: LocalDate, today: LocalDate = LocalDate.now()): String =
    when (ChronoUnit.DAYS.between(today, date)) {
        0L -> "Today"
        1L -> "Tomorrow"
        else -> date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))
    }

fun seatLabel(seats: Int): String = if (seats == 1) "1 seat" else "$seats seats"

data class DashboardState(
    val loading: Boolean = true,
    val userName: String = "",
    val userEmail: String = "",
    val userPhone: String = "",
    val role: String = "",
    val bookings: List<PassengerBooking> = emptyList(),
    val driverTrips: List<DriverPublishedTrip> = emptyList(),
    val error: String? = null,
    // Search card. All four must be set before Search trips is enabled;
    // From and To are picked on the map + location search screen.
    val from: String = "",
    val to: String = "",
    val fromLat: Double? = null,
    val fromLng: Double? = null,
    val toLat: Double? = null,
    val toLng: Double? = null,
    val date: LocalDate = LocalDate.now().plusDays(1),
    val seats: Int = 1,
) {
    /** The soonest seat that is still ahead (pending, approved or confirmed). */
    val nextTrip: PassengerBooking?
        get() = bookings.filter { it.isUpcoming }.minByOrNull { it.board.at.ifBlank { "9999" } }

    val isDriver: Boolean get() = role == "driver"
    val canSearch: Boolean get() = from.isNotBlank() && to.isNotBlank() && seats in 1..4
    val canSwap: Boolean get() = to.isNotBlank()

    /** Everything Search results needs, including the picked coordinates. */
    fun searchQuery(): TripSearch =
        TripSearch(from.trim(), to.trim(), date.toString(), seats, fromLat, fromLng, toLat, toLng)
}

/** A trip search request built from the Search card. */
data class TripSearch(
    val from: String,
    val to: String,
    val date: String,
    val seats: Int,
    val fromLat: Double? = null,
    val fromLng: Double? = null,
    val toLat: Double? = null,
    val toLng: Double? = null,
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val api: TransporterApi,
    private val sessions: SessionStore,
) : ViewModel() {
    private val _state = MutableStateFlow(DashboardState())
    val state: StateFlow<DashboardState> = _state

    init { load() }

    fun load() = viewModelScope.launch {
        _state.update { it.copy(loading = true, error = null) }
        runCatching {
            val me = api.me()
            val bookings = api.bookings().bookings
            val driverTrips = if (me.role == "driver") runCatching { api.driverTrips().trips }.getOrDefault(emptyList()) else emptyList()
            Triple(me, bookings, driverTrips)
        }.onSuccess { (me, bookings, driverTrips) ->
            _state.update {
                it.copy(
                    loading = false,
                    userName = me.fullName,
                    userEmail = me.email,
                    userPhone = me.phone.orEmpty(),
                    role = me.role,
                    bookings = bookings,
                    driverTrips = driverTrips,
                )
            }
        }.onFailure { e ->
            _state.update { it.copy(loading = false, error = e.userMessage()) }
        }
    }

    /** Fills a Search card field with a place picked on the location screen. */
    fun chooseLocation(field: LocationField, label: String, lat: Double? = null, lng: Double? = null) {
        val clean = label.trim()
        if (clean.isEmpty()) return
        _state.update {
            if (field == LocationField.FROM) {
                it.copy(from = clean, fromLat = lat, fromLng = lng)
            } else {
                it.copy(to = clean, toLat = lat, toLng = lng)
            }
        }
    }

    /** Only the next 30 days (today through today + 29) can be searched. */
    fun selectDate(date: LocalDate, today: LocalDate = LocalDate.now()) {
        if (date !in searchWindow(today)) return
        _state.update { it.copy(date = date) }
    }

    fun selectSeats(seats: Int) = _state.update { it.copy(seats = seats.coerceIn(1, 4)) }

    fun swap() = _state.update { s ->
        if (s.to.isBlank()) {
            s
        } else {
            s.copy(
                from = s.to, to = s.from,
                fromLat = s.toLat, fromLng = s.toLng,
                toLat = s.fromLat, toLng = s.fromLng,
            )
        }
    }

    /** Ends the session; MainActivity sends a signed-out rider back to Login. */
    fun signOut() = viewModelScope.launch {
        sessions.current()?.let { current -> runCatching { api.logout(RefreshBody(current.refreshToken)) } }
        sessions.clear()
    }
}
