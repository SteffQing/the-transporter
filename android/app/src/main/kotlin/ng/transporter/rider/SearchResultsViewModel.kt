package ng.transporter.rider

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
import ng.transporter.model.LatLng
import ng.transporter.model.RouteResponse
import ng.transporter.model.SearchResult
import ng.transporter.model.parseStopTime
import ng.transporter.network.TransporterApi
import ng.transporter.network.userMessage
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class RideSort(val label: String) { EARLIEST("Earliest"), CHEAPEST("Cheapest"), CLOSEST("Closest") }

/** How far from the rider's start to look for a pick-up, in km. */
/** How far from the start a pick-up may be: 10 km first, wider in 5 km steps up to 30. */
val SEARCH_RADII_KM = listOf(10, 15, 20, 25, 30)
const val DEFAULT_SEARCH_RADIUS_KM = 10

data class SearchResultsState(
    val from: String = "",
    val to: String = "",
    val date: String = "",
    val seats: Int = 1,
    val searchRadiusKm: Int = DEFAULT_SEARCH_RADIUS_KM,
    val fromLat: Double? = null,
    val fromLng: Double? = null,
    val toLat: Double? = null,
    val toLng: Double? = null,
    val loading: Boolean = true,
    val results: List<SearchResult> = emptyList(),
    val selectedTrip: SearchResult? = null,
    val selectedRoute: RouteResponse? = null,
    val routeLoading: Boolean = false,
    val routeError: String? = null,
    val error: String? = null,
    val sort: RideSort = RideSort.EARLIEST,
) {
    val routeTitle: String get() = "$from to $to"

    val origin: LatLng? get() = if (fromLat != null && fromLng != null) LatLng(fromLat, fromLng) else null
    val destination: LatLng? get() = if (toLat != null && toLng != null) LatLng(toLat, toLng) else null

    /** The next pick-up radius out, or null at the widest (or when the start is unknown, so distance means nothing). */
    val widerRadiusKm: Int? get() = if (origin == null) null else SEARCH_RADII_KM.firstOrNull { it > searchRadiusKm }

    /** "Closest" needs to know where the rider starts. */
    val sorts: List<RideSort> get() = RideSort.entries.filter { it != RideSort.CLOSEST || origin != null }

    val rides: List<SearchResult>
        get() = when (sort) {
            RideSort.EARLIEST -> results.sortedBy { parseStopTime(it.board.at)?.toInstant() ?: Instant.MAX }
            RideSort.CHEAPEST -> results.sortedBy { it.priceKobo }
            RideSort.CLOSEST -> results.sortedBy { pickupDistanceM(it) ?: Int.MAX_VALUE }
        }

    fun pickupDistanceM(ride: SearchResult): Int? {
        val from = origin ?: return null
        return if (ride.board.hasCoords) distanceBetween(from, LatLng(ride.board.lat, ride.board.lng)) else null
    }

    /** The day after this one, while it can still be searched. */
    fun nextDay(today: LocalDate = LocalDate.now()): LocalDate? =
        runCatching { LocalDate.parse(date).plusDays(1) }.getOrNull()?.takeIf { it in searchWindow(today) }
}

/** Metres between two points over the ground. */
fun distanceBetween(a: LatLng, b: LatLng): Int {
    val earthRadiusM = 6_371_000.0
    val lat1 = Math.toRadians(a.lat)
    val lat2 = Math.toRadians(b.lat)
    val dLat = Math.toRadians(b.lat - a.lat)
    val dLng = Math.toRadians(b.lng - a.lng)
    val h = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLng / 2).pow(2)
    return (2 * earthRadiusM * asin(sqrt(h.coerceIn(0.0, 1.0)))).roundToInt()
}

@HiltViewModel
class SearchResultsViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val api: TransporterApi,
) : ViewModel() {
    private val _state = MutableStateFlow(
        SearchResultsState(
            from = savedState.get<String>("from").orEmpty(),
            to = savedState.get<String>("to").orEmpty(),
            date = savedState.get<String>("date").orEmpty(),
            seats = savedState.get<Int>("seats") ?: 1,
            fromLat = savedState.get<String>("fromLat")?.toDoubleOrNull(),
            fromLng = savedState.get<String>("fromLng")?.toDoubleOrNull(),
            searchRadiusKm = DEFAULT_SEARCH_RADIUS_KM,
            toLat = savedState.get<String>("toLat")?.toDoubleOrNull(),
            toLng = savedState.get<String>("toLng")?.toDoubleOrNull(),
        ),
    )
    val state: StateFlow<SearchResultsState> = _state
    private var routeJob: Job? = null

    init { load() }

    fun setSearchRadius(km: Int) {
        if (km !in SEARCH_RADII_KM || km == _state.value.searchRadiusKm) return
        _state.update { it.copy(searchRadiusKm = km) }
        load()
    }

    /** One step wider (10 km, then 15, ... 30): offered when nothing passes close enough. */
    fun widenSearch() {
        _state.value.widerRadiusKm?.let(::setSearchRadius)
    }

    /** Re-orders the list and picks its first ride, so the map always shows a ride the rider can see. */
    fun sortBy(sort: RideSort) {
        if (sort == _state.value.sort) return
        _state.update { it.copy(sort = sort) }
        _state.value.rides.firstOrNull()?.let(::selectTrip)
    }

    fun tryNextDay() {
        val next = _state.value.nextDay() ?: return
        _state.update { it.copy(date = next.toString()) }
        load()
    }

    fun selectTrip(result: SearchResult) {
        routeJob?.cancel()
        _state.update { it.copy(selectedTrip = result, selectedRoute = null, routeLoading = true, routeError = null) }
        if (!result.board.hasCoords || !result.alight.hasCoords) {
            _state.update { it.copy(routeLoading = false, routeError = "This driver's route doesn't have enough location data to show meeting points.") }
            return
        }
        routeJob = viewModelScope.launch {
            try {
                val route = api.route(result.board.lat, result.board.lng, result.alight.lat, result.alight.lng)
                _state.update {
                    if (it.selectedTrip?.tripId == result.tripId) it.copy(selectedRoute = route, routeLoading = false, routeError = null)
                    else it
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    if (it.selectedTrip?.tripId == result.tripId) it.copy(routeLoading = false, routeError = e.userMessage())
                    else it
                }
            }
        }
    }

    fun load() = viewModelScope.launch {
        val s = _state.value
        routeJob?.cancel()
        _state.update {
            it.copy(loading = true, error = null, selectedTrip = null, selectedRoute = null, routeLoading = false, routeError = null)
        }
        runCatching {
            api.searchTrips(
                fromCity = s.from, toCity = s.to, date = s.date, seats = s.seats,
                fromLat = s.fromLat, fromLng = s.fromLng, toLat = s.toLat, toLng = s.toLng,
                searchRadiusKm = s.searchRadiusKm,
            )
        }
            .onSuccess { r ->
                _state.update { it.copy(loading = false, results = r.results, error = null) }
                _state.value.rides.firstOrNull()?.let(::selectTrip)
            }
            .onFailure { e -> _state.update { it.copy(loading = false, results = emptyList(), error = e.userMessage()) } }
    }
}
