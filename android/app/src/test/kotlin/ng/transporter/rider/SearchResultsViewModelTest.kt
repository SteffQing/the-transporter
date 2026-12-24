package ng.transporter.rider

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.model.PlannedStop
import ng.transporter.model.RouteResponse
import ng.transporter.model.SearchResult
import ng.transporter.model.SearchResultsResponse
import ng.transporter.testing.FakeTransporterApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class SearchResultsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: FakeTransporterApi

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = FakeTransporterApi()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun vm() = SearchResultsViewModel(
        SavedStateHandle(mapOf("from" to "Abuja", "to" to "Lokoja", "date" to "2026-12-21", "seats" to 2)),
        api,
    )

    private fun result() = SearchResult(
        tripId = "t1",
        approval = "auto",
        board = PlannedStop(name = "Jabi Park", city = "Abuja", at = "2026-12-21T07:30:00+01:00"),
        alight = PlannedStop(name = "Lokoja Main Market", city = "Lokoja", at = "2026-12-21T10:10:00+01:00"),
        seatsLeft = 2,
        priceKobo = 750000,
    )

    @Test
    fun load_queriesTripsWithTheRouteAndPickedCoordinates_andShowsResults() = runTest(dispatcher) {
        var args: List<Any?>? = null
        api.onSearchTrips = { from, to, date, seats, fromLat, fromLng, toLat, toLng, radius ->
            args = listOf(from, to, date, seats, fromLat, fromLng, toLat, toLng, radius)
            SearchResultsResponse(listOf(result()))
        }
        val vm = SearchResultsViewModel(
            SavedStateHandle(
                mapOf(
                    "from" to "Zariagi", "to" to "Minna", "date" to "2026-12-21", "seats" to 2,
                    "fromLat" to "7.8123", "fromLng" to "6.6393", "toLat" to "9.6139", "toLng" to "6.5569",
                ),
            ),
            api,
        )
        assertTrue(vm.state.value.loading)
        runCurrent()
        val s = vm.state.value
        assertEquals(
            listOf<Any?>("Zariagi", "Minna", "2026-12-21", 2, 7.8123, 6.6393, 9.6139, 6.5569, 25),
            args,
        )
        assertEquals("Zariagi to Minna", s.routeTitle)
        assertFalse(s.loading)
        assertNull(s.error)
        assertEquals(listOf("t1"), s.results.map { it.tripId })
        assertTrue(s.results.first().instantApproval)
    }

    @Test
    fun load_withoutCoordinates_sendsNoCoordinates() = runTest(dispatcher) {
        var args: List<Any?>? = null
        api.onSearchTrips = { from, to, date, seats, fromLat, fromLng, toLat, toLng, radius ->
            args = listOf(from, to, date, seats, fromLat, fromLng, toLat, toLng, radius)
            SearchResultsResponse()
        }
        val vm = vm()
        runCurrent()
        assertEquals(listOf<Any?>("Abuja", "Lokoja", "2026-12-21", 2, null, null, null, null, 25), args)
    }

    @Test
    fun selectingRideLoadsItsRouteAndMeetingPointsBeforeAnyDriverAcceptance() = runTest(dispatcher) {
        var routeArgs: List<Double>? = null
        api.onRoute = { fromLat, fromLng, toLat, toLng ->
            routeArgs = listOf(fromLat, fromLng, toLat, toLng)
            RouteResponse(distanceM = 12000)
        }
        val vm = vm()
        runCurrent()
        val original = result()
        val selected = original.copy(
            board = original.board.copy(lat = 7.8, lng = 6.7),
            alight = original.alight.copy(lat = 9.6, lng = 6.5),
        )
        vm.selectTrip(selected)
        runCurrent()
        assertEquals(listOf(7.8, 6.7, 9.6, 6.5), routeArgs)
        assertEquals("t1", vm.state.value.selectedTrip?.tripId)
        assertEquals(12000, vm.state.value.selectedRoute?.distanceM)
        assertFalse(vm.state.value.routeLoading)
    }

    @Test
    fun changingPickupSearchRadiusRepeatsSearchWithNewRadius() = runTest(dispatcher) {
        val radii = mutableListOf<Int>()
        api.onSearchTrips = { _, _, _, _, _, _, _, _, radius ->
            radii += radius
            SearchResultsResponse()
        }
        val vm = vm()
        runCurrent()
        vm.setSearchRadius(15)
        runCurrent()
        assertEquals(listOf(10, 15), radii)
        assertEquals(15, vm.state.value.searchRadiusKm)
    }

    @Test
    fun load_failure_showsTheMessage() = runTest(dispatcher) {
        api.onSearchTrips = { _, _, _, _, _, _, _, _, _ -> throw IOException("offline") }
        val vm = vm()
        runCurrent()
        val s = vm.state.value
        assertFalse(s.loading)
        assertTrue(s.results.isEmpty())
        assertEquals("No connection. Check your internet and try again.", s.error)
    }

    @Test
    fun retry_loadsAgainAfterAFailure() = runTest(dispatcher) {
        var fail = true
        api.onSearchTrips = { _, _, _, _, _, _, _, _, _ ->
            if (fail) throw IOException("offline") else SearchResultsResponse(listOf(result()))
        }
        val vm = vm()
        runCurrent()
        fail = false
        vm.load()
        runCurrent()
        val s = vm.state.value
        assertNull(s.error)
        assertEquals(1, s.results.size)
    }

    @Test
    fun results_openWithTheFirstRideChosen_andSortingChoosesTheNewFirst() = runTest(dispatcher) {
        val early = result().copy(tripId = "early", priceKobo = 900000)
        val cheap = result().copy(tripId = "cheap", priceKobo = 500000, board = early.board.copy(at = "2026-12-21T09:30:00+01:00"))
        api.onSearchTrips = { _, _, _, _, _, _, _, _, _ -> SearchResultsResponse(listOf(cheap, early)) }
        val vm = vm()
        runCurrent()
        assertEquals("early", vm.state.value.selectedTrip?.tripId)
        // Without a picked start there is nothing to be close to.
        assertEquals(listOf(RideSort.EARLIEST, RideSort.CHEAPEST), vm.state.value.sorts)
        vm.sortBy(RideSort.CHEAPEST)
        runCurrent()
        assertEquals(listOf("cheap", "early"), vm.state.value.rides.map { it.tripId })
        assertEquals("cheap", vm.state.value.selectedTrip?.tripId)
    }

    @Test
    fun closest_sortsByDistanceToThePickup() {
        val near = result().copy(tripId = "near", board = PlannedStop(lat = 7.81, lng = 6.7))
        val far = result().copy(tripId = "far", board = PlannedStop(lat = 8.5, lng = 6.7))
        val unknown = result().copy(tripId = "unknown")
        val s = SearchResultsState(fromLat = 7.8, fromLng = 6.7, results = listOf(unknown, far, near), sort = RideSort.CLOSEST)
        assertEquals(listOf("near", "far", "unknown"), s.rides.map { it.tripId })
        assertEquals(1112, s.pickupDistanceM(near))
        assertNull(s.pickupDistanceM(unknown))
    }

    @Test
    fun tryNextDay_searchesTheDayAfter_andStopsAtTheEndOfTheWindow() = runTest(dispatcher) {
        val today = java.time.LocalDate.now()
        val days = mutableListOf<String>()
        api.onSearchTrips = { _, _, date, _, _, _, _, _, _ -> days += date; SearchResultsResponse() }
        val vm = SearchResultsViewModel(
            SavedStateHandle(mapOf("from" to "Abuja", "to" to "Lokoja", "date" to today.plusDays(28).toString(), "seats" to 2)),
            api,
        )
        runCurrent()
        vm.tryNextDay()
        runCurrent()
        assertNull(vm.state.value.nextDay())
        vm.tryNextDay()
        runCurrent()
        assertEquals(listOf(today.plusDays(28).toString(), today.plusDays(29).toString()), days)
    }
}
