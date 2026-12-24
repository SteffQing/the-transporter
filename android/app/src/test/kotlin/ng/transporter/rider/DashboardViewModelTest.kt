package ng.transporter.rider

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.model.BookingsResponse
import ng.transporter.model.DriverBookingRequest
import ng.transporter.model.DriverBookingRequestsResponse
import ng.transporter.model.DriverPublishedTrip
import ng.transporter.model.DriverTripsResponse
import ng.transporter.model.LatLng
import ng.transporter.model.ServerEvent
import ng.transporter.model.NearbyTrip
import ng.transporter.model.NearbyTripsResponse
import ng.transporter.model.PassengerBooking
import ng.transporter.model.PlannedDriverCard
import ng.transporter.model.PlannedStop
import ng.transporter.model.TripPlace
import ng.transporter.model.User
import ng.transporter.network.Impact
import ng.transporter.network.VerificationStatus
import ng.transporter.onboarding.Routes
import kotlinx.coroutines.CompletableDeferred
import ng.transporter.testing.FakeRealtime
import ng.transporter.testing.MemoryResponseCache
import ng.transporter.testing.testUser
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testCheck
import ng.transporter.testing.testDriverMe
import ng.transporter.testing.testSession
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: FakeTransporterApi
    private lateinit var sessions: InMemorySessionStore

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = FakeTransporterApi()
        sessions = InMemorySessionStore(testSession())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val realtime by lazy { FakeRealtime(sessions) }
    private fun vm() = DashboardViewModel(api, sessions, realtime)

    private fun driverTrip(id: String, at: String, status: String = "published", pending: Int = 0) =
        DriverPublishedTrip(id = id, status = status, departureAt = at, pendingRequests = pending)

    @Test
    fun driver_collectsRequestsFromEveryTrip_andRefreshesWhenOneArrives() = runTest(dispatcher) {
        api.onMe = { User("u1", "d@example.com", null, "Dele Driver", "driver") }
        api.onDriverTrips = {
            DriverTripsResponse(
                listOf(
                    driverTrip("later", "2026-12-26T07:00:00+01:00", pending = 1),
                    driverTrip("soon", "2026-12-24T07:00:00+01:00"),
                    driverTrip("done", "2026-12-20T07:00:00+01:00", status = "completed", pending = 1),
                ),
            )
        }
        val asked = mutableListOf<String>()
        api.onDriverTripBookings = { id ->
            asked += id
            DriverBookingRequestsResponse(listOf(DriverBookingRequest(id = "b-$id", status = if (id == "soon") "confirmed" else "pending")))
        }
        val vm = vm()
        runCurrent()
        val s = vm.state.value
        assertEquals("soon", s.upcomingTrip?.id)
        assertEquals(listOf("soon", "later"), asked)
        assertEquals(listOf("b-later"), s.requests.pending.map { it.id })
        assertEquals(listOf("b-soon"), s.requests.riders.map { it.id })
        // The API sends no "online" flag any more; the seats must still load.
        assertEquals(4, s.vehicleSeats)

        realtime.emit(ServerEvent.PlannedTripChanged("booking.requested", "later"))
        runCurrent()
        assertEquals(4, asked.size)
    }

    @Test
    fun tripUnderWay_comesBeforeSoonerOnes() {
        val s = DashboardState(
            driverTrips = listOf(driverTrip("soon", "2026-12-24"), driverTrip("live", "2026-12-25", status = "in_progress")),
        )
        assertEquals("live", s.upcomingTrip?.id)
    }

    @Test
    fun offerSeats_staysWithinTheCar() = runTest(dispatcher) {
        api.onMe = { User("u1", "d@example.com", null, "Dele Driver", "driver") }
        val vm = vm()
        runCurrent()
        vm.offerSeats(9)
        assertEquals(4, vm.state.value.offer)
        vm.offerSeats(0)
        assertEquals(1, vm.state.value.offer)
    }

    private fun stop(city: String, at: String) = PlannedStop(name = "$city park", city = city, at = at)

    private fun booking(id: String, status: String, at: String, tripStatus: String = "published") = PassengerBooking(
        id = id,
        tripId = "t-$id",
        status = status,
        tripStatus = tripStatus,
        seats = 1,
        board = stop("Abuja", at),
        alight = stop("Lokoja", at),
        driver = PlannedDriverCard(name = "Adebayo O.", initials = "AO", vehicleColor = "Silver", vehicleModel = "Camry"),
    )

    @Test
    fun load_showsThePerson_role_andPicksTheSoonestUpcomingBooking() = runTest(dispatcher) {
        api.onMe = { User("u1", "tunde@example.com", "+2348030000000", "Tunde Adeyemi", "rider") }
        api.onBookings = {
            BookingsResponse(
                listOf(
                    booking("done", "completed", "2026-12-01T07:30:00+01:00", tripStatus = "completed"),
                    booking("later", "confirmed", "2026-12-22T08:00:00+01:00"),
                    booking("soon", "confirmed", "2026-12-21T07:30:00+01:00"),
                    booking("pending", "pending", "2026-12-23T09:00:00+01:00"),
                    booking("cancelledTrip", "confirmed", "2026-12-20T06:00:00+01:00", tripStatus = "cancelled"),
                ),
            )
        }
        val vm = vm()
        runCurrent()
        val s = vm.state.value
        assertFalse(s.loading)
        assertNull(s.error)
        assertEquals("Tunde Adeyemi", s.userName)
        assertEquals("tunde@example.com", s.userEmail)
        assertEquals("+2348030000000", s.userPhone)
        assertEquals("rider", s.role)
        assertFalse(s.isDriver)
        assertEquals("soon", s.nextTrip?.id)
        assertEquals("Adebayo O.", s.nextTrip?.driver?.name)
    }

    @Test
    fun load_withNoBookings_leavesTheSearchCardEmpty() = runTest(dispatcher) {
        api.onMe = { User("u1", "t@example.com", null, "Tunde A", "rider") }
        val vm = vm()
        runCurrent()
        val s = vm.state.value
        assertNull(s.nextTrip)
        assertEquals("", s.from)
        assertEquals("", s.to)
        assertEquals(LocalDate.now().plusDays(1), s.date)
        assertEquals(1, s.seats)
        assertFalse(s.canSearch)
        assertFalse(s.canSwap)
    }

    @Test
    fun load_driverRole_marksThePersonAsDriver() = runTest(dispatcher) {
        api.onMe = { User("u1", "d@example.com", null, "Dele Driver", "driver") }
        val vm = vm()
        runCurrent()
        assertTrue(vm.state.value.isDriver)
    }

    @Test
    fun aRiderRole_isNotADriver_whateverElseTheServerSays() = runTest(dispatcher) {
        api.onMe = { User("u1", "t@example.com", null, "Tunde A", "rider") }
        val vm = vm()
        runCurrent()
        assertFalse(vm.state.value.isDriver)
        assertNull(vm.state.value.driverStatus)
        assertEquals("", vm.state.value.vehicleLine)
    }

    @Test
    fun aDriver_showsTheStatusFromMe_andTheVehicleFromTheDriverProfile() = runTest(dispatcher) {
        api.onMe = { User("u1", "d@example.com", null, "Dele Driver", "driver", driverStatus = "pending") }
        api.onDriverMe = { testDriverMe(status = "approved") }
        val vm = vm()
        runCurrent()
        assertEquals("pending", vm.state.value.driverStatus)
        assertEquals("Toyota Corolla, ABC123, 4 seats", vm.state.value.vehicleLine)
    }

    @Test
    fun aDriver_withoutAStatusInMe_usesTheDriverProfilesStatus() = runTest(dispatcher) {
        api.onMe = { User("u1", "d@example.com", null, "Dele Driver", "driver") }
        api.onDriverMe = { testDriverMe(status = "suspended") }
        val vm = vm()
        runCurrent()
        assertEquals("suspended", vm.state.value.driverStatus)
    }

    @Test
    fun aVerifiedRider_goesStraightToTheirCar_whenBecomingADriver() = runTest(dispatcher) {
        api.onMe = { User("u1", "t@example.com", null, "Tunde A", "rider") }
        api.onVerification = { VerificationStatus(listOf(testCheck(kind = "nin", status = "approved"))) }
        val vm = vm()
        runCurrent()
        assertEquals(PaperStatus.DONE, vm.state.value.idStatus)
        assertEquals(Routes.DRIVER_SETUP_CAR, Routes.becomeDriver(vm.state.value.idStatus == PaperStatus.DONE))
        assertEquals(Routes.DRIVER_SETUP_ID, Routes.becomeDriver(idVerified = false))
    }

    @Test
    fun theCo2Saved_comesFromTheServer_andRefreshesWhenATripChanges() = runTest(dispatcher) {
        api.onMe = { User("u1", "t@example.com", null, "Tunde A", "rider") }
        var grams = 0L
        api.onImpact = { Impact(sharedRides = if (grams > 0) 1 else 0, co2SavedGrams = grams) }
        val vm = vm()
        runCurrent()
        assertEquals(0L, vm.state.value.impact?.co2SavedGrams)
        grams = 1_650
        realtime.emit(ServerEvent.NotificationArrived)
        runCurrent()
        assertEquals(1_650L, vm.state.value.impact?.co2SavedGrams)
        grams = 3_300
        vm.refreshImpact()
        runCurrent()
        assertEquals(3_300L, vm.state.value.impact?.co2SavedGrams)
        // A failure keeps the last number.
        api.onImpact = { throw IOException("offline") }
        vm.refreshImpact()
        runCurrent()
        assertEquals(3_300L, vm.state.value.impact?.co2SavedGrams)
    }

    @Test
    fun load_failure_showsTheMessage_andStopsLoading() = runTest(dispatcher) {
        api.onMe = { throw IOException("offline") }
        val vm = vm()
        runCurrent()
        val s = vm.state.value
        assertFalse(s.loading)
        assertEquals("No connection. Check your internet and try again.", s.error)
    }

    @Test
    fun chooseLocation_trimsAndEnablesSearchOnlyWhenBothFieldsAreSet() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        vm.chooseLocation(LocationField.FROM, "  Abuja  ")
        assertEquals("Abuja", vm.state.value.from)
        assertFalse(vm.state.value.canSearch)
        vm.chooseLocation(LocationField.TO, "Lokoja")
        assertEquals("Lokoja", vm.state.value.to)
        assertTrue(vm.state.value.canSearch)
        vm.chooseLocation(LocationField.TO, "   ")
        assertEquals("Lokoja", vm.state.value.to)
    }

    @Test
    fun selectDate_onlyAllowsTodayThrough29DaysAhead() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        val today = LocalDate.now()
        vm.selectDate(today.minusDays(1), today)
        assertEquals(today.plusDays(1), vm.state.value.date)
        vm.selectDate(today.plusDays(30), today)
        assertEquals(today.plusDays(1), vm.state.value.date)
        vm.selectDate(today, today)
        assertEquals(today, vm.state.value.date)
        vm.selectDate(today.plusDays(29), today)
        assertEquals(today.plusDays(29), vm.state.value.date)
    }

    @Test
    fun dateLabel_saysTodayTomorrowOrWeekday() {
        val today = LocalDate.of(2026, 12, 20)
        assertEquals("Today", dateLabel(today, today))
        assertEquals("Tomorrow", dateLabel(today.plusDays(1), today))
        assertEquals("Tue 22 Dec", dateLabel(today.plusDays(2), today))
        assertEquals(30L, SEARCH_WINDOW_DAYS)
        assertEquals(today.plusDays(29), searchWindow(today).endInclusive)
    }

    @Test
    fun selectSeats_stopsAtTheLargestVehicle() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        vm.selectSeats(3)
        assertEquals(3, vm.state.value.seats)
        vm.selectSeats(0)
        assertEquals(1, vm.state.value.seats)
        vm.selectSeats(61)
        assertEquals(60, MAX_BOOKING_SEATS)
        assertEquals(MAX_BOOKING_SEATS, vm.state.value.seats)
        assertEquals("4 seats", seatLabel(4))
    }

    @Test
    fun swap_swapsLabelsAndCoordinates() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        vm.swap()
        assertEquals("", vm.state.value.from)
        vm.chooseLocation(LocationField.FROM, "Abuja", 9.06, 7.49)
        vm.chooseLocation(LocationField.TO, "Lokoja", 7.8, 6.74)
        assertEquals(9.06, vm.state.value.fromLat)
        assertEquals(6.74, vm.state.value.toLng)
        vm.swap()
        val s = vm.state.value
        assertEquals("Lokoja", s.from)
        assertEquals("Abuja", s.to)
        assertEquals(7.8, s.fromLat)
        assertEquals(6.74, s.fromLng)
        assertEquals(9.06, s.toLat)
        assertEquals(7.49, s.toLng)
    }

    @Test
    fun searchQuery_carriesThePickedCoordinates() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        vm.chooseLocation(LocationField.FROM, "  Zariagi  ", 7.8123, 6.6393)
        vm.chooseLocation(LocationField.TO, "Minna", 9.6139, 6.5569)
        val q = vm.state.value.searchQuery()
        assertEquals("Zariagi", q.from)
        assertEquals("Minna", q.to)
        assertEquals(7.8123, q.fromLat)
        assertEquals(6.6393, q.fromLng)
        assertEquals(9.6139, q.toLat)
        assertEquals(6.5569, q.toLng)
    }

    private fun nearby(id: String = "n1") = NearbyTrip(
        tripId = id,
        from = TripPlace(city = "Kaduna", lat = 10.5, lng = 7.4),
        to = TripPlace(city = "Lagos", lat = 6.5, lng = 3.4),
        departureAt = LocalDate.now().plusDays(3).toString() + "T09:00:00+01:00",
    )

    @Test
    fun nearby_loadsOnceForAPlace_andShowsWhatPasses() = runTest(dispatcher) {
        val asked = mutableListOf<Triple<Double, Double, Int>>()
        api.onNearbyTrips = { lat, lng, radius -> asked += Triple(lat, lng, radius); NearbyTripsResponse(listOf(nearby())) }
        val vm = vm()
        runCurrent()
        assertEquals(NearbyStatus.IDLE, vm.state.value.nearby.status)
        vm.showNearby(LatLng(7.8, 6.7))
        assertEquals(NearbyStatus.LOADING, vm.state.value.nearby.status)
        runCurrent()
        vm.showNearby(LatLng(7.8, 6.7))
        runCurrent()
        assertEquals(listOf(Triple(7.8, 6.7, 25)), asked)
        assertEquals(NearbyStatus.FOUND, vm.state.value.nearby.status)
        assertEquals("n1", vm.state.value.nearby.trips.single().tripId)
    }

    @Test
    fun nearby_whenNothingPasses_looksFurtherUntilTheWidestArea() = runTest(dispatcher) {
        val radii = mutableListOf<Int>()
        api.onNearbyTrips = { _, _, radius -> radii += radius; NearbyTripsResponse() }
        val vm = vm()
        runCurrent()
        vm.showNearby(LatLng(7.8, 6.7))
        runCurrent()
        assertEquals(NearbyStatus.NONE, vm.state.value.nearby.status)
        while (vm.state.value.nearby.canLookFurther) {
            vm.lookFurther()
            runCurrent()
        }
        vm.lookFurther()
        runCurrent()
        assertEquals(NEARBY_RADII_KM, radii)
    }

    @Test
    fun nearby_failure_showsTheMessage_andRetryAsksAgain() = runTest(dispatcher) {
        var fail = true
        api.onNearbyTrips = { _, _, _ -> if (fail) throw IOException("offline") else NearbyTripsResponse(listOf(nearby())) }
        val vm = vm()
        runCurrent()
        vm.showNearby(LatLng(7.8, 6.7))
        runCurrent()
        assertEquals(NearbyStatus.ERROR, vm.state.value.nearby.status)
        assertEquals("No connection. Check your internet and try again.", vm.state.value.nearby.error)
        fail = false
        vm.retryNearby()
        runCurrent()
        assertEquals(NearbyStatus.FOUND, vm.state.value.nearby.status)
    }

    @Test
    fun chooseNearby_fillsTheFormWithTheRouteAndDay() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        val search = vm.chooseNearby(nearby())
        assertEquals("Kaduna", search.from)
        assertEquals("Lagos", search.to)
        assertEquals(6.5, search.toLat)
        assertEquals(LocalDate.now().plusDays(3).toString(), search.date)
        assertEquals("Kaduna", vm.state.value.from)
    }

    @Test
    fun signOut_logsOutAndClearsTheSession() = runTest(dispatcher) {
        var loggedOut = false
        api.onLogout = { loggedOut = true }
        val vm = vm()
        runCurrent()
        vm.signOut()
        runCurrent()
        assertTrue(loggedOut)
        assertNull(sessions.current())
    }

    @Test
    fun papers_followTheServer_andAreLookedAtAgainOnReturn() = runTest(dispatcher) {
        api.onMe = { ng.transporter.testing.testUser(role = "driver") }
        api.onDriverMe = { ng.transporter.testing.testDriverMe(verified = false) }
        var status = "submitted"
        api.onVerification = { ng.transporter.network.VerificationStatus(listOf(ng.transporter.testing.testCheck("nin", status))) }
        val vm = vm()
        runCurrent()
        fun id() = vm.state.value.papers!!.first { it.kind == Paper.Kind.ID }.status
        assertEquals(PaperStatus.CHECKING, id())
        assertTrue(vm.state.value.papersMissing)
        status = "approved"
        vm.refreshPapers()
        runCurrent()
        assertEquals(PaperStatus.DONE, id())
        assertEquals(PaperStatus.ADD, vm.state.value.papers!!.first { it.kind == Paper.Kind.LICENCE }.status)
    }

    // Saved answers: the dashboard draws last time's data at once, then refreshes.

    private suspend fun MemoryResponseCache.remember(me: User, bookings: BookingsResponse = BookingsResponse()) {
        put(Saved.ME, User.serializer(), me)
        put(Saved.BOOKINGS, BookingsResponse.serializer(), bookings)
    }

    @Test
    fun savedAnswers_areShownAtOnce_thenTheServersReplaceThem() = runTest(dispatcher) {
        val cache = MemoryResponseCache()
        cache.remember(User("u1", "ada@example.com", null, "Ada Old", "rider"))
        cache.put(Saved.IMPACT, Impact.serializer(), Impact(sharedRides = 2, co2SavedGrams = 900))
        val answer = CompletableDeferred<User>()
        api.onMe = { answer.await() }

        val vm = DashboardViewModel(api, sessions, realtime, cache)
        runCurrent()
        // No skeleton: last time's name is up while the server thinks.
        assertFalse(vm.state.value.loading)
        assertEquals("Ada Old", vm.state.value.userName)
        assertEquals(900L, vm.state.value.impact?.co2SavedGrams)

        answer.complete(User("u1", "ada@example.com", null, "Ada New", "rider"))
        runCurrent()
        assertEquals("Ada New", vm.state.value.userName)
        // And the new answer is kept for next time.
        assertEquals("Ada New", cache.get(Saved.ME, User.serializer())?.fullName)
    }

    @Test
    fun withNothingSaved_theSkeletonShowsUntilTheServerAnswers() = runTest(dispatcher) {
        val answer = CompletableDeferred<User>()
        api.onMe = { answer.await() }
        val vm = DashboardViewModel(api, sessions, realtime, MemoryResponseCache())
        runCurrent()
        assertTrue(vm.state.value.loading)
        answer.complete(testUser())
        runCurrent()
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun aFailedRefresh_keepsTheSavedAnswers_withTheErrorAboveThem() = runTest(dispatcher) {
        val cache = MemoryResponseCache()
        cache.remember(User("u1", "ada@example.com", null, "Ada Saved", "rider"))
        api.onMe = { throw java.io.IOException("offline") }
        val vm = DashboardViewModel(api, sessions, realtime, cache)
        runCurrent()
        assertEquals("Ada Saved", vm.state.value.userName)
        assertFalse(vm.state.value.loading)
        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
    }

    @Test
    fun aDriversSavedTripsAndRequests_showWithoutTheirSkeleton() = runTest(dispatcher) {
        val cache = MemoryResponseCache()
        cache.remember(User("u1", "d@example.com", null, "Dele Driver", "driver"))
        api.onMe = { User("u1", "d@example.com", null, "Dele Driver", "driver") }
        cache.put(Saved.REQUESTS, SavedRequests.serializer(), SavedRequests(trips = listOf(driverTrip("soon", "2026-12-26T07:00:00+01:00"))))
        val trips = CompletableDeferred<DriverTripsResponse>()
        api.onDriverTrips = { trips.await() }
        val vm = DashboardViewModel(api, sessions, realtime, cache)
        runCurrent()
        assertFalse(vm.state.value.requests.loading)
        assertEquals(listOf("soon"), vm.state.value.driverTrips.map { it.id })
        trips.complete(DriverTripsResponse(emptyList()))
        runCurrent()
        assertEquals(emptyList<String>(), vm.state.value.driverTrips.map { it.id })
    }

    @Test
    fun signingOut_forgetsTheSavedAnswers() = runTest(dispatcher) {
        val cache = MemoryResponseCache()
        val vm = DashboardViewModel(api, sessions, realtime, cache)
        runCurrent()
        assertTrue(cache.saved.isNotEmpty())
        vm.signOut()
        runCurrent()
        assertEquals(1, cache.clears)
        assertTrue(cache.saved.isEmpty())
    }
}
