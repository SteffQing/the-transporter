package ng.transporter.rider

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.model.BookingsResponse
import ng.transporter.model.LatLng
import ng.transporter.model.PassengerBooking
import ng.transporter.model.PlaceResult
import ng.transporter.model.PlaceSearchResponse
import ng.transporter.model.PlannedStop
import ng.transporter.model.ReversePlaceResponse
import ng.transporter.model.RouteResponse
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemoryCurrentPlaceCache
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class LocationSearchViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val api = FakeTransporterApi()
    private val cache = InMemoryCurrentPlaceCache()
    private val abuja = PlaceResult("Abuja", state = "FCT", kind = "City", lat = 9.06, lng = 7.49)
    private val lokoja = PlaceResult("Lokoja", state = "Kogi", kind = "City", lat = 7.8, lng = 6.74)

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun vm(vararg args: Pair<String, String>) =
        LocationSearchViewModel(SavedStateHandle(mapOf("field" to "TO", *args)), api, cache).apply { debounceMs = 0 }

    private val fromAbuja = arrayOf("from" to "Abuja", "fromLat" to "9.06", "fromLng" to "7.49")
    private val toLokoja = arrayOf("to" to "Lokoja", "toLat" to "7.8", "toLng" to "6.74")

    @Test
    fun opensOnTheMap_onlyWhenAskingForAnEmptyDestination() {
        assertEquals(SearchStep.START, vm(*fromAbuja).state.value.step)
        assertEquals(SearchStep.TYPE, vm(*fromAbuja, *toLokoja).state.value.step)
        assertEquals(SearchStep.TYPE, vm("field" to "FROM").state.value.step)
    }

    @Test
    fun placesWithoutAPosition_arePickedAgain() {
        val s = vm("from" to "Abuja").state.value
        assertNull(s.from)
    }

    @Test
    fun choosingTheDestination_drawsTheRoad_andNothingLeavesUntilFinish() = runTest(dispatcher) {
        var asked: List<Double>? = null
        api.onRoute = { a, b, c, d -> asked = listOf(a, b, c, d); RouteResponse(id = "r", distanceM = 198_000, durationS = 9_000) }
        val vm = vm(*fromAbuja)
        vm.choose(lokoja)
        assertTrue(vm.state.value.routeLoading)
        runCurrent()

        val s = vm.state.value
        assertEquals(SearchStep.ROUTE, s.step)
        assertEquals(listOf(9.06, 7.49, 7.8, 6.74), asked)
        assertEquals("r", s.route?.id)
        assertNull(vm.done.value)

        vm.finish()
        assertEquals("Abuja" to "Lokoja", vm.done.value?.let { it.from.name to it.to.name })
    }

    @Test
    fun aRoadThatCannotBeFound_doesNotStopThem() = runTest(dispatcher) {
        api.onRoute = { _, _, _, _ -> throw IOException("offline") }
        val vm = vm(*fromAbuja)
        vm.choose(lokoja)
        runCurrent()
        assertFalse(vm.state.value.routeLoading)
        vm.finish()
        assertEquals("Lokoja", vm.done.value?.to?.name)
    }

    @Test
    fun choosingOneEnd_asksForTheOther() = runTest(dispatcher) {
        val vm = vm()
        vm.choose(lokoja)
        assertEquals(SearchStep.TYPE, vm.state.value.step)
        assertEquals(LocationField.FROM, vm.state.value.field)
        vm.finish()
        assertNull(vm.done.value)
    }

    @Test
    fun theSamePlaceTwice_isRefusedInPlainWords() = runTest(dispatcher) {
        val vm = vm(*fromAbuja)
        vm.choose(PlaceResult("Abuja City Gate", lat = 9.0601, lng = 7.4901))
        assertEquals("Pick two different places.", vm.state.value.notice)
        assertNull(vm.state.value.to)
        vm.onQueryChange("Lo")
        assertNull(vm.state.value.notice)
    }

    @Test
    fun typing_waitsForAPause_thenSearchesNearThePerson() = runTest(dispatcher) {
        val asked = mutableListOf<Triple<String, Double?, Double?>>()
        api.onSearchPlaces = { q, lat, lng -> asked += Triple(q, lat, lng); PlaceSearchResponse(listOf(lokoja)) }
        val vm = vm(*fromAbuja).apply { debounceMs = 300 }
        vm.setUserLocation(LatLng(9.0, 7.4))
        vm.edit(LocationField.TO)
        vm.onQueryChange("L")
        assertFalse(vm.state.value.loading)
        vm.onQueryChange("Lo")
        advanceTimeBy(200)
        vm.onQueryChange(" Lok ")
        assertTrue(vm.state.value.loading)
        advanceTimeBy(301)
        runCurrent()
        assertEquals(listOf(Triple("Lok", 9.0 as Double?, 7.4 as Double?)), asked)
        assertEquals(listOf(lokoja), vm.state.value.shown)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun aSlowOldAnswer_neverReplacesANewerOne() = runTest(dispatcher) {
        val slow = CompletableDeferred<Unit>()
        api.onSearchPlaces = { q, _, _ -> if (q == "Lo") slow.await(); PlaceSearchResponse(listOf(PlaceResult(q, lat = 1.0, lng = 1.0))) }
        val vm = vm(*fromAbuja)
        vm.onQueryChange("Lo")
        runCurrent()
        vm.onQueryChange("Lok")
        runCurrent()
        slow.complete(Unit)
        runCurrent()
        assertEquals("Lok", vm.state.value.results.single().name)
    }

    @Test
    fun searchFailure_canBeRetried_andTheKeyboardTakesTheFirstMatch() = runTest(dispatcher) {
        var fail = true
        api.onSearchPlaces = { _, _, _ -> if (fail) throw IOException("offline") else PlaceSearchResponse(listOf(lokoja, abuja)) }
        val vm = vm(*fromAbuja)
        vm.edit(LocationField.TO)
        vm.onQueryChange("Lok")
        runCurrent()
        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        fail = false
        vm.retry()
        runCurrent()
        assertNull(vm.state.value.error)
        vm.chooseFirst()
        assertEquals("Lokoja", vm.state.value.to?.name)
    }

    @Test
    fun recentPlaces_comeFromEarlierTrips_withoutTheOtherEnd() = runTest(dispatcher) {
        fun stop(name: String, lat: Double, at: String = "") = PlannedStop(name = name, city = name, lat = lat, lng = 7.0, at = at)
        api.onBookings = {
            BookingsResponse(
                listOf(
                    PassengerBooking(id = "old", status = "completed", board = stop("Abuja", 9.0, "2026-10-01"), alight = stop("Kaduna", 10.5)),
                    PassengerBooking(id = "new", status = "completed", board = stop("Lokoja", 7.8, "2026-12-01"), alight = stop("Abuja", 9.0)),
                ),
            )
        }
        val vm = vm("from" to "Abuja", "fromLat" to "9.0", "fromLng" to "7.0")
        runCurrent()
        assertEquals(listOf("Abuja", "Lokoja", "Kaduna"), vm.state.value.recent.map { it.name })
        assertEquals(listOf("Lokoja", "Kaduna"), vm.state.value.shown.map { it.name })
    }

    @Test
    fun whereTheyAre_fillsAnEmptyFrom_andIsRemembered() = runTest(dispatcher) {
        api.onReversePlace = { _, _ -> ReversePlaceResponse(PlaceResult("Zariagi", state = "Kogi")) }
        val vm = vm()
        vm.setUserLocation(LatLng(7.81, 6.63))
        runCurrent()
        assertEquals("Zariagi", vm.state.value.from?.name)
        assertEquals(7.81, vm.state.value.from!!.lat, 0.0)
        assertEquals("Zariagi", cache.saved?.name)
    }

    @Test
    fun whereTheyAre_neverReplacesAChosenFrom() = runTest(dispatcher) {
        api.onReversePlace = { _, _ -> ReversePlaceResponse(PlaceResult("Zariagi")) }
        val vm = vm(*fromAbuja)
        vm.setUserLocation(LatLng(7.81, 6.63))
        runCurrent()
        assertEquals("Abuja", vm.state.value.from?.name)
    }

    @Test
    fun currentLocation_isLookedUpAgain_whenOnlyAnOldOneIsKnown() = runTest(dispatcher) {
        cache.saved = PlaceResult("Lagos", lat = 6.5, lng = 3.3)
        var calls = 0
        api.onReversePlace = { _, _ -> if (++calls == 1) throw IOException("offline") else ReversePlaceResponse(PlaceResult("Zariagi")) }
        val vm = vm("field" to "FROM")
        vm.setUserLocation(LatLng(7.81, 6.63))
        runCurrent()
        vm.chooseCurrentLocation()
        runCurrent()
        assertEquals("Zariagi", vm.state.value.from?.name)
    }

    @Test
    fun currentLocation_thatCannotBeNamed_saysSo() = runTest(dispatcher) {
        val vm = vm("field" to "FROM")
        vm.setUserLocation(LatLng(7.81, 6.63))
        runCurrent()
        vm.chooseCurrentLocation()
        runCurrent()
        assertEquals("We couldn't find your location. Type a place instead.", vm.state.value.notice)
        assertNull(vm.state.value.from)
    }

    @Test
    fun thePin_startsAtThePlaceAlreadyThere_andNamesWhereTheMapStops() = runTest(dispatcher) {
        api.onReversePlace = { lat, _ -> ReversePlaceResponse(if (lat == 8.0) PlaceResult("Abaji", kind = "Town") else PlaceResult("Lokoja")) }
        val vm = vm(*fromAbuja, *toLokoja)
        vm.mapSettled(LatLng(1.0, 1.0)) // not choosing yet
        assertNull(vm.state.value.spot)
        vm.openPin()
        assertEquals(LatLng(7.8, 6.74), vm.state.value.pinStart)
        runCurrent()
        assertEquals("Lokoja", vm.state.value.spot?.name)

        vm.mapSettled(LatLng(8.0, 6.9))
        assertNull(vm.state.value.spot)
        runCurrent()
        vm.useSpot()
        assertEquals("Abaji", vm.state.value.to?.name)
        assertEquals(8.0, vm.state.value.to!!.lat, 0.0)
    }

    @Test
    fun aSpotWithoutAName_canStillBeUsed_butAFailedLookupIsRetried() = runTest(dispatcher) {
        var fail = true
        api.onReversePlace = { _, _ -> if (fail) throw IOException("offline") else ReversePlaceResponse(null) }
        val vm = vm(*fromAbuja)
        vm.openPin()
        runCurrent()
        assertEquals("No connection. Check your internet and try again.", vm.state.value.spotError)
        vm.useSpot()
        assertNull(vm.state.value.to)
        fail = false
        vm.retrySpot()
        runCurrent()
        assertEquals("Pinned spot", vm.state.value.spot?.name)
    }

    @Test
    fun back_goesPinToTyping_andChangeToTheRoad_thenHome() = runTest(dispatcher) {
        val vm = vm(*fromAbuja)
        vm.openPin()
        assertTrue(vm.back())
        assertEquals(SearchStep.TYPE, vm.state.value.step)
        vm.choose(lokoja)
        runCurrent()
        vm.edit(LocationField.FROM)
        assertEquals("Abuja", vm.state.value.from?.name)
        assertTrue(vm.back())
        assertEquals(SearchStep.ROUTE, vm.state.value.step)
        assertFalse(vm.back())
        assertNull(vm.done.value)
    }
}
