package ng.transporter.rider

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.model.LatLng
import ng.transporter.model.PlaceResult
import ng.transporter.model.RouteResponse
import ng.transporter.network.TransporterApi
import ng.transporter.network.userMessage
import javax.inject.Inject

/**
 * A completed pick: [from] is null when the screen only asked for the
 * destination. Coordinates ride along (null for a text-only origin) so trip
 * search can match stops near the chosen places, not just by city name.
 */
data class PickedLocations(
    val from: String?,
    val to: String,
    val fromLat: Double? = null,
    val fromLng: Double? = null,
    val toLat: Double? = null,
    val toLng: Double? = null,
)

data class LocationSearchState(
    val field: LocationField = LocationField.TO,
    val query: String = "",
    val loading: Boolean = false,
    val results: List<PlaceResult> = emptyList(),
    val searched: Boolean = false,
    val error: String? = null,
    /** The chosen origin text; may come from the dashboard without coordinates. */
    val chosenFrom: String? = null,
    /** The chosen origin with coordinates, when it was picked on this screen. */
    val fromPlace: PlaceResult? = null,
    /** Set after To is picked when an origin exists: the route preview step. */
    val toPlace: PlaceResult? = null,
    /** Up to two pickup locations from the rider's bookings, for the bottom pane. */
    val recent: List<PlaceResult> = emptyList(),
    /** Resolving "Current location" through reverse geocoding. */
    val locating: Boolean = false,
    /**
     * The rider's current place (reverse-geocoded from their fix, cached on
     * device): "Zariagi", "Area · Kogi". Shown as the first quick row so they
     * don't have to tap "Current location" for it to exist.
     */
    val currentPlace: PlaceResult? = null,
    /** Driving route for the preview (GET /v1/routes); null until loaded, unavailable or failed. */
    val route: RouteResponse? = null,
    /** True while the route is being fetched for the preview. */
    val routeLoading: Boolean = false,
) {
    // `this.field`: a bare `field` inside a getter is the backing-field keyword.
    val prompt: String get() = if (this.field == LocationField.TO) "Where to?" else "Where from?"
    val trimmed: String get() = query.trim()
    val tooShort: Boolean get() = trimmed.length < MIN_QUERY_LENGTH
    val chosenTo: String? get() = toPlace?.name

    /** Both places picked: the pane drops down to the route preview. */
    val preview: Boolean get() = chosenFrom != null && toPlace != null

    companion object {
        const val MIN_QUERY_LENGTH = 2
    }
}

/**
 * Places search for the map + bottom sheet screen (docs/design/HomeP.png
 * and Your route.png).
 *
 * The bottom pane shows "Current location" and up to two pickup locations
 * from the rider's previous trips. Typing (2+ characters, 300ms type-ahead
 * delay) searches GET /v1/places/search with the rider's coordinates so the
 * backend ranks places in their state first. Picking From switches to To;
 * picking To (with a From) enters the route preview, and finish() reports
 * both places back to the dashboard.
 */
@HiltViewModel
class LocationSearchViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val api: TransporterApi,
    private val currentPlaceCache: CurrentPlaceCache,
) : ViewModel() {
    private val startField: LocationField =
        runCatching { LocationField.valueOf(savedState.get<String>("field") ?: LocationField.TO.name) }
            .getOrDefault(LocationField.TO)

    // Opening the screen for "To" from the Search card already has an origin
    // on the dashboard: show it above the search field like "Your route".
    private val initialOrigin = savedState.get<String>("origin").orEmpty().trim()

    private val _state = MutableStateFlow(
        LocationSearchState(
            field = startField,
            chosenFrom = if (startField == LocationField.TO) initialOrigin.ifBlank { null } else null,
            currentPlace = currentPlaceCache.load(),
        ),
    )
    val state: StateFlow<LocationSearchState> = _state

    private val _done = MutableStateFlow<PickedLocations?>(null)
    val done: StateFlow<PickedLocations?> = _done

    private var fix: LatLng? = null
    private var searchJob: Job? = null
    private var routeJob: Job? = null
    private var currentPlaceJob: Job? = null

    /** Type-ahead delay; tests set it to 0. */
    internal var debounceMs: Long = 300L

    init { loadRecents() }

    private fun loadRecents() {
        viewModelScope.launch {
            val recents = runCatching { api.bookings().bookings }.getOrDefault(emptyList())
                .sortedByDescending { it.board.at.ifBlank { "" } }
                .mapNotNull { b ->
                    val stop = b.board
                    if (stop.hasCoords && stop.name.isNotBlank()) {
                        PlaceResult(name = stop.name, area = stop.area, state = stop.city, lat = stop.lat, lng = stop.lng)
                    } else {
                        null
                    }
                }
                .distinctBy { "${it.name.lowercase()}|${it.state.lowercase()}" }
                .take(2)
            _state.update { it.copy(recent = recents) }
        }
    }

    fun setUserLocation(location: LatLng?) {
        if (fix == location) return
        fix = location
        if (location != null) resolveCurrentPlace(location)
        val s = _state.value
        if (!s.tooShort && _done.value == null && !s.preview) searchNow()
    }

    /**
     * Shows the cached current place straight away (if any) and refreshes it
     * from the fix in the background, saving the result for next time.
     */
    private fun resolveCurrentPlace(location: LatLng) {
        currentPlaceJob?.cancel()
        _state.update { it.copy(locating = true, currentPlace = it.currentPlace ?: currentPlaceCache.load()) }
        currentPlaceJob = viewModelScope.launch {
            try {
                val place = api.reversePlace(location.lat, location.lng).place
                if (place != null && place.name.isNotBlank()) {
                    val resolved = place.copy(lat = location.lat, lng = location.lng)
                    currentPlaceCache.save(resolved)
                    _state.update { it.copy(locating = false, currentPlace = resolved) }
                } else {
                    _state.update { it.copy(locating = false) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Keep whatever was cached; tapping "Current location" can retry.
                _state.update { it.copy(locating = false) }
            }
        }
    }

    fun onQueryChange(value: String) {
        searchJob?.cancel()
        val next = _state.value.copy(query = value, results = emptyList(), searched = false, error = null)
        if (next.tooShort) {
            _state.value = next.copy(loading = false)
            return
        }
        _state.value = next.copy(loading = true)
        val q = next.trimmed
        searchJob = viewModelScope.launch {
            if (debounceMs > 0) delay(debounceMs)
            runSearch(q)
        }
    }

    fun retry() {
        if (_state.value.tooShort) return
        searchNow()
    }

    fun clearQuery() = onQueryChange("")

    private fun searchNow() {
        val s = _state.value
        if (s.tooShort) return
        searchJob?.cancel()
        _state.update { it.copy(loading = true, results = emptyList(), searched = false, error = null) }
        val q = s.trimmed
        searchJob = viewModelScope.launch { runSearch(q) }
    }

    private suspend fun runSearch(q: String) {
        try {
            val r = api.searchPlaces(q, fix?.lat, fix?.lng)
            _state.update { it.copy(loading = false, results = r.results, searched = true, error = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(loading = false, results = emptyList(), searched = false, error = e.userMessage()) }
        }
    }

    /** Tapping a result or a recent place: From → asks for To; To → preview or done. */
    fun choose(place: PlaceResult) {
        if (_done.value != null) return
        val s = _state.value
        searchJob?.cancel()
        if (s.field == LocationField.FROM) {
            routeJob?.cancel()
            _state.update {
                it.copy(
                    field = LocationField.TO,
                    chosenFrom = place.name,
                    fromPlace = place,
                    toPlace = null,
                    route = null,
                    routeLoading = false,
                    query = "",
                    results = emptyList(),
                    loading = false,
                    searched = false,
                    error = null,
                )
            }
            return
        }
        if (s.chosenFrom == null) {
            // No origin to preview a route for: finish straight away.
            _state.update { it.copy(query = "", results = emptyList(), loading = false, searched = false, error = null) }
            _done.value = PickedLocations(from = null, to = place.name, toLat = place.lat, toLng = place.lng)
        } else {
            _state.update {
                it.copy(
                    field = LocationField.TO,
                    toPlace = place,
                    query = "",
                    results = emptyList(),
                    loading = false,
                    searched = false,
                    error = null,
                )
            }
            loadRoute(s.fromPlace, place)
        }
    }

    /**
     * Fetches the driving route (with both ends snapped to the nearest
     * highway) for the preview. Without coordinates for both places, or when
     * routing is unavailable, the preview keeps the straight line.
     */
    private fun loadRoute(from: PlaceResult?, to: PlaceResult?) {
        routeJob?.cancel()
        if (from == null || to == null) {
            _state.update { it.copy(route = null, routeLoading = false) }
            return
        }
        _state.update { it.copy(route = null, routeLoading = true) }
        routeJob = viewModelScope.launch {
            try {
                val route = api.route(from.lat, from.lng, to.lat, to.lng)
                _state.update { it.copy(route = route, routeLoading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(route = null, routeLoading = false) }
            }
        }
    }

    /** Confirms the route preview: reports both places and closes the screen. */
    fun finish() {
        val s = _state.value
        val to = s.toPlace ?: return
        val from = s.fromPlace
        _done.value = PickedLocations(
            from = s.chosenFrom,
            to = to.name,
            fromLat = from?.lat,
            fromLng = from?.lng,
            toLat = to.lat,
            toLng = to.lng,
        )
    }

    /** From the route preview, go back to searching for [field]. */
    fun editField(field: LocationField) {
        searchJob?.cancel()
        routeJob?.cancel()
        _state.update { s ->
            when (field) {
                LocationField.FROM -> s.copy(
                    field = LocationField.FROM,
                    chosenFrom = null,
                    fromPlace = null,
                    toPlace = null,
                    route = null,
                    routeLoading = false,
                    query = "",
                    results = emptyList(),
                    loading = false,
                    searched = false,
                    error = null,
                )
                LocationField.TO -> s.copy(
                    field = LocationField.TO,
                    toPlace = null,
                    route = null,
                    routeLoading = false,
                    query = "",
                    results = emptyList(),
                    loading = false,
                    searched = false,
                    error = null,
                )
            }
        }
    }

    /**
     * Picks the rider's current place. The resolved (or cached) place is used
     * straight away; without one it reverse-geocodes the fix first.
     */
    fun chooseCurrentLocation() {
        val s = _state.value
        s.currentPlace?.let {
            choose(it)
            return
        }
        if (s.locating) return
        val f = fix
        if (f == null) {
            _state.update { it.copy(error = "Turn on location to use your current location.") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(locating = true, error = null) }
            try {
                val place = api.reversePlace(f.lat, f.lng).place
                if (place != null && place.name.isNotBlank()) {
                    val resolved = place.copy(lat = f.lat, lng = f.lng)
                    currentPlaceCache.save(resolved)
                    _state.update { it.copy(locating = false, currentPlace = resolved) }
                    choose(resolved)
                } else {
                    _state.update { it.copy(locating = false, error = "We couldn't find your location. Type a place instead.") }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(locating = false, error = e.userMessage()) }
            }
        }
    }
}
