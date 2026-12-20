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
import ng.transporter.model.PlannedDriverCard
import ng.transporter.model.PlannedStop
import ng.transporter.model.ReversePlaceResponse
import ng.transporter.model.RoutePoint
import ng.transporter.model.RouteResponse
import ng.transporter.model.RouteStand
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

    private fun vm(
        field: LocationField = LocationField.FROM,
        origin: String = "",
        debounceMs: Long = 300,
        cache: CurrentPlaceCache = InMemoryCurrentPlaceCache(),
    ): LocationSearchViewModel {
        val args = mutableMapOf<String, Any?>("field" to field.name)
        if (origin.isNotEmpty()) args["origin"] = origin
        return LocationSearchViewModel(SavedStateHandle(args), api, cache).apply { this.debounceMs = debounceMs }
    }

    private fun place(name: String, state: String = "Kogi", lat: Double = 7.8, lng: Double = 6.7) =
        PlaceResult(name = name, state = state, lat = lat, lng = lng)

    private fun sampleRoute() = RouteResponse(
        distanceM = 322100,
        durationS = 287 * 60,
        geometry = listOf(RoutePoint(7.82, 6.74), RoutePoint(9.06, 7.49)),
        from = RouteStand(7.82, 6.74, "Primary road", "F119", 40),
        to = RouteStand(9.06, 7.49, "Primary road", "F126", 700),
    )

    private fun booking(id: String, stopName: String, area: String = "", city: String = "Lokoja", lat: Double = 7.8, lng: Double = 6.7) =
        PassengerBooking(
            id = id,
            tripId = "t-$id",
            status = "completed",
            tripStatus = "completed",
            board = PlannedStop(name = stopName, area = area, city = city, lat = lat, lng = lng, at = "2026-12-01T07:30:00+01:00"),
            alight = PlannedStop(name = "End", city = "Abuja", lat = 9.0, lng = 7.4, at = "2026-12-01T10:00:00+01:00"),
            driver = PlannedDriverCard(name = "Adebayo O.", initials = "AO"),
        )

    @Test
    fun startsInTheGivenField_withNothingListed_yet() = runTest(dispatcher) {
        var called = false
        api.onSearchPlaces = { _, _, _ -> called = true; PlaceSearchResponse() }
        val vm = vm(LocationField.TO)
        val s = vm.state.value
        assertEquals(LocationField.TO, s.field)
        assertEquals("Where to?", s.prompt)
        assertEquals("", s.query)
        assertTrue(s.tooShort)
        assertFalse(s.loading)
        assertTrue(s.results.isEmpty())
        runCurrent()
        assertFalse(called)
    }

    @Test
    fun loadsUpToTwoDistinctRecentPickupsFromBookings() = runTest(dispatcher) {
        api.onBookings = {
            BookingsResponse(
                listOf(
                    booking("1", "Jabi Park", area = "Jabi", city = "Abuja", lat = 9.0765, lng = 7.3986),
                    booking("2", "Jabi Park", area = "Jabi", city = "Abuja", lat = 9.0765, lng = 7.3986),
                    booking("3", "Ganaja Junction", area = "Ganaja", city = "Lokoja", lat = 7.782, lng = 6.723),
                    booking("4", "Old Market", area = "Old Market", city = "Lokoja", lat = 7.8023, lng = 6.7429),
                ),
            )
        }
        val vm = vm()
        runCurrent()
        val recent = vm.state.value.recent
        assertEquals(listOf("Jabi Park", "Ganaja Junction"), recent.map { it.name })
        assertEquals("Jabi, Abuja", recent[0].subtitle)
        assertEquals(9.0765, recent[0].lat, 0.0001)
    }

    @Test
    fun typingLessThanTwoCharacters_doesNotSearch() = runTest(dispatcher) {
        var called = false
        api.onSearchPlaces = { _, _, _ -> called = true; PlaceSearchResponse() }
        val vm = vm()
        runCurrent()
        vm.onQueryChange(" l ")
        advanceTimeBy(1_000)
        runCurrent()
        assertFalse(called)
        assertFalse(vm.state.value.loading)
        assertTrue(vm.state.value.tooShort)
    }

    @Test
    fun typing_searchesAfterTheDebounce_withTheRiderLocation() = runTest(dispatcher) {
        var args: List<Any?>? = null
        api.onSearchPlaces = { q, lat, lng ->
            args = listOf(q, lat, lng)
            PlaceSearchResponse(listOf(place("Lokoja")))
        }
        val vm = vm()
        runCurrent()
        vm.setUserLocation(LatLng(7.8, 6.74))
        vm.onQueryChange("  lok ")
        assertEquals("Where from?", vm.state.value.prompt)
        assertTrue(vm.state.value.loading)
        advanceTimeBy(299)
        runCurrent()
        assertNull(args)
        advanceTimeBy(2)
        runCurrent()
        assertEquals(listOf<Any?>("lok", 7.8, 6.74), args)
        val s = vm.state.value
        assertFalse(s.loading)
        assertTrue(s.searched)
        assertEquals(listOf("Lokoja"), s.results.map { it.name })
    }

    @Test
    fun typingAgain_cancelsThePreviousSearch() = runTest(dispatcher) {
        val queries = mutableListOf<String>()
        api.onSearchPlaces = { q, _, _ ->
            queries += q
            PlaceSearchResponse(listOf(place("Result for $q", "FCT")))
        }
        val vm = vm()
        runCurrent()
        vm.onQueryChange("lok")
        advanceTimeBy(100)
        runCurrent()
        vm.onQueryChange("loko")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(listOf("loko"), queries)
        assertEquals(listOf("Result for loko"), vm.state.value.results.map { it.name })
    }

    @Test
    fun searchFailure_showsTheMessage_andRetryLoads() = runTest(dispatcher) {
        var fail = true
        api.onSearchPlaces = { _, _, _ ->
            if (fail) throw IOException("offline") else PlaceSearchResponse(listOf(place("Lokoja")))
        }
        val vm = vm(debounceMs = 0)
        runCurrent()
        vm.onQueryChange("lok")
        runCurrent()
        val failed = vm.state.value
        assertFalse(failed.loading)
        assertEquals("No connection. Check your internet and try again.", failed.error)
        assertTrue(failed.results.isEmpty())

        fail = false
        vm.retry()
        runCurrent()
        val loaded = vm.state.value
        assertNull(loaded.error)
        assertEquals(listOf("Lokoja"), loaded.results.map { it.name })
    }

    @Test
    fun clearQuery_emptiesTheField_andCancelsThePendingSearch() = runTest(dispatcher) {
        var called = false
        api.onSearchPlaces = { _, _, _ -> called = true; PlaceSearchResponse() }
        val vm = vm()
        runCurrent()
        vm.onQueryChange("lok")
        assertTrue(vm.state.value.loading)
        vm.clearQuery()
        val s = vm.state.value
        assertEquals("", s.query)
        assertFalse(s.loading)
        assertTrue(s.tooShort)
        advanceTimeBy(1_000)
        runCurrent()
        assertFalse(called)
    }

    @Test
    fun choosingFrom_switchesToTo_andClearsTheQuery() = runTest(dispatcher) {
        api.onSearchPlaces = { _, _, _ -> PlaceSearchResponse(listOf(place("Lokoja"))) }
        val vm = vm(debounceMs = 0)
        runCurrent()
        vm.onQueryChange("lok")
        runCurrent()
        vm.choose(place("Lokoja"))
        val s = vm.state.value
        assertEquals(LocationField.TO, s.field)
        assertEquals("Where to?", s.prompt)
        assertEquals("Lokoja", s.chosenFrom)
        assertEquals("Lokoja", s.fromPlace?.name)
        assertEquals("", s.query)
        assertTrue(s.results.isEmpty())
        assertFalse(s.loading)
        assertFalse(s.preview)
        assertNull(vm.done.value)
    }

    @Test
    fun choosingTo_withAnOrigin_entersRoutePreview_andFinishReportsBoth() = runTest(dispatcher) {
        api.onSearchPlaces = { q, _, _ ->
            PlaceSearchResponse(if (q == "lok") listOf(place("Lokoja")) else listOf(place("Abuja", "FCT")))
        }
        val vm = vm(debounceMs = 0)
        runCurrent()
        vm.onQueryChange("lok")
        runCurrent()
        vm.choose(vm.state.value.results.first())
        vm.onQueryChange("abuj")
        runCurrent()
        vm.choose(vm.state.value.results.first())
        val s = vm.state.value
        assertEquals("Abuja", s.chosenTo)
        assertTrue(s.preview)
        assertNull(vm.done.value)

        vm.finish()
        assertEquals(
            PickedLocations(from = "Lokoja", to = "Abuja", fromLat = 7.8, fromLng = 6.7, toLat = 7.8, toLng = 6.7),
            vm.done.value,
        )
    }

    @Test
    fun startedFromTo_withoutAnOrigin_choosingAResultFinishesImmediately() = runTest(dispatcher) {
        api.onSearchPlaces = { _, _, _ -> PlaceSearchResponse(listOf(place("Lokoja"))) }
        val vm = vm(LocationField.TO, debounceMs = 0)
        runCurrent()
        vm.onQueryChange("lok")
        runCurrent()
        vm.choose(place("Lokoja"))
        assertFalse(vm.state.value.preview)
        assertNull(vm.state.value.chosenTo)
        assertEquals(PickedLocations(from = null, to = "Lokoja", toLat = 7.8, toLng = 6.7), vm.done.value)
    }

    @Test
    fun startedFromTo_withAnOrigin_showsItAndEntersPreview() = runTest(dispatcher) {
        api.onSearchPlaces = { _, _, _ -> PlaceSearchResponse(listOf(place("Lokoja"))) }
        val vm = vm(LocationField.TO, origin = "Abuja", debounceMs = 0)
        runCurrent()
        assertEquals("Abuja", vm.state.value.chosenFrom)
        assertEquals("Where to?", vm.state.value.prompt)
        vm.onQueryChange("lok")
        runCurrent()
        vm.choose(place("Lokoja"))
        assertTrue(vm.state.value.preview)
        assertNull(vm.done.value)
        vm.finish()
        assertEquals(PickedLocations(from = "Abuja", to = "Lokoja", toLat = 7.8, toLng = 6.7), vm.done.value)
    }

    @Test
    fun editField_fromPreview_restartsTheChosenStep() = runTest(dispatcher) {
        api.onSearchPlaces = { _, _, _ -> PlaceSearchResponse(listOf(place("Lokoja"))) }
        val vm = vm(LocationField.TO, origin = "Abuja", debounceMs = 0)
        runCurrent()
        vm.onQueryChange("lok")
        runCurrent()
        vm.choose(place("Lokoja"))
        assertTrue(vm.state.value.preview)

        vm.editField(LocationField.TO)
        var s = vm.state.value
        assertFalse(s.preview)
        assertEquals(LocationField.TO, s.field)
        assertEquals("Abuja", s.chosenFrom)
        assertNull(s.chosenTo)
        assertEquals("", s.query)

        vm.choose(place("Lokoja"))
        vm.editField(LocationField.FROM)
        s = vm.state.value
        assertEquals(LocationField.FROM, s.field)
        assertEquals("Where from?", s.prompt)
        assertNull(s.chosenFrom)
        assertNull(s.fromPlace)
        assertNull(s.toPlace)
        assertFalse(s.preview)
    }

    @Test
    fun choosingTo_withCoordinates_fetchesTheRouteForThePreview() = runTest(dispatcher) {
        var args: List<Double>? = null
        val gate = CompletableDeferred<RouteResponse>()
        api.onRoute = { a, b, c, d ->
            args = listOf(a, b, c, d)
            gate.await()
        }
        api.onSearchPlaces = { q, _, _ ->
            PlaceSearchResponse(
                if (q == "lok") listOf(place("Lokoja", lat = 7.8, lng = 6.74))
                else listOf(place("Abuja", "FCT", 9.06, 7.49)),
            )
        }
        val vm = vm(debounceMs = 0)
        runCurrent()
        vm.onQueryChange("lok")
        runCurrent()
        vm.choose(vm.state.value.results.first())
        assertFalse(vm.state.value.routeLoading)

        vm.onQueryChange("abuj")
        runCurrent()
        vm.choose(vm.state.value.results.first())
        // The preview shows at once, with the route loading.
        assertTrue(vm.state.value.preview)
        assertTrue(vm.state.value.routeLoading)
        assertNull(vm.state.value.route)
        runCurrent()
        assertEquals(listOf(7.8, 6.74, 9.06, 7.49), args)

        val route = sampleRoute()
        gate.complete(route)
        runCurrent()
        val s = vm.state.value
        assertFalse(s.routeLoading)
        assertEquals(route, s.route)
    }

    @Test
    fun route_withoutCoordinatesForTheOrigin_isSkipped() = runTest(dispatcher) {
        var called = false
        api.onRoute = { _, _, _, _ -> called = true; RouteResponse() }
        api.onSearchPlaces = { _, _, _ -> PlaceSearchResponse(listOf(place("Lokoja"))) }
        val vm = vm(LocationField.TO, origin = "Abuja", debounceMs = 0)
        runCurrent()
        vm.onQueryChange("lok")
        runCurrent()
        vm.choose(place("Lokoja"))
        runCurrent()
        assertTrue(vm.state.value.preview)
        assertFalse(called)
        assertFalse(vm.state.value.routeLoading)
        assertNull(vm.state.value.route)
    }

    @Test
    fun routeFailure_keepsThePreviewWithoutARoute() = runTest(dispatcher) {
        api.onRoute = { _, _, _, _ -> throw IOException("routing down") }
        api.onSearchPlaces = { q, _, _ ->
            PlaceSearchResponse(
                if (q == "lok") listOf(place("Lokoja"))
                else listOf(place("Abuja", "FCT", 9.06, 7.49)),
            )
        }
        val vm = vm(debounceMs = 0)
        runCurrent()
        vm.onQueryChange("lok")
        runCurrent()
        vm.choose(vm.state.value.results.first())
        vm.onQueryChange("abuj")
        runCurrent()
        vm.choose(vm.state.value.results.first())
        runCurrent()
        val s = vm.state.value
        assertTrue(s.preview)
        assertFalse(s.routeLoading)
        assertNull(s.route)
        assertNull(s.error)
        vm.finish()
        assertEquals(
            PickedLocations(from = "Lokoja", to = "Abuja", fromLat = 7.8, fromLng = 6.7, toLat = 9.06, toLng = 7.49),
            vm.done.value,
        )
    }

    @Test
    fun editField_cancelsThePendingRoute() = runTest(dispatcher) {
        val gate = CompletableDeferred<RouteResponse>()
        api.onRoute = { _, _, _, _ -> gate.await() }
        api.onSearchPlaces = { q, _, _ ->
            PlaceSearchResponse(
                if (q == "lok") listOf(place("Lokoja"))
                else listOf(place("Abuja", "FCT", 9.06, 7.49)),
            )
        }
        val vm = vm(debounceMs = 0)
        runCurrent()
        vm.onQueryChange("lok")
        runCurrent()
        vm.choose(vm.state.value.results.first())
        vm.onQueryChange("abuj")
        runCurrent()
        vm.choose(vm.state.value.results.first())
        runCurrent()
        assertTrue(vm.state.value.routeLoading)

        vm.editField(LocationField.TO)
        assertFalse(vm.state.value.routeLoading)
        assertNull(vm.state.value.route)
        gate.complete(sampleRoute())
        runCurrent()
        assertNull(vm.state.value.route)
    }

    @Test
    fun chooseCurrentLocation_withoutAFix_showsAHintAndDoesNotCallTheApi() = runTest(dispatcher) {
        var called = false
        api.onReversePlace = { _, _ -> called = true; ReversePlaceResponse() }
        val vm = vm()
        runCurrent()
        vm.chooseCurrentLocation()
        runCurrent()
        assertFalse(called)
        assertEquals("Turn on location to use your current location.", vm.state.value.error)
        assertEquals(LocationField.FROM, vm.state.value.field)
    }

    @Test
    fun setUserLocation_resolvesTheCurrentPlaceAutomatically_andCachesIt() = runTest(dispatcher) {
        val cache = InMemoryCurrentPlaceCache()
        api.onReversePlace = { _, _ ->
            ReversePlaceResponse(PlaceResult(name = "Zariagi", area = "Adavi", state = "Kogi", kind = "Town"))
        }
        val vm = vm(cache = cache)
        runCurrent()
        assertNull(vm.state.value.currentPlace)
        vm.setUserLocation(LatLng(7.8123, 6.6393))
        assertTrue(vm.state.value.locating)
        runCurrent()
        val current = vm.state.value.currentPlace
        assertEquals("Zariagi", current?.name)
        assertEquals("Town", current?.kind)
        assertEquals("Adavi", current?.area)
        assertEquals("Kogi", current?.state)
        assertEquals(7.8123, current?.lat)
        assertEquals(6.6393, current?.lng)
        assertFalse(vm.state.value.locating)
        assertEquals(current, cache.saved)
    }

    @Test
    fun cachedCurrentPlace_showsBeforeAFix_andIsRevalidatedWhenTheFixArrives() = runTest(dispatcher) {
        val cached = PlaceResult(name = "Adavi", state = "Kogi", kind = "Area", lat = 7.82, lng = 6.61)
        val cache = InMemoryCurrentPlaceCache(cached)
        api.onReversePlace = { _, _ ->
            ReversePlaceResponse(PlaceResult(name = "Zariagi", area = "Adavi", state = "Kogi", kind = "Town"))
        }
        val vm = vm(cache = cache)
        // Shown straight from the cache, before any GPS fix.
        assertEquals(cached, vm.state.value.currentPlace)
        runCurrent()

        vm.setUserLocation(LatLng(7.8123, 6.6393))
        // While revalidating the cached place stays on screen.
        assertTrue(vm.state.value.locating)
        assertEquals(cached, vm.state.value.currentPlace)
        runCurrent()
        val refreshed = vm.state.value.currentPlace
        assertEquals("Zariagi", refreshed?.name)
        assertEquals(7.8123, refreshed?.lat)
        assertEquals(6.6393, refreshed?.lng)
        assertEquals(refreshed, cache.saved)
    }

    @Test
    fun reverseFailure_keepsTheCachedCurrentPlace() = runTest(dispatcher) {
        val cached = PlaceResult(name = "Zariagi", area = "Adavi", state = "Kogi", kind = "Town", lat = 7.81, lng = 6.64)
        val cache = InMemoryCurrentPlaceCache(cached)
        api.onReversePlace = { _, _ -> throw IOException("offline") }
        val vm = vm(cache = cache)
        runCurrent()
        vm.setUserLocation(LatLng(7.8123, 6.6393))
        runCurrent()
        assertEquals(cached, vm.state.value.currentPlace)
        assertFalse(vm.state.value.locating)
        assertNull(vm.state.value.error)
        assertEquals(cached, cache.saved)
    }

    @Test
    fun chooseCurrentLocation_withACachedPlace_picksItWithoutCallingTheApi() = runTest(dispatcher) {
        var called = false
        api.onReversePlace = { _, _ -> called = true; ReversePlaceResponse() }
        val cached = PlaceResult(name = "Zariagi", area = "Adavi", state = "Kogi", kind = "Town", lat = 7.81, lng = 6.64)
        val vm = vm(cache = InMemoryCurrentPlaceCache(cached))
        runCurrent()
        vm.chooseCurrentLocation()
        assertFalse(called)
        val s = vm.state.value
        assertEquals(LocationField.TO, s.field)
        assertEquals("Zariagi", s.chosenFrom)
        assertEquals(7.81, s.fromPlace?.lat)
        assertEquals(6.64, s.fromPlace?.lng)
    }

    @Test
    fun chooseCurrentLocation_reverseGeocodesTheFix_andPicksTheTown() = runTest(dispatcher) {
        var args: Pair<Double, Double>? = null
        api.onReversePlace = { lat, lng ->
            args = lat to lng
            ReversePlaceResponse(place("Lokoja", "Kogi", 0.0, 0.0))
        }
        val vm = vm()
        runCurrent()
        vm.setUserLocation(LatLng(7.8, 6.74))
        runCurrent()
        assertEquals(7.8 to 6.74, args)
        vm.chooseCurrentLocation()
        val s = vm.state.value
        assertEquals(LocationField.TO, s.field)
        assertEquals("Lokoja", s.chosenFrom)
        assertEquals(7.8, s.fromPlace?.lat)
        assertEquals(6.74, s.fromPlace?.lng)
        assertFalse(s.locating)
    }

    @Test
    fun chooseCurrentLocation_inToMode_entersRoutePreview() = runTest(dispatcher) {
        api.onReversePlace = { _, _ -> ReversePlaceResponse(place("Lokoja")) }
        val vm = vm(LocationField.TO, origin = "Abuja")
        runCurrent()
        vm.setUserLocation(LatLng(7.8, 6.74))
        runCurrent()
        vm.chooseCurrentLocation()
        assertTrue(vm.state.value.preview)
        assertEquals("Lokoja", vm.state.value.chosenTo)
        vm.finish()
        assertEquals(
            PickedLocations(from = "Abuja", to = "Lokoja", toLat = 7.8, toLng = 6.74),
            vm.done.value,
        )
    }
}
