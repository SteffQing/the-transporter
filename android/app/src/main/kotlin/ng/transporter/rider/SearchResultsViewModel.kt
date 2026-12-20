package ng.transporter.rider

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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

    init { load() }

    fun setSearchRadius(km: Int) {
        if (km !in listOf(25, 50, 75, 100) || km == _state.value.searchRadiusKm) return
        _state.update { it.copy(searchRadiusKm = km) }
        load()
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
