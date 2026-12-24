package ng.transporter.rider

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.model.DriverBookingRequest
import ng.transporter.model.DriverPublishedTrip
import ng.transporter.model.DriverProfile
import ng.transporter.model.LatLng
import ng.transporter.model.NearbyTrip
import ng.transporter.model.PassengerBooking
import ng.transporter.model.ServerEvent
import ng.transporter.model.parseStopTime
import ng.transporter.model.readyKobo
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import ng.transporter.model.BookingsResponse
import ng.transporter.model.DriverMe
import ng.transporter.model.TransfersResponse
import ng.transporter.model.User
import ng.transporter.network.Impact
import ng.transporter.network.NotificationsResponse
import ng.transporter.network.ResponseCache
import ng.transporter.network.VerificationStatus
import ng.transporter.network.RealtimeClient
import ng.transporter.network.RefreshBody
import ng.transporter.network.SessionStore
import ng.transporter.network.TransporterApi
import ng.transporter.network.VerificationCheck
import ng.transporter.network.userMessage
import ng.transporter.push.PushRegistrar
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import javax.inject.Inject

/**
 * As many as the largest vehicle a driver can register carries. There is no
 * limit per booking: the trip's own free seats decide, on the server.
 */
const val MAX_BOOKING_SEATS = 60

/** Each "Look further away" step, in km. The API accepts up to 100. */
val NEARBY_RADII_KM = listOf(25, 50, 100)

enum class NearbyStatus { IDLE, LOADING, FOUND, NONE, ERROR }

/** "Trips near you": journeys passing within [radiusKm] of the rider. */
data class NearbyState(
    val status: NearbyStatus = NearbyStatus.IDLE,
    val radiusKm: Int = NEARBY_RADII_KM.first(),
    val trips: List<NearbyTrip> = emptyList(),
    val error: String? = null,
) {
    val canLookFurther: Boolean get() = radiusKm < NEARBY_RADII_KM.last()
}

/** Riders asking to join, and everyone booked on the trip the note is about. */
data class RequestsState(
    val loading: Boolean = false,
    val pending: List<DriverBookingRequest> = emptyList(),
    val riders: List<DriverBookingRequest> = emptyList(),
    val busyIds: Set<String> = emptySet(),
    /** What the last answer did, or why it didn't work. */
    val notice: String? = null,
    val error: String? = null,
)

/** How many seats an ordinary car offers, until we know the driver's own. */
private const val DEFAULT_OFFER_SEATS = 4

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

enum class PaperStatus { ADD, CHECKING, FIX, DONE }

/** One thing a driver needs before their first trip. [note] is what the reviewer said is wrong. */
data class Paper(val kind: Kind, val status: PaperStatus, val note: String = "") {
    enum class Kind { EMAIL, ID, CAR, LICENCE, VEHICLE }
}

/** "Toyota Corolla, ABC123AA, 4 seats". */
internal fun vehicleLineOf(d: DriverProfile): String =
    listOf("${d.vehicleMake} ${d.vehicleModel}".trim(), d.plateNumber.trim(), if (d.seats > 0) seatLabel(d.seats) else "")
        .filter { it.isNotBlank() }
        .joinToString(", ")

/** What GET /v1/verification and the driver's own profile say, as one list. */
internal fun papersFrom(driver: DriverProfile, checks: List<VerificationCheck>): List<Paper> {
    fun paper(kind: Paper.Kind, check: String, verified: Boolean): Paper {
        val latest = checks.firstOrNull { it.kind == check }
        val status = when {
            verified || latest?.status == "approved" -> PaperStatus.DONE
            latest?.status == "submitted" -> PaperStatus.CHECKING
            latest?.status == "rejected" -> PaperStatus.FIX
            else -> PaperStatus.ADD
        }
        return Paper(kind, status, if (status == PaperStatus.FIX) latest?.note.orEmpty() else "")
    }
    return listOf(
        // Signing in proves the address, and only a car makes someone a driver.
        Paper(Paper.Kind.EMAIL, PaperStatus.DONE),
        paper(Paper.Kind.ID, "nin", driver.idVerified),
        Paper(Paper.Kind.CAR, PaperStatus.DONE),
        paper(Paper.Kind.LICENCE, "licence", driver.licenceVerified),
        paper(Paper.Kind.VEHICLE, "vehicle", driver.vehicleVerified),
    )
}

data class DashboardState(
    val loading: Boolean = true,
    val userName: String = "",
    val userEmail: String = "",
    val userPhone: String = "",
    val photo: String? = null,
    val role: String = "",
    val bookings: List<PassengerBooking> = emptyList(),
    val driverTrips: List<DriverPublishedTrip> = emptyList(),
    val error: String? = null,
    val nearby: NearbyState = NearbyState(),
    // Driver side.
    val requests: RequestsState = RequestsState(),
    val vehicleSeats: Int = 0,
    val vehicleName: String = "",
    /** "Toyota Corolla, ABC123AA, 4 seats" for Profile; empty until GET /v1/driver/me answers. */
    val vehicleLine: String = "",
    /** "pending", "approved" or "suspended"; null when unknown or not a driver. */
    val driverStatus: String? = null,
    val offeredSeats: Int? = null,
    /** Null until we know; a driver who has everything never sees the list. */
    val papers: List<Paper>? = null,
    /** Where a rider's own ID check stands; a driver's is in [papers]. Null until known. */
    val riderId: PaperStatus? = null,
    /** Notifications not opened yet. */
    val unread: Int = 0,
    /** Null until known. */
    val impact: Impact? = null,
    /** Refunds and payouts waiting for them to withdraw. */
    val readyKobo: Long = 0,
    val startingId: String? = null,
    val startError: String? = null,
    // Search card. All four must be set before Find my ride is enabled;
    // From and To are picked on the map + location search screen.
    val from: String = "",
    val to: String = "",
    val fromLat: Double? = null,
    val fromLng: Double? = null,
    val toLat: Double? = null,
    val toLng: Double? = null,
    val date: LocalDate = LocalDate.now().plusDays(1),
    val seats: Int = 1,
    /** A route has just come back from the search: Date and Seats hop once to show what comes next. */
    val hop: Boolean = false,
) {
    /** The soonest seat that is still ahead (pending, approved or confirmed). */
    val nextTrip: PassengerBooking?
        get() = bookings.filter { it.isUpcoming }.minByOrNull { it.board.at.ifBlank { "9999" } }

    /** The trip under way, or the driver's soonest one still to come. */
    val upcomingTrip: DriverPublishedTrip?
        get() = driverTrips.firstOrNull { it.status == "in_progress" }
            ?: driverTrips.filter { it.status == "published" }.minByOrNull { it.departureAt }

    val maxOffer: Int get() = if (vehicleSeats > 0) vehicleSeats else DEFAULT_OFFER_SEATS
    val offer: Int get() = (offeredSeats ?: maxOffer).coerceIn(1, maxOffer)

    val isDriver: Boolean get() = role == "driver"
    val idStatus: PaperStatus? get() = if (isDriver) papers?.firstOrNull { it.kind == Paper.Kind.ID }?.status else riderId
    val papersMissing: Boolean get() = papers.orEmpty().any { it.status != PaperStatus.DONE }
    val canSearch: Boolean get() = from.isNotBlank() && to.isNotBlank() && seats in 1..MAX_BOOKING_SEATS
    val canSwap: Boolean get() = to.isNotBlank()

    /** The same road again, on the day the form shows. */
    fun publishAgain(t: DriverPublishedTrip): TripSearch {
        val from = t.origin
        val to = t.destination
        return TripSearch(
            from?.name?.ifBlank { from.city }.orEmpty(), to?.name?.ifBlank { to.city }.orEmpty(), date.toString(),
            t.seatsTotal.coerceIn(1, maxOffer),
            from?.lat?.takeIf { from.hasCoords }, from?.lng?.takeIf { from.hasCoords },
            to?.lat?.takeIf { to.hasCoords }, to?.lng?.takeIf { to.hasCoords },
        )
    }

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

/** The driver's trips and the riders on them, as last seen; kept on the phone. */
@Serializable
internal data class SavedRequests(
    val trips: List<DriverPublishedTrip> = emptyList(),
    val pending: List<DriverBookingRequest> = emptyList(),
    val riders: List<DriverBookingRequest> = emptyList(),
)

/** Names of what the dashboard keeps in [ResponseCache]. */
internal object Saved {
    const val ME = "me"
    const val BOOKINGS = "bookings"
    const val MONEY = "transfers"
    const val IMPACT = "impact"
    const val NOTIFICATIONS = "notifications"
    const val DRIVER = "driver-me"
    const val CHECKS = "verification"
    const val REQUESTS = "driver-requests"
}

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val api: TransporterApi,
    private val sessions: SessionStore,
    realtime: RealtimeClient,
    private val push: PushRegistrar,
    private val cache: ResponseCache,
) : ViewModel() {
    // For tests that have nothing to do with push or saved answers.
    constructor(api: TransporterApi, sessions: SessionStore, realtime: RealtimeClient) :
        this(api, sessions, realtime, PushRegistrar.None, ResponseCache.None)
    constructor(api: TransporterApi, sessions: SessionStore, realtime: RealtimeClient, cache: ResponseCache) :
        this(api, sessions, realtime, PushRegistrar.None, cache)

    private val _state = MutableStateFlow(DashboardState())
    val state: StateFlow<DashboardState> = _state

    private val _openTrip = Channel<String>(Channel.BUFFERED)

    /** A trip that has just started: time for the on-the-road screen. */
    val openTrip: Flow<String> = _openTrip.receiveAsFlow()

    init {
        load()
        viewModelScope.launch {
            realtime.events.collect { e ->
                // A new request, a rider who paid, or someone who cancelled.
                if (e is ServerEvent.PlannedTripChanged && _state.value.isDriver) refreshDriver()
                // A finished trip changes what they saved.
                if (e is ServerEvent.PlannedTripChanged || e is ServerEvent.NotificationArrived) refreshImpact()
                if (e is ServerEvent.NotificationArrived) refreshUnread()
                if (e is ServerEvent.Reconnected) refreshAfterReconnect()
            }
        }
    }

    /** Asks the server and keeps the answer for next time. */
    private suspend fun <T> fresh(key: String, serializer: KSerializer<T>, call: suspend () -> T): T =
        call().also { cache.put(key, serializer, it) }

    /**
     * Draws what was kept from last time, if anything, so the first frame
     * isn't a skeleton. The server's answers replace it as they arrive.
     */
    private suspend fun showSaved(): Boolean {
        val me = cache.get(Saved.ME, User.serializer()) ?: return false
        val bookings = cache.get(Saved.BOOKINGS, BookingsResponse.serializer()) ?: return false
        showAccount(me, bookings.bookings)
        cache.get(Saved.MONEY, TransfersResponse.serializer())?.let { t -> _state.update { it.copy(readyKobo = t.transfers.readyKobo) } }
        cache.get(Saved.IMPACT, Impact.serializer())?.let { i -> _state.update { it.copy(impact = i) } }
        cache.get(Saved.NOTIFICATIONS, NotificationsResponse.serializer())?.let { n -> _state.update { it.copy(unread = n.unread) } }
        val checks = cache.get(Saved.CHECKS, VerificationStatus.serializer())?.checks.orEmpty()
        if (me.role == "driver") {
            cache.get(Saved.DRIVER, DriverMe.serializer())?.let { showDriver(it.driver, checks) }
            cache.get(Saved.REQUESTS, SavedRequests.serializer())?.let { r ->
                _state.update { it.copy(driverTrips = r.trips, requests = it.requests.copy(loading = false, pending = r.pending, riders = r.riders)) }
            }
        } else {
            _state.update { it.copy(riderId = riderIdFrom(checks)) }
        }
        return true
    }

    private fun showAccount(me: User, bookings: List<PassengerBooking>) {
        _state.update {
            it.copy(
                loading = false,
                userName = me.fullName,
                userEmail = me.email,
                userPhone = me.phone.orEmpty(),
                photo = me.photo,
                role = me.role,
                driverStatus = me.driverStatus,
                bookings = bookings,
                // The driver's own trips come next: until then "none yet" would be a guess.
                requests = if (me.role == "driver" && it.driverTrips.isEmpty()) it.requests.copy(loading = true) else it.requests,
            )
        }
    }

    fun load() = viewModelScope.launch {
        // Something on screen already (saved, or an earlier load): refresh behind it.
        val showing = _state.value.role.isNotEmpty() || showSaved()
        _state.update { it.copy(loading = !showing, error = null) }
        runCatching {
            // Both at once: each is a round trip to the server.
            coroutineScope {
                val me = async { fresh(Saved.ME, User.serializer()) { api.me() } }
                val bookings = async { fresh(Saved.BOOKINGS, BookingsResponse.serializer()) { api.bookings() }.bookings }
                me.await() to bookings.await()
            }
        }.onSuccess { (me, bookings) ->
            showAccount(me, bookings)
            loadMoney()
            refreshUnread()
            refreshImpact()
            if (me.role == "driver") {
                loadDriver()
                refreshDriver()
            } else {
                loadRiderId()
            }
        }.onFailure { e ->
            // Saved answers stay on screen; the error shows as a line above them, not instead of them.
            _state.update { it.copy(loading = false, error = e.userMessage()) }
        }
    }

    /**
     * The connection was down, and events missed meanwhile are not sent again: bookings,
     * the driver's trips and their riders are asked for again. Quietly, behind what is on
     * screen (saved answers included): a failure keeps it, and the answers are saved for next time.
     */
    private fun refreshAfterReconnect() {
        // Nothing on screen yet: the first load failed (opened offline) or is still on its way.
        if (_state.value.role.isEmpty()) {
            if (!_state.value.loading) load()
            return
        }
        quietly {
            val bookings = fresh(Saved.BOOKINGS, BookingsResponse.serializer()) { api.bookings() }.bookings
            _state.update { it.copy(bookings = bookings) }
        }
        if (_state.value.isDriver) viewModelScope.launch { refreshDriver() }
        refreshUnread()
        refreshImpact()
    }

    /** The CO₂ saved, worked out by the server from completed rides. A failure keeps the last number. */
    fun refreshImpact() {
        quietly { fresh(Saved.IMPACT, Impact.serializer()) { api.impact() }.let { i -> _state.update { it.copy(impact = i) } } }
    }

    /** The dot on the bell. */
    fun refreshUnread() {
        if (_state.value.role.isEmpty()) return
        quietly {
            fresh(Saved.NOTIFICATIONS, NotificationsResponse.serializer()) { api.notifications() }.unread
                .let { n -> _state.update { it.copy(unread = n) } }
        }
    }

    /** For extras on the screen that are not worth an error message. */
    private fun quietly(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private fun loadRiderId() = viewModelScope.launch {
        // Only a card on Profile, so a failure just leaves it out.
        try {
            val checks = fresh(Saved.CHECKS, VerificationStatus.serializer()) { api.verification() }.checks
            _state.update { it.copy(riderId = riderIdFrom(checks)) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private fun loadMoney() = viewModelScope.launch {
        // Only a line on Profile, so a failure is not worth a message.
        try {
            val ready = fresh(Saved.MONEY, TransfersResponse.serializer()) { api.transfers() }.transfers.readyKobo
            _state.update { it.copy(readyKobo = ready) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    /** They may have withdrawn since: Profile must not offer the same money again. */
    fun refreshMoney() {
        val s = _state.value
        if (s.role.isEmpty()) return
        loadMoney()
        if (!s.isDriver && s.riderId != PaperStatus.DONE) loadRiderId()
    }

    private fun showDriver(d: DriverProfile, checks: List<VerificationCheck>) {
        _state.update {
            it.copy(
                vehicleSeats = d.seats,
                vehicleName = d.vehicleModel.ifBlank { d.vehicleMake },
                vehicleLine = vehicleLineOf(d),
                driverStatus = it.driverStatus ?: d.status.ifBlank { null },
                papers = papersFrom(d, checks),
            )
        }
    }

    /** The driver's car, and what is still missing before a first trip. */
    private suspend fun loadDriver() {
        // Neither is worth a message: publishing says what is missing too.
        try {
            val d = fresh(Saved.DRIVER, DriverMe.serializer()) { api.driverMe() }.driver
            val complete = d.idVerified && d.licenceVerified && d.vehicleVerified
            val checks = if (complete) emptyList() else fresh(Saved.CHECKS, VerificationStatus.serializer()) { api.verification() }.checks
            showDriver(d, checks)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    /** Back from sending a paper, or from the browser: see what changed. */
    fun refreshPapers() {
        if (!_state.value.isDriver || !_state.value.papersMissing) return
        viewModelScope.launch { loadDriver() }
    }

    private suspend fun refreshDriver() {
        // Only a skeleton when there is nothing to show yet.
        _state.update { it.copy(requests = it.requests.copy(loading = it.driverTrips.isEmpty() && it.requests.pending.isEmpty(), error = null)) }
        try {
            val trips = api.driverTrips().trips
            _state.update { it.copy(driverTrips = trips) }
            val upcoming = _state.value.upcomingTrip
            val asked = trips.filter { it.status == "published" && it.pendingRequests > 0 && it.id != upcoming?.id }
            // Every trip's riders at once, not one trip after another.
            val (riders, others) = coroutineScope {
                val mine = async { upcoming?.let { api.driverTripBookings(it.id).bookings }.orEmpty() }
                val rest = asked.map { t -> async { api.driverTripBookings(t.id).bookings } }
                mine.await() to rest.awaitAll().flatten()
            }
            val pending = (riders + others).filter { it.status == "pending" }
            _state.update { it.copy(requests = it.requests.copy(loading = false, pending = pending, riders = riders)) }
            cache.put(Saved.REQUESTS, SavedRequests.serializer(), SavedRequests(trips, pending, riders))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(requests = it.requests.copy(loading = false, error = e.userMessage())) }
        }
    }

    fun retryRequests() = viewModelScope.launch { refreshDriver() }

    fun accept(request: DriverBookingRequest) =
        answer(request, "Seat held for ${request.firstName}. They can pay now.") { api.approveBooking(request.id) }

    fun decline(request: DriverBookingRequest) =
        answer(request, "${request.firstName}'s request was declined.") { api.declineBooking(request.id) }

    private fun answer(request: DriverBookingRequest, done: String, call: suspend () -> Unit) {
        if (request.id in _state.value.requests.busyIds) return
        viewModelScope.launch {
            _state.update { it.copy(requests = it.requests.copy(busyIds = it.requests.busyIds + request.id, notice = null)) }
            val notice = try {
                call()
                done
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.userMessage()
            }
            // Fetched again either way: a refusal (409) usually means the list on screen is out of date.
            refreshDriver()
            _state.update { it.copy(requests = it.requests.copy(busyIds = it.requests.busyIds - request.id, notice = notice)) }
        }
    }

    fun startTrip(id: String) {
        if (_state.value.startingId != null) return
        viewModelScope.launch {
            _state.update { it.copy(startingId = id, startError = null) }
            try {
                api.startTrip(id)
                _state.update { it.copy(startingId = null) }
                _openTrip.send(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(startingId = null, startError = e.userMessage()) }
                refreshDriver()
            }
        }
    }

    /** Fills the form with a trip already taken; the rider only picks the day. */
    fun bookAgain(b: PassengerBooking) {
        val from = b.board
        val to = b.alight
        chooseLocation(LocationField.FROM, from.name.ifBlank { from.city }, from.lat.takeIf { from.hasCoords }, from.lng.takeIf { from.hasCoords })
        chooseLocation(LocationField.TO, to.name.ifBlank { to.city }, to.lat.takeIf { to.hasCoords }, to.lng.takeIf { to.hasCoords })
        _state.update { it.copy(seats = b.seats.coerceIn(1, MAX_BOOKING_SEATS)) }
    }

    fun offerSeats(seats: Int) = _state.update { it.copy(offeredSeats = seats.coerceIn(1, it.maxOffer)) }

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

    /** Both ends, back from the search. */
    fun routePicked(route: PickedRoute) {
        listOf(LocationField.FROM to route.from, LocationField.TO to route.to).forEach { (field, place) ->
            chooseLocation(field, place.name, place.lat.takeIf { place.hasCoords }, place.lng.takeIf { place.hasCoords })
        }
        _state.update { it.copy(hop = true) }
    }

    fun hopped() = _state.update { it.copy(hop = false) }

    /** Only the next 30 days (today through today + 29) can be searched. */
    fun selectDate(date: LocalDate, today: LocalDate = LocalDate.now()) {
        if (date !in searchWindow(today)) return
        _state.update { it.copy(date = date) }
    }

    fun selectSeats(seats: Int) = _state.update { it.copy(seats = seats.coerceIn(1, MAX_BOOKING_SEATS)) }

    private var nearbyAt: LatLng? = null
    private var nearbyJob: Job? = null

    /** Looks for journeys passing [at]. Asking again for the same spot keeps what is already shown. */
    fun showNearby(at: LatLng) {
        val nearby = _state.value.nearby
        if (at == nearbyAt && nearby.status != NearbyStatus.ERROR) return
        nearbyAt = at
        loadNearby(nearby.radiusKm)
    }

    fun retryNearby() = loadNearby(_state.value.nearby.radiusKm)

    fun lookFurther() {
        val next = NEARBY_RADII_KM.firstOrNull { it > _state.value.nearby.radiusKm } ?: return
        loadNearby(next)
    }

    private fun loadNearby(radiusKm: Int) {
        val at = nearbyAt ?: return
        nearbyJob?.cancel()
        _state.update { it.copy(nearby = NearbyState(NearbyStatus.LOADING, radiusKm)) }
        nearbyJob = viewModelScope.launch {
            val next = try {
                val trips = api.nearbyTrips(at.lat, at.lng, radiusKm).results
                NearbyState(if (trips.isEmpty()) NearbyStatus.NONE else NearbyStatus.FOUND, radiusKm, trips)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                NearbyState(NearbyStatus.ERROR, radiusKm, error = e.userMessage())
            }
            _state.update { it.copy(nearby = next) }
        }
    }

    /** Fills the form with a nearby journey's route and day, ready to search. */
    fun chooseNearby(trip: NearbyTrip): TripSearch {
        chooseLocation(LocationField.FROM, trip.from.label, trip.from.lat, trip.from.lng)
        chooseLocation(LocationField.TO, trip.to.label, trip.to.lat, trip.to.lng)
        parseStopTime(trip.departureAt)?.let { selectDate(it.atZoneSameInstant(ZoneId.systemDefault()).toLocalDate()) }
        return _state.value.searchQuery()
    }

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
        push.forget()
        sessions.current()?.let { current -> runCatching { api.logout(RefreshBody(current.refreshToken)) } }
        cache.clear() // what was kept belongs to the person signing out
        sessions.clear()
    }
}

/** The ID card on a rider's Profile, from their NIN check. */
internal fun riderIdFrom(checks: List<VerificationCheck>): PaperStatus = when (checks.firstOrNull { it.kind == "nin" }?.status) {
    "approved" -> PaperStatus.DONE
    "submitted" -> PaperStatus.CHECKING
    "rejected" -> PaperStatus.FIX
    else -> PaperStatus.ADD
}
