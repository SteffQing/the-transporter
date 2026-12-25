package ng.transporter.driver

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.model.formatNaira
import ng.transporter.model.DriverPublishedTrip
import ng.transporter.model.PlaceResult
import ng.transporter.model.RouteResponse
import ng.transporter.network.PublishPlace
import ng.transporter.network.PublishTripBody
import ng.transporter.network.TransporterApi
import ng.transporter.network.apiProblem
import ng.transporter.network.userMessage
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject

data class DriverPublishState(
    val from: PlaceResult,
    val to: PlaceResult,
    val routes: List<RouteResponse> = emptyList(),
    val selectedRouteIndex: Int = 0,
    val loadingRoutes: Boolean = true,
    val publishing: Boolean = false,
    val maxSeats: Int = 0,
    /** The platform's share of each seat, in percent; null until the server says. */
    val commissionPct: Int? = null,
    /** Picked on Home; fixed here. */
    val date: String = LocalDate.now(LAGOS).plusDays(1).toString(),
    val time: String = "08:00",
    /** Picked on Home; fixed here. */
    val seats: String = "1",
    val contributionNaira: String = "",
    val notes: String = "",
    val approval: String = "manual",
    val error: String? = null,
    val publishedTrip: DriverPublishedTrip? = null,
) {
    val selectedRoute: RouteResponse? get() = routes.getOrNull(selectedRouteIndex)
    /** Why the departure time can't be used, or null. The server checks the same. */
    val timeProblem: String? get() = departureTimeProblem(date, time, selectedRoute?.durationS)
    val canPublish: Boolean get() {
        val count = seats.toIntOrNull()
        val contribution = contributionNaira.toLongOrNull()
        return selectedRoute != null && maxSeats > 0 && count != null &&
            count in 1..maxSeats && contribution != null && contribution > 0 && timeProblem == null
    }
}

@HiltViewModel
class DriverPublishViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val api: TransporterApi,
) : ViewModel() {
    private val from = PlaceResult(
        name = savedState.get<String>("from").orEmpty(),
        lat = savedState.get<String>("fromLat")?.toDoubleOrNull() ?: 0.0,
        lng = savedState.get<String>("fromLng")?.toDoubleOrNull() ?: 0.0,
    )
    private val to = PlaceResult(
        name = savedState.get<String>("to").orEmpty(),
        lat = savedState.get<String>("toLat")?.toDoubleOrNull() ?: 0.0,
        lng = savedState.get<String>("toLng")?.toDoubleOrNull() ?: 0.0,
    )
    private val _state = MutableStateFlow(
        DriverPublishState(from = from, to = to).let { blank ->
            // The home form already asked for the day and the seats.
            blank.copy(
                date = savedState.get<String>("date").orEmpty().ifBlank { blank.date },
                seats = savedState.get<Int>("seats")?.takeIf { it > 0 }?.toString() ?: blank.seats,
            )
        },
    )
    val state: StateFlow<DriverPublishState> = _state

    init { load() }

    /** [notice] is shown above the routes while they load again (why the driver has to pick once more). */
    private fun load(notice: String? = null) = viewModelScope.launch {
        _state.update {
            if (notice == null) it.copy(loadingRoutes = true, error = null)
            else it.copy(loadingRoutes = true, error = notice, routes = emptyList(), selectedRouteIndex = 0)
        }
        runCatching {
            val routes = api.routeAlternatives(from.lat, from.lng, to.lat, to.lng).routes
            val seats = runCatching { api.driverMe().driver.seats }.getOrDefault(0)
            val fee = runCatching { api.driverFees().commissionPct }.getOrNull()
            Triple(routes, seats, fee)
        }.onSuccess { (routes, seats, fee) ->
            _state.update { it.copy(routes = routes, maxSeats = seats, commissionPct = fee ?: it.commissionPct, loadingRoutes = false) }
        }.onFailure { e ->
            _state.update { it.copy(loadingRoutes = false, error = e.userMessage()) }
        }
    }

    fun selectRoute(index: Int) {
        if (index !in _state.value.routes.indices) return
        _state.update { it.copy(selectedRouteIndex = index, error = null) }
    }

    fun setTime(hour: Int, minute: Int) {
        if (hour !in 0..23 || minute !in 0..59) return
        _state.update { it.copy(time = "%02d:%02d".format(hour, minute), error = null) }
    }
    fun updateContribution(value: String) = _state.update { it.copy(contributionNaira = value.filter { it.isDigit() }.take(8)) }
    fun updateNotes(value: String) = _state.update { it.copy(notes = value.take(300)) }
    fun updateApproval(value: String) = _state.update { it.copy(approval = value) }

    fun publish() = viewModelScope.launch {
        val s = _state.value
        if (s.maxSeats == 0) {
            _state.update { it.copy(error = "Preview only. Complete driver verification before publishing a journey.") }
            return@launch
        }
        val route = s.selectedRoute ?: return@launch
        val departure = runCatching {
            LocalDate.parse(s.date).atTime(LocalTime.parse(s.time))
                .atZone(LAGOS).toOffsetDateTime().toString()
        }.getOrElse {
            _state.update { it.copy(error = "Enter a valid departure date (YYYY-MM-DD) and time (HH:MM).") }
            return@launch
        }
        s.timeProblem?.let { problem -> _state.update { it.copy(error = problem) }; return@launch }
        val seats = s.seats.toIntOrNull()
        val contribution = s.contributionNaira.toLongOrNull()
        if (seats == null || seats !in 1..s.maxSeats || contribution == null || contribution <= 0) {
            _state.update { it.copy(error = "Check the seat count and contribution per seat.") }
            return@launch
        }
        _state.update { it.copy(publishing = true, error = null) }
        runCatching {
            api.publishTrip(
                PublishTripBody(
                    from = PublishPlace(from.name, from.area, from.state, from.lat, from.lng),
                    to = PublishPlace(to.name, to.area, to.state, to.lat, to.lng),
                    departureAt = departure,
                    seats = seats,
                    contributionKobo = contribution * 100,
                    notes = s.notes,
                    approval = s.approval,
                    routeIndex = s.selectedRouteIndex,
                    routeId = route.id,
                ),
            )
        }.onSuccess { trip ->
            _state.update { it.copy(publishing = false, publishedTrip = trip) }
        }.onFailure { e ->
            val problem = e.apiProblem()
            if (problem != null && problem.code == ROUTE_PROVIDER_CHANGED) {
                // The map service changed since the routes were drawn: show why and load them again to pick one.
                _state.update { it.copy(publishing = false) }
                load(notice = problem.message)
            } else {
                _state.update { it.copy(publishing = false, error = problem?.message ?: e.userMessage()) }
            }
        }
    }
}

/** The error code the server answers a publish with when the road was drawn by another map service. */
private const val ROUTE_PROVIDER_CHANGED = "route_provider_changed"

/** Trips run on Lagos time, as the server does. */
internal val LAGOS: ZoneId = ZoneId.of("Africa/Lagos")

internal val FIRST_DEPARTURE: LocalTime = LocalTime.of(6, 0)
internal val LAST_DEPARTURE: LocalTime = LocalTime.of(18, 0)
/** Trips must arrive by 8 PM. */
internal val LATEST_ARRIVAL: LocalTime = LocalTime.of(20, 0)
/** The server wants a departure at least this far ahead. */
internal const val MIN_LEAD_MINUTES = 30L

/** The drive in whole minutes, rounded as the server does. */
internal fun driveMinutes(driveS: Int): Int = maxOf(1, Math.round(driveS / 60.0).toInt())

/**
 * Why [date] at [time] can't be a departure, in words for the driver, or null.
 * Trips leave from 6 AM to 6 PM, arrive by 8 PM, and leave at least 30 minutes
 * from now. The server checks the same.
 */
internal fun departureTimeProblem(
    date: String,
    time: String,
    driveS: Int?,
    now: java.time.ZonedDateTime = java.time.ZonedDateTime.now(LAGOS),
): String? {
    val t = runCatching { LocalTime.parse(time) }.getOrNull() ?: return "Pick a departure time."
    val d = runCatching { LocalDate.parse(date) }.getOrNull() ?: return "Pick the day on Home first."
    val arrivalMin = driveS?.let { t.hour * 60 + t.minute + driveMinutes(it) }
    val latestMin = LATEST_ARRIVAL.hour * 60
    return when {
        t.isBefore(FIRST_DEPARTURE) || t.isAfter(LAST_DEPARTURE) -> "Trips leave between 6 AM and 6 PM."
        arrivalMin != null && arrivalMin > latestMin -> {
            val leaveBy = latestMin - driveMinutes(driveS)
            if (leaveBy < FIRST_DEPARTURE.hour * 60) "Night trips aren't supported, and this drive is too long to finish by 8 PM."
            else "Night trips aren't supported. For this drive, leave by ${timeLabel("%02d:%02d".format(leaveBy / 60, leaveBy % 60))}."
        }
        d.atTime(t).atZone(LAGOS).isBefore(now.plusMinutes(MIN_LEAD_MINUTES)) -> "Leave at least 30 minutes from now."
        else -> null
    }
}

/**
 * What the driver takes home at this price, said before they publish. The split is the
 * server's (the fee is taken off each seat, rounded down in kobo). Riders going part of the
 * way pay a share by distance, so the total is for every seat filled the whole way. Null
 * until there's a price.
 */
internal fun earningsWords(perSeatNaira: Long?, seats: Int?, commissionPct: Int?): String? {
    if (perSeatNaira == null || perSeatNaira <= 0 || seats == null || seats <= 0) return null
    val seatKobo = perSeatNaira * 100
    if (commissionPct == null) return "Riders going part of the way pay less than ${formatNaira(seatKobo)}."
    val keepKobo = seatKobo - seatKobo * commissionPct / 100
    val each = "You get ${formatNaira(keepKobo)} a seat after our $commissionPct% fee."
    val all = if (seats == 1) "" else " ${formatNaira(keepKobo * seats)} if all $seats seats go the whole way."
    return each + all + " Riders going part of the way pay less."
}
