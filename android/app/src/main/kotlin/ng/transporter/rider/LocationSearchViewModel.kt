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
import ng.transporter.network.TransporterApi
import ng.transporter.network.userMessage
import javax.inject.Inject

/** A completed pick: [from] is null when the screen only asked for the destination. */
data class PickedLocations(val from: String?, val to: String)

data class LocationSearchState(
    val field: LocationField = LocationField.TO,
    val query: String = "",
    val loading: Boolean = false,
    val results: List<PlaceResult> = emptyList(),
    val searched: Boolean = false,
    val error: String? = null,
    /** Set after the origin was picked when the flow started from "From". */
    val chosenFrom: String? = null,
) {
    // `this.field`: a bare `field` inside a getter is the backing-field keyword.
    val prompt: String get() = if (this.field == LocationField.TO) "Where to?" else "Where from?"
    val trimmed: String get() = query.trim()
    val tooShort: Boolean get() = trimmed.length < MIN_QUERY_LENGTH

    companion object {
        const val MIN_QUERY_LENGTH = 2
    }
}

/**
 * Places search for the map + bottom sheet screen (docs/design/HomeP.png).
 *
 * Nothing is searched until the rider has typed at least 2 characters; then
 * results are fetched after a short type-ahead delay, with the rider's
 * coordinates when available so the backend ranks places in their state
 * first. Tapping a place picks it: From → asks for To next; To → done.
 */
@HiltViewModel
class LocationSearchViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val api: TransporterApi,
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
        ),
    )
    val state: StateFlow<LocationSearchState> = _state

    private val _done = MutableStateFlow<PickedLocations?>(null)
    val done: StateFlow<PickedLocations?> = _done

    private var fix: LatLng? = null
    private var searchJob: Job? = null

    /** Type-ahead delay; tests set it to 0. */
    internal var debounceMs: Long = 300L

    fun setUserLocation(location: LatLng?) {
        if (fix == location) return
        fix = location
        val s = _state.value
        if (!s.tooShort && _done.value == null) searchNow()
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

    /** Tapping a result: From → remembers it and asks for To; To → finishes. */
    fun choose(place: PlaceResult) {
        if (_done.value != null) return
        val s = _state.value
        if (s.field == LocationField.FROM) {
            searchJob?.cancel()
            _state.update {
                it.copy(
                    field = LocationField.TO,
                    chosenFrom = place.name,
                    query = "",
                    results = emptyList(),
                    loading = false,
                    searched = false,
                    error = null,
                )
            }
        } else {
            _done.value = PickedLocations(from = s.chosenFrom, to = place.name)
        }
    }
}
