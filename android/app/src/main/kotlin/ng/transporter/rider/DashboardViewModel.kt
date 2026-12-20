package ng.transporter.rider

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.model.PassengerBooking
import ng.transporter.model.SearchResult
import ng.transporter.network.RefreshBody
import ng.transporter.network.SessionStore
import ng.transporter.network.TransporterApi
import ng.transporter.network.userMessage
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

data class SearchDate(val label: String, val iso: String)

/** "Today", "Tomorrow", then the next weekdays, for the Search card's Date field. */
fun searchDates(today: LocalDate = LocalDate.now()): List<SearchDate> {
    val fmt = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
    return listOf(
        SearchDate("Today", today.toString()),
        SearchDate("Tomorrow", today.plusDays(1).toString()),
        SearchDate(today.plusDays(2).format(fmt), today.plusDays(2).toString()),
        SearchDate(today.plusDays(3).format(fmt), today.plusDays(3).toString()),
    )
}

fun seatLabel(seats: Int): String = if (seats == 1) "1 seat" else "$seats seats"

/** Which Search card field the location picker is filling. */
enum class LocationField { FROM, TO }

/**
 * The bolt-style location search (docs/design/HomeP.png): a query over the
 * city suggestions, or a typed city when nothing matches.
 */
data class PickerState(val field: LocationField, val query: String = "") {
    // `this.field`: a bare `field` inside a getter is the backing-field keyword.
    val prompt: String get() = if (this.field == LocationField.TO) "Where to?" else "Where from?"
    val freeText: String get() = query.trim()
}

data class CityOption(val name: String, val state: String)

/** Local type-ahead suggestions until the highway stand-point search replaces it. */
val nigerianCities: List<CityOption> = listOf(
    CityOption("Aba", "Abia State"),
    CityOption("Abeokuta", "Ogun State"),
    CityOption("Abuja", "FCT"),
    CityOption("Ado-Ekiti", "Ekiti State"),
    CityOption("Akure", "Ondo State"),
    CityOption("Asaba", "Delta State"),
    CityOption("Awka", "Anambra State"),
    CityOption("Bauchi", "Bauchi State"),
    CityOption("Benin City", "Edo State"),
    CityOption("Birnin Kebbi", "Kebbi State"),
    CityOption("Calabar", "Cross River State"),
    CityOption("Damaturu", "Yobe State"),
    CityOption("Dutse", "Jigawa State"),
    CityOption("Enugu", "Enugu State"),
    CityOption("Gombe", "Gombe State"),
    CityOption("Ibadan", "Oyo State"),
    CityOption("Ijebu-Ode", "Ogun State"),
    CityOption("Ikeja", "Lagos State"),
    CityOption("Ikorodu", "Lagos State"),
    CityOption("Ilorin", "Kwara State"),
    CityOption("Jalingo", "Taraba State"),
    CityOption("Jos", "Plateau State"),
    CityOption("Kaduna", "Kaduna State"),
    CityOption("Kano", "Kano State"),
    CityOption("Katsina", "Katsina State"),
    CityOption("Lafia", "Nasarawa State"),
    CityOption("Lagos", "Lagos State"),
    CityOption("Lokoja", "Kogi State"),
    CityOption("Maiduguri", "Borno State"),
    CityOption("Makurdi", "Benue State"),
    CityOption("Minna", "Niger State"),
    CityOption("Nsukka", "Enugu State"),
    CityOption("Okene", "Kogi State"),
    CityOption("Onitsha", "Anambra State"),
    CityOption("Osogbo", "Osun State"),
    CityOption("Owerri", "Imo State"),
    CityOption("Port Harcourt", "Rivers State"),
    CityOption("Sokoto", "Sokoto State"),
    CityOption("Suleja", "Niger State"),
    CityOption("Umuahia", "Abia State"),
    CityOption("Uyo", "Akwa Ibom State"),
    CityOption("Warri", "Delta State"),
    CityOption("Yenagoa", "Bayelsa State"),
    CityOption("Yola", "Adamawa State"),
    CityOption("Zaria", "Kaduna State"),
)

fun cityMatches(query: String): List<CityOption> {
    val q = query.trim()
    if (q.isEmpty()) return nigerianCities
    return nigerianCities.filter {
        it.name.contains(q, ignoreCase = true) || it.state.contains(q, ignoreCase = true)
    }
}

data class DashboardState(
    val loading: Boolean = true,
    val userName: String = "",
    val userEmail: String = "",
    val userPhone: String = "",
    val bookings: List<PassengerBooking> = emptyList(),
    val error: String? = null,
    // Search card: where the rider leaves from and goes to (city names).
    val from: String = CURRENT_LOCATION,
    val to: String = "",
    val dateIndex: Int = 1,
    val seats: Int = 1,
    val searching: Boolean = false,
    val results: List<SearchResult>? = null,
    val searchError: String? = null,
    val picker: PickerState? = null,
) {
    /** The soonest seat that is still ahead (pending, approved or confirmed). */
    val nextTrip: PassengerBooking?
        get() = bookings.filter { it.isUpcoming }.minByOrNull { it.board.at.ifBlank { "9999" } }

    val dates: List<SearchDate> get() = searchDates()
    val date: SearchDate get() = dates.getOrElse(dateIndex) { dates.last() }
    val canSearch: Boolean get() = !searching && from.isNotBlank() && to.isNotBlank()
    val canSwap: Boolean get() = to.isNotBlank()

    companion object {
        const val CURRENT_LOCATION = "Current location"
    }
}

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
            Triple(me.fullName, me.email, me.phone.orEmpty()) to bookings
        }.onSuccess { (user, bookings) ->
            _state.update {
                it.copy(
                    loading = false,
                    userName = user.first,
                    userEmail = user.second,
                    userPhone = user.third,
                    bookings = bookings,
                )
            }
        }.onFailure { e ->
            _state.update { it.copy(loading = false, error = e.userMessage()) }
        }
    }

    fun openPicker(field: LocationField) {
        val s = _state.value
        val prefill = when (field) {
            LocationField.FROM -> s.from.takeUnless { it == DashboardState.CURRENT_LOCATION }.orEmpty()
            LocationField.TO -> s.to
        }
        _state.update { it.copy(picker = PickerState(field, prefill)) }
    }

    fun onQueryChange(value: String) = _state.update { s -> s.copy(picker = s.picker?.copy(query = value)) }

    /** Fills the field the picker was opened for with a city name. */
    fun chooseLocation(label: String) {
        val clean = label.trim()
        if (clean.isEmpty()) return
        _state.update { s ->
            val p = s.picker ?: return@update s
            when (p.field) {
                LocationField.FROM -> s.copy(from = clean, results = null, searchError = null)
                LocationField.TO -> s.copy(to = clean, results = null, searchError = null)
            }.copy(picker = null)
        }
    }

    fun dismissPicker() = _state.update { it.copy(picker = null) }

    fun swap() = _state.update { s ->
        if (s.to.isBlank()) s
        else s.copy(from = s.to, to = s.from, results = null, searchError = null)
    }

    fun selectDate(index: Int) = _state.update {
        it.copy(dateIndex = index.coerceIn(0, searchDates().lastIndex), results = null, searchError = null)
    }

    fun selectSeats(seats: Int) = _state.update {
        it.copy(seats = seats.coerceIn(1, 4), results = null, searchError = null)
    }

    fun search() = viewModelScope.launch {
        val s = _state.value
        if (!s.canSearch) return@launch
        // "Current location" is a placeholder, not a city: ask for the real origin first.
        if (s.from == DashboardState.CURRENT_LOCATION) {
            openPicker(LocationField.FROM)
            return@launch
        }
        _state.update { it.copy(searching = true, searchError = null, results = null) }
        runCatching {
            api.searchTrips(
                fromCity = s.from.trim(),
                toCity = s.to.trim(),
                date = s.date.iso,
                seats = s.seats,
            )
        }
            .onSuccess { r -> _state.update { it.copy(searching = false, results = r.results) } }
            .onFailure { e -> _state.update { it.copy(searching = false, searchError = e.userMessage()) } }
    }

    /** Ends the session; MainActivity sends a signed-out rider back to Login. */
    fun signOut() = viewModelScope.launch {
        sessions.current()?.let { current -> runCatching { api.logout(RefreshBody(current.refreshToken)) } }
        sessions.clear()
    }
}
