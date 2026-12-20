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
import ng.transporter.model.RouteResponse
import ng.transporter.model.SearchResult
import ng.transporter.network.TransporterApi
import ng.transporter.network.userMessage
import javax.inject.Inject

data class SearchResultsState(
    val from: String = "",
    val to: String = "",
    val date: String = "",
    val seats: Int = 1,
    val searchRadiusKm: Int = 25,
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
) {
    /** "Abuja to Lokoja" for the summary pill, like the booking mock. */
    val routeTitle: String get() = "$from to $to"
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
            searchRadiusKm = 25,
            toLat = savedState.get<String>("toLat")?.toDoubleOrNull(),
            toLng = savedState.get<String>("toLng")?.toDoubleOrNull(),
        ),
    )
    val state: StateFlow<SearchResultsState> = _state
    private var routeJob: Job? = null

    init { load() }

    fun setSearchRadius(km: Int) {
        if (km !in listOf(25, 50, 75, 100) || km == _state.value.searchRadiusKm) return
        _state.update { it.copy(searchRadiusKm = km) }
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

    fun clearSelectedTrip() {
        routeJob?.cancel()
        _state.update { it.copy(selectedTrip = null, selectedRoute = null, routeLoading = false, routeError = null) }
    }

    fun load() = viewModelScope.launch {
        val s = _state.value
        _state.update { it.copy(loading = true, error = null) }
        runCatching {
            api.searchTrips(
                fromCity = s.from, toCity = s.to, date = s.date, seats = s.seats,
                fromLat = s.fromLat, fromLng = s.fromLng, toLat = s.toLat, toLng = s.toLng,
                searchRadiusKm = s.searchRadiusKm,
            )
        }
            .onSuccess { r -> _state.update { it.copy(loading = false, results = r.results, error = null) } }
            .onFailure { e -> _state.update { it.copy(loading = false, results = emptyList(), error = e.userMessage()) } }
    }
}
