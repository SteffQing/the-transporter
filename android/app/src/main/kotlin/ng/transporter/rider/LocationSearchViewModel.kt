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
import ng.transporter.model.PlannedStop
import ng.transporter.model.RouteResponse
import ng.transporter.network.TransporterApi
import ng.transporter.network.userMessage
import ng.transporter.ui.MAX_NUMBERED_PINS
import javax.inject.Inject
import kotlin.math.abs

/** Both ends of a journey, handed back to Home where the date and seats are picked. */
data class PickedRoute(val from: PlaceResult, val to: PlaceResult)

enum class SearchStep {
    /** The map, with From and To floating on it. */
    START,

    /** Typing a place: its matches are numbered on the map and in the list. */
    TYPE,

    /** Moving the map under a pin. */
    PIN,

    /** Both ends picked, with the road drawn between them. */
    ROUTE,
}

data class LocationSearchState(
    val step: SearchStep = SearchStep.START,
    val field: LocationField = LocationField.TO,
    /** Drivers use the same search; only the last button is worded differently. */
    val drive: Boolean = false,
    val from: PlaceResult? = null,
    val to: PlaceResult? = null,
    val query: String = "",
    val loading: Boolean = false,
    val results: List<PlaceResult> = emptyList(),
    val searched: Boolean = false,
    val error: String? = null,
    /** Places from earlier trips, newest first. */
    val recent: List<PlaceResult> = emptyList(),
    val locating: Boolean = false,
    /** Where the person is, by name. Kept on the phone, refreshed whenever a position arrives. */
    val currentPlace: PlaceResult? = null,
    /** Something to say about the last tap, such as the same place for both ends. */
    val notice: String? = null,
    val route: RouteResponse? = null,
    val routeLoading: Boolean = false,
    /** Where the pin starts, so the map can go there. */
    val pinStart: LatLng? = null,
    /** The place under the pin; null while it is being named. */
    val spot: PlaceResult? = null,
    val spotError: String? = null,
) {
    // `this.field`: a bare `field` inside a getter is the backing-field keyword.
    fun place(which: LocationField): PlaceResult? = if (which == LocationField.FROM) from else to
    val trimmed: String get() = query.trim()
    val tooShort: Boolean get() = trimmed.length < MIN_QUERY_LENGTH

    /** What the list and the numbered pins show: matches, or recent places before typing. */
    val shown: List<PlaceResult>
        get() {
            if (!tooShort) return results
            val other = place(this.field.other)
            return recent.filter { other == null || !samePlace(it, other) }
        }

    companion object {
        const val MIN_QUERY_LENGTH = 2
    }
}

val LocationField.other: LocationField get() = if (this == LocationField.FROM) LocationField.TO else LocationField.FROM

/** Two names for one spot, or two spots too close to need a ride. */
fun samePlace(a: PlaceResult, b: PlaceResult): Boolean =
    if (a.hasCoords && b.hasCoords) {
        abs(a.lat - b.lat) < SAME_PLACE_DEGREES && abs(a.lng - b.lng) < SAME_PLACE_DEGREES
    } else {
        a.name.equals(b.name, ignoreCase = true)
    }

private const val SAME_PLACE_DEGREES = 0.002 // about 200 m
private const val MAX_RECENT = 3
private const val MY_LOCATION = "My location"
private const val PINNED = "Pinned spot"
private val LOKOJA = LatLng(7.8023, 6.7429)

/**
 * Finds the two ends of a journey: by name, from recent places, from where the
 * person is, or by moving the map under a pin. Nothing reaches Home until
 * [finish], so leaving early keeps the old route.
 */
@HiltViewModel
class LocationSearchViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val api: TransporterApi,
    private val currentPlaceCache: CurrentPlaceCache,
) : ViewModel() {
    private val _state: MutableStateFlow<LocationSearchState>
    val state: StateFlow<LocationSearchState>

    private val _done = MutableStateFlow<PickedRoute?>(null)
    val done: StateFlow<PickedRoute?> = _done

    private var fix: LatLng? = null
    private var searchJob: Job? = null
    private var routeJob: Job? = null
    private var currentPlaceJob: Job? = null
    private var spotJob: Job? = null

    /** Type-ahead delay, also used while the map settles; tests set it to 0. */
    internal var debounceMs: Long = 300L

    init {
        fun place(name: String): PlaceResult? {
            val label = savedState.get<String>(name).orEmpty().trim()
            val lat = savedState.get<String>("${name}Lat")?.toDoubleOrNull()
            val lng = savedState.get<String>("${name}Lng")?.toDoubleOrNull()
            // A place without a position can't be drawn or published, so it is picked again.
            return if (label.isEmpty() || lat == null || lng == null) null else PlaceResult(name = label, lat = lat, lng = lng)
        }
        val field = runCatching { LocationField.valueOf(savedState.get<String>("field").orEmpty()) }.getOrDefault(LocationField.TO)
        val from = place("from")
        val to = place("to")
        _state = MutableStateFlow(
            LocationSearchState(
                step = if (field == LocationField.TO && to == null) SearchStep.START else SearchStep.TYPE,
                field = field,
                drive = savedState.get<String>("drive").toBoolean(),
                from = from,
                to = to,
                currentPlace = currentPlaceCache.load(),
            ),
        )
        state = _state
        loadRecents()
    }

    private fun loadRecents() {
        viewModelScope.launch {
            val bookings = try {
                api.bookings().bookings
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@launch // recent places are a shortcut, not worth an error
            }
            val recents = bookings.sortedByDescending { it.board.at }
                .flatMap { listOf(it.alight, it.board) }
                .filter { it.hasCoords && it.name.isNotBlank() }
                .map { it.asPlace() }
                .distinctBy { "${it.name.lowercase()}|${it.state.lowercase()}" }
                .take(MAX_RECENT)
            _state.update { it.copy(recent = recents) }
        }
    }

    private fun PlannedStop.asPlace() = PlaceResult(name = name, area = area, state = city, lat = lat, lng = lng)

    fun setUserLocation(location: LatLng?) {
        if (fix == location) return
        fix = location
        if (location != null) nameCurrentPlace(location, thenChoose = false)
        // Results near the person come first, so a search under way is worth repeating.
        if (!_state.value.tooShort && _state.value.step == SearchStep.TYPE) searchNow()
    }

    private fun nameCurrentPlace(at: LatLng, thenChoose: Boolean) {
        currentPlaceJob?.cancel()
        _state.update { it.copy(locating = true, notice = null) }
        currentPlaceJob = viewModelScope.launch {
            try {
                val place = api.reversePlace(at.lat, at.lng).place?.takeIf { it.name.isNotBlank() }?.copy(lat = at.lat, lng = at.lng)
                if (place == null) {
                    // We know where they are, only not what it's called. The ride needs the spot, not the name.
                    _state.update { it.copy(locating = false) }
                    if (thenChoose) choose(PlaceResult(name = MY_LOCATION, lat = at.lat, lng = at.lng))
                    return@launch
                }
                currentPlaceCache.save(place)
                _state.update { s ->
                    // Most journeys start where the person is, so From fills itself in until they say otherwise.
                    val start = s.from == null && s.step == SearchStep.START && s.to == null
                    s.copy(locating = false, currentPlace = place, from = if (start) place else s.from)
                }
                if (thenChoose) choose(place)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(locating = false, notice = if (thenChoose) e.userMessage() else it.notice) }
            }
        }
    }

    /** The "Current location" row. */
    fun chooseCurrentLocation() {
        val at = fix ?: return
        val known = _state.value.currentPlace
        // A place remembered from another day is not where they are now.
        if (known != null && known.lat == at.lat && known.lng == at.lng) choose(known) else nameCurrentPlace(at, thenChoose = true)
    }

    /** Starts typing a place for [field]; both ends stay as they are until one is picked. */
    fun edit(field: LocationField) {
        searchJob?.cancel()
        _state.update { it.cleared().copy(step = SearchStep.TYPE, field = field) }
    }

    private fun LocationSearchState.cleared() =
        copy(query = "", results = emptyList(), loading = false, searched = false, error = null, notice = null)

    fun onQueryChange(value: String) {
        searchJob?.cancel()
        _state.update { it.cleared().copy(query = value, loading = value.trim().length >= LocationSearchState.MIN_QUERY_LENGTH) }
        val q = _state.value.trimmed
        if (_state.value.tooShort) return
        searchJob = viewModelScope.launch {
            if (debounceMs > 0) delay(debounceMs)
            runSearch(q)
        }
    }

    fun retry() {
        if (!_state.value.tooShort) searchNow()
    }

    private fun searchNow() {
        searchJob?.cancel()
        _state.update { it.copy(loading = true, results = emptyList(), searched = false, error = null) }
        val q = _state.value.trimmed
        searchJob = viewModelScope.launch { runSearch(q) }
    }

    private suspend fun runSearch(q: String) {
        try {
            val found = api.searchPlaces(q, fix?.lat, fix?.lng).results.take(MAX_NUMBERED_PINS)
            _state.update { it.copy(loading = false, results = found, searched = true) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(loading = false, error = e.userMessage()) }
        }
    }

    /** Search on the keyboard takes the first match. */
    fun chooseFirst() {
        _state.value.results.firstOrNull()?.let(::choose)
    }

    /** Fills the end being edited, then asks for the other one, or draws the road when both are there. */
    fun choose(place: PlaceResult) {
        if (_done.value != null) return
        val s = _state.value
        val other = s.place(s.field.other)
        if (other != null && samePlace(place, other)) {
            _state.update { it.copy(notice = "Pick two different places.") }
            return
        }
        searchJob?.cancel()
        spotJob?.cancel()
        _state.update {
            val filled = if (it.field == LocationField.FROM) it.copy(from = place) else it.copy(to = place)
            filled.cleared().copy(
                step = if (other == null) SearchStep.TYPE else SearchStep.ROUTE,
                field = if (other == null) it.field.other else it.field,
                route = null,
            )
        }
        if (other != null) loadRoute()
    }

    private fun loadRoute() {
        routeJob?.cancel()
        val from = _state.value.from ?: return
        val to = _state.value.to ?: return
        _state.update { it.copy(route = null, routeLoading = true) }
        routeJob = viewModelScope.launch {
            // Without a road the map draws a straight line: the drawing is a help, not a condition.
            val route = try {
                api.route(from.lat, from.lng, to.lat, to.lng)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            _state.update { it.copy(route = route, routeLoading = false) }
        }
    }

    // ---- choose on the map ----

    fun openPin() {
        searchJob?.cancel()
        val s = _state.value
        fun PlaceResult?.at() = this?.takeIf { it.hasCoords }?.let { LatLng(it.lat, it.lng) }
        val start = s.place(s.field).at() ?: fix ?: s.place(s.field.other).at() ?: LOKOJA
        _state.update { it.copy(step = SearchStep.PIN, pinStart = start, loading = false, notice = null) }
        // The map may already be there and never report a move.
        nameSpot(start)
    }

    /** The map stopped with [at] under the pin. */
    fun mapSettled(at: LatLng) {
        if (_state.value.step == SearchStep.PIN) nameSpot(at)
    }

    private var spotAt: LatLng? = null

    private fun nameSpot(at: LatLng) {
        spotJob?.cancel()
        spotAt = at
        _state.update { it.copy(spot = null, spotError = null, notice = null) }
        spotJob = viewModelScope.launch {
            if (debounceMs > 0) delay(debounceMs)
            try {
                val place = api.reversePlace(at.lat, at.lng).place?.takeIf { it.name.isNotBlank() } ?: PlaceResult(name = PINNED)
                _state.update { it.copy(spot = place.copy(lat = at.lat, lng = at.lng)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(spotError = e.userMessage()) }
            }
        }
    }

    fun retrySpot() {
        spotAt?.let(::nameSpot)
    }

    fun useSpot() {
        _state.value.spot?.let(::choose)
    }

    // ---- leaving ----

    /** One step back. False when there is nothing left to go back to but Home. */
    fun back(): Boolean {
        val s = _state.value
        val step = when {
            s.step == SearchStep.PIN -> SearchStep.TYPE
            s.step == SearchStep.TYPE && s.from != null && s.to != null && routeJob != null -> SearchStep.ROUTE
            else -> return false
        }
        searchJob?.cancel()
        spotJob?.cancel()
        _state.update { it.cleared().copy(step = step) }
        return true
    }

    fun finish() {
        val s = _state.value
        _done.value = PickedRoute(s.from ?: return, s.to ?: return)
    }
}
