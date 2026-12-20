package ng.transporter.rider

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.model.BookingsResponse
import ng.transporter.model.PassengerBooking
import ng.transporter.model.PlannedDriverCard
import ng.transporter.model.PlannedStop
import ng.transporter.model.SearchResult
import ng.transporter.model.SearchResultsResponse
import ng.transporter.model.User
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testSession
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

    private fun vm() = DashboardViewModel(api, sessions)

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
    fun load_showsThePersonsName_andPicksTheSoonestUpcomingBooking() = runTest(dispatcher) {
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
        assertEquals("soon", s.nextTrip?.id)
        assertEquals("Adebayo O.", s.nextTrip?.driver?.name)
    }

    @Test
    fun load_withNoBookings_leavesTheSearchCardAsTheDefault() = runTest(dispatcher) {
        api.onMe = { User("u1", "t@example.com", null, "Tunde A", "rider") }
        val vm = vm()
        runCurrent()
        val s = vm.state.value
        assertNull(s.nextTrip)
        assertEquals("Current location", s.from)
        assertEquals("", s.to)
        assertEquals("Tomorrow", s.date.label)
        assertEquals("1 seat", seatLabel(s.seats))
        assertFalse(s.canSearch)
        assertFalse(s.canSwap)
        assertNull(s.results)
        assertNull(s.picker)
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
    fun openPicker_setsThePrompt_andPrefillsTheCurrentValue() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        vm.openPicker(LocationField.TO)
        assertEquals(LocationField.TO, vm.state.value.picker?.field)
        assertEquals("Where to?", vm.state.value.picker?.prompt)
        assertEquals("", vm.state.value.picker?.query)

        vm.chooseLocation("Lokoja")
        val chosen = vm.state.value
        assertEquals("Lokoja", chosen.to)
        assertNull(chosen.picker)
        assertTrue(chosen.canSearch)

        vm.openPicker(LocationField.TO)
        assertEquals("Lokoja", vm.state.value.picker?.query)
        vm.dismissPicker()
        assertNull(vm.state.value.picker)
        assertEquals("Lokoja", vm.state.value.to)

        // "Current location" is a placeholder, not something to prefill and edit.
        vm.openPicker(LocationField.FROM)
        assertEquals("Where from?", vm.state.value.picker?.prompt)
        assertEquals("", vm.state.value.picker?.query)
    }

    @Test
    fun chooseLocation_trimsTheLabel_andIgnoresABlankChoice() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        vm.openPicker(LocationField.TO)
        vm.onQueryChange("  Lokoja  ")
        assertEquals("Lokoja", vm.state.value.picker?.freeText)
        vm.chooseLocation("   ")
        assertEquals("", vm.state.value.to)
        assertEquals(LocationField.TO, vm.state.value.picker?.field)
        vm.chooseLocation(vm.state.value.picker!!.freeText)
        assertEquals("Lokoja", vm.state.value.to)
    }

    @Test
    fun cityMatches_suggestsCitiesByNameOrState() {
        assertEquals(nigerianCities.size, cityMatches("").size)
        assertEquals(listOf("Lokoja"), cityMatches("lok").map { it.name })
        assertEquals(listOf("Abuja"), cityMatches("abuj").map { it.name })
        assertEquals(listOf("Lokoja", "Okene"), cityMatches("kogi").map { it.name })
        assertEquals(listOf("Ikeja", "Ikorodu", "Lagos"), cityMatches("lagos").map { it.name })
        assertTrue(cityMatches("kabba").isEmpty())
    }

    @Test
    fun swap_swapsLabelsAndClearsResults() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        vm.openPicker(LocationField.TO)
        vm.chooseLocation("Lokoja")
        vm.swap()
        val s = vm.state.value
        assertEquals("Lokoja", s.from)
        assertEquals("Current location", s.to)
        assertNull(s.results)
    }

    @Test
    fun searchCard_selectDateAndSeats() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        vm.selectDate(0)
        assertEquals("Today", vm.state.value.date.label)
        vm.selectDate(99)
        assertEquals(3, vm.state.value.dateIndex)
        vm.selectSeats(3)
        assertEquals("3 seats", seatLabel(vm.state.value.seats))
        vm.selectSeats(99)
        assertEquals(4, vm.state.value.seats)
    }

    @Test
    fun search_dates_startTodayAndTomorrow() {
        val today = LocalDate.of(2026, 12, 20)
        val dates = searchDates(today)
        assertEquals(listOf("Today", "Tomorrow", "Tue 22 Dec", "Wed 23 Dec"), dates.map { it.label })
        assertEquals(listOf("2026-12-20", "2026-12-21", "2026-12-22", "2026-12-23"), dates.map { it.iso })
    }

    @Test
    fun search_sendsCityNamesAndShowsResults() = runTest(dispatcher) {
        var args: List<Any>? = null
        api.onSearchTrips = { fromCity, toCity, date, seats ->
            args = listOf(fromCity, toCity, date, seats)
            SearchResultsResponse(
                listOf(
                    SearchResult(
                        tripId = "t1",
                        board = stop("Abuja", "2026-12-21T07:30:00+01:00"),
                        alight = stop("Lokoja", "2026-12-21T10:00:00+01:00"),
                        seatsLeft = 2,
                        priceKobo = 750000,
                    ),
                ),
            )
        }
        val vm = vm()
        runCurrent()
        vm.openPicker(LocationField.FROM)
        vm.chooseLocation("Abuja")
        vm.openPicker(LocationField.TO)
        vm.chooseLocation("Lokoja")
        vm.selectSeats(2)
        vm.search()
        runCurrent()
        val s = vm.state.value
        assertEquals(listOf<Any>("Abuja", "Lokoja", LocalDate.now().plusDays(1).toString(), 2), args)
        assertFalse(s.searching)
        assertNotNull(s.results)
        assertEquals("t1", s.results?.first()?.tripId)
        assertNull(s.searchError)
    }

    @Test
    fun search_withCurrentLocationOrigin_opensTheFromPickerInsteadOfCallingTheApi() = runTest(dispatcher) {
        var called = false
        api.onSearchTrips = { _, _, _, _ -> called = true; SearchResultsResponse() }
        val vm = vm()
        runCurrent()
        vm.openPicker(LocationField.TO)
        vm.chooseLocation("Lokoja")
        // From is still "Current location": searching asks for the origin first.
        vm.search()
        runCurrent()
        assertFalse(called)
        assertEquals(LocationField.FROM, vm.state.value.picker?.field)
    }

    @Test
    fun search_withBlankDestination_doesNotCallTheApi() = runTest(dispatcher) {
        var called = false
        api.onSearchTrips = { _, _, _, _ -> called = true; SearchResultsResponse() }
        val vm = vm()
        runCurrent()
        vm.search()
        runCurrent()
        assertFalse(called)
        assertNull(vm.state.value.results)
    }

    @Test
    fun search_failure_showsSearchError_andKeepsResultsEmpty() = runTest(dispatcher) {
        api.onSearchTrips = { _, _, _, _ -> throw IOException("offline") }
        val vm = vm()
        runCurrent()
        vm.openPicker(LocationField.FROM)
        vm.chooseLocation("Abuja")
        vm.openPicker(LocationField.TO)
        vm.chooseLocation("Lokoja")
        vm.search()
        runCurrent()
        val s = vm.state.value
        assertFalse(s.searching)
        assertEquals("No connection. Check your internet and try again.", s.searchError)
        assertNull(s.results)
    }

    @Test
    fun choosingANewLocation_clearsStaleResultsAndErrors() = runTest(dispatcher) {
        api.onSearchTrips = { _, _, _, _ -> throw IOException("offline") }
        val vm = vm()
        runCurrent()
        vm.openPicker(LocationField.FROM)
        vm.chooseLocation("Abuja")
        vm.openPicker(LocationField.TO)
        vm.chooseLocation("Lokoja")
        vm.search()
        runCurrent()
        assertNotNull(vm.state.value.searchError)
        vm.openPicker(LocationField.TO)
        vm.chooseLocation("Okene")
        assertNull(vm.state.value.searchError)
        assertNull(vm.state.value.results)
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
}
