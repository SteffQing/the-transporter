package ng.transporter.rider

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CompletableDeferred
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
import ng.transporter.ui.TransporterTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LocationSearchScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val fix = LatLng(7.8, 6.74)

    private fun vm(
        api: FakeTransporterApi = FakeTransporterApi(),
        field: LocationField = LocationField.FROM,
        origin: String = "",
        cache: CurrentPlaceCache = InMemoryCurrentPlaceCache(),
    ): LocationSearchViewModel {
        val args = mutableMapOf<String, Any?>("field" to field.name)
        if (origin.isNotEmpty()) args["origin"] = origin
        return LocationSearchViewModel(SavedStateHandle(args), api, cache).apply { debounceMs = 0 }
    }

    private fun render(
        vm: LocationSearchViewModel,
        onBack: () -> Unit = {},
        onPicked: (PickedLocations) -> Unit = {},
        location: LatLng? = fix,
    ) {
        compose.setContent {
            TransporterTheme {
                LocationSearchScreen(
                    onBack = onBack,
                    onPicked = onPicked,
                    vm = vm,
                    map = { _ -> },
                    userLocation = { location },
                )
            }
        }
    }

    private fun waitForText(text: String) {
        compose.waitUntil(timeoutMillis = 4_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForTag(tag: String) {
        compose.waitUntil(timeoutMillis = 4_000) {
            compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForTagGone(tag: String) {
        compose.waitUntil(timeoutMillis = 4_000) {
            compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty()
        }
    }

    private fun result(name: String, state: String = "Kogi") =
        PlaceResult(name = name, state = state, lat = 7.8, lng = 6.7)

    private fun booking(id: String, name: String, area: String, city: String) = PassengerBooking(
        id = id,
        tripId = "t-$id",
        status = "completed",
        tripStatus = "completed",
        board = PlannedStop(name = name, area = area, city = city, lat = 7.8, lng = 6.7),
        alight = PlannedStop(name = "End", city = "Abuja"),
        driver = PlannedDriverCard(name = "Adebayo O.", initials = "AO"),
    )

    private fun openSearch(prompt: String = "Where from?") {
        waitForText("Current location")
        compose.waitForIdle()
        compose.onNodeWithTag("location_search_open").performClick()
        waitForText("Your route")
        waitForText(prompt)
        compose.waitForIdle()
    }

    @Test
    fun mapPaneSlidesIn_withQuickPlaces_untilSearchIsTapped() {
        val api = FakeTransporterApi()
        api.onBookings = { BookingsResponse(listOf(booking("1", "Jabi Park", "Jabi", "Abuja"), booking("2", "Ganaja Junction", "Ganaja", "Lokoja"))) }
        render(vm(api))
        waitForText("Current location")
        // Once the fix's reverse lookup settles without a place, the row keeps
        // the generic "Current location" prompt.
        waitForText("Use where you are now")
        waitForText("Jabi Park")
        compose.onNodeWithText("Jabi, Abuja").assertExists()
        compose.onNodeWithText("Ganaja Junction").assertExists()
        compose.onNodeWithTag("location_search_open").assertExists()
        compose.onNodeWithContentDescription("Back").assertExists()
        compose.onNodeWithTag("location_search_input").assertDoesNotExist()
        compose.onNodeWithText("Your route").assertDoesNotExist()
        compose.onNodeWithTag("place_skeleton").assertDoesNotExist()
    }

    @Test
    fun quickRecentPlace_asFrom_switchesToTo_andExpandsYourRoute() {
        val api = FakeTransporterApi()
        api.onBookings = { BookingsResponse(listOf(booking("1", "Jabi Park", "Jabi", "Abuja"))) }
        render(vm(api))
        waitForText("Jabi Park")
        compose.waitForIdle()
        compose.onNodeWithText("Jabi Park").performClick()
        waitForText("Your route")
        waitForText("Where to?")
        compose.onNodeWithText("Jabi Park").assertExists()
        compose.onNodeWithTag("location_search_input").assertExists()
    }

    @Test
    fun currentLocation_resolvesTheFixAutomatically_andPickingItMovesOnToTo() {
        val calls = mutableListOf<Pair<Double, Double>>()
        val api = FakeTransporterApi()
        api.onReversePlace = { lat, lng ->
            calls += lat to lng
            ReversePlaceResponse(PlaceResult(name = "Lokoja", state = "Kogi", kind = "Town"))
        }
        render(vm(api))
        // No tap needed: the row becomes the actual place once the fix resolves.
        waitForText("Lokoja")
        compose.onNodeWithText("Town · Kogi").assertExists()
        compose.onNodeWithText("Current location").assertDoesNotExist()
        compose.waitUntil(timeoutMillis = 4_000) { calls.isNotEmpty() }
        assertEquals(7.8 to 6.74, calls.first())

        compose.onNodeWithText("Lokoja").performClick()
        waitForText("Where to?")
        compose.onNodeWithText("Your route").assertExists()
        compose.onNodeWithText("Lokoja").assertExists()
    }

    @Test
    fun cachedCurrentPlace_showsWithoutAFix_andPickingItSkipsReverse() {
        var reverseCalls = 0
        val api = FakeTransporterApi()
        api.onReversePlace = { _, _ -> reverseCalls++; ReversePlaceResponse() }
        val cached = PlaceResult(name = "Zariagi", area = "Adavi", state = "Kogi", kind = "Town", lat = 7.8123, lng = 6.6393)
        render(vm(api, cache = InMemoryCurrentPlaceCache(cached)), location = null)
        waitForText("Zariagi")
        compose.onNodeWithText("Town · Adavi, Kogi").assertExists()
        compose.onNodeWithText("Current location").assertDoesNotExist()
        compose.waitForIdle()
        compose.onNodeWithText("Zariagi").performClick()
        waitForText("Where to?")
        waitForText("Your route")
        assertEquals(0, reverseCalls)
    }

    @Test
    fun currentLocation_withoutAFix_showsAHintAndStays() {
        var called = false
        val api = FakeTransporterApi()
        api.onReversePlace = { _, _ -> called = true; ReversePlaceResponse() }
        render(vm(api), location = null)
        waitForText("Current location")
        compose.onNodeWithText("Current location").performClick()
        waitForText("Turn on location to use your current location.")
        compose.onNodeWithText("Your route").assertDoesNotExist()
        assertFalse(called)
    }

    @Test
    fun searchFromThenTo_showsSkeletons_thenRoutePreview_andConfirmTripFinishes() {
        val picked = arrayOfNulls<PickedLocations>(1)
        val gate = CompletableDeferred<PlaceSearchResponse>()
        val calls = mutableListOf<Triple<String, Double?, Double?>>()
        val api = FakeTransporterApi()
        api.onSearchPlaces = { q, lat, lng ->
            calls += Triple(q, lat, lng)
            if (q == "lok") gate.await() else PlaceSearchResponse(listOf(result("Abuja", "FCT")))
        }
        render(vm(api), onPicked = { picked[0] = it })
        openSearch()

        // Nothing is listed before typing.
        assertTrue(compose.onAllNodesWithTag("place_skeleton").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("Abuja").fetchSemanticsNodes().isEmpty())

        // Typing shows skeleton rows while the search runs, then the results.
        compose.onNodeWithTag("location_search_input").performTextInput("lok")
        waitForTag("place_skeleton")
        compose.waitUntil(timeoutMillis = 4_000) { calls.isNotEmpty() }
        assertEquals(Triple("lok", fix.lat, fix.lng), calls.first())
        gate.complete(PlaceSearchResponse(listOf(result("Lokoja"))))
        waitForText("Lokoja")
        compose.onNodeWithText("Kogi").assertExists()
        compose.onNodeWithText("Lokoja").performClick()

        // From picked: the pane switches to "Where to?" and shows the origin.
        waitForText("Where to?")
        compose.onNodeWithText("Lokoja").assertExists()
        assertNull(picked[0])

        compose.onNodeWithTag("location_search_input").performTextInput("abuj")
        waitForText("Abuja")
        compose.onNodeWithText("Abuja").performClick()

        // To picked: the pane drops to the route preview with both inputs.
        waitForText("Confirm Trip")
        compose.waitForIdle()
        compose.onNodeWithText("From").assertExists()
        compose.onNodeWithText("To").assertExists()
        compose.onNodeWithText("Lokoja").assertExists()
        compose.onNodeWithText("Abuja").assertExists()
        assertNull(picked[0])

        compose.onNodeWithText("Confirm Trip").performClick()
        compose.waitUntil(timeoutMillis = 4_000) { picked[0] != null }
        assertEquals(
            PickedLocations(from = "Lokoja", to = "Abuja", fromLat = 7.8, fromLng = 6.7, toLat = 7.8, toLng = 6.7),
            picked[0],
        )
    }

    private fun sampleRoute() = RouteResponse(
        distanceM = 322100,
        durationS = 287 * 60,
        geometry = listOf(RoutePoint(7.82, 6.74), RoutePoint(9.06, 7.49)),
        from = RouteStand(7.82, 6.74, "Primary road", "F119", 40),
        to = RouteStand(9.06, 7.49, "Primary road", "F126", 700),
    )

    /** Picks Lokoja as From and Abuja as To, landing on the route preview. */
    private fun openRoutePreview(api: FakeTransporterApi) {
        api.onSearchPlaces = { q, _, _ ->
            PlaceSearchResponse(
                if (q == "lok") listOf(result("Lokoja"))
                else listOf(result("Abuja", "FCT")),
            )
        }
        render(vm(api))
        openSearch()
        compose.onNodeWithTag("location_search_input").performTextInput("lok")
        waitForText("Lokoja")
        compose.onNodeWithText("Lokoja").performClick()
        waitForText("Where to?")
        compose.onNodeWithTag("location_search_input").performTextInput("abuj")
        waitForText("Abuja")
        compose.onNodeWithText("Abuja").performClick()
        waitForText("Confirm Trip")
    }

    @Test
    fun routePreview_showsDriveTime_andHighwayStands_onceTheRouteLoads() {
        val calls = mutableListOf<List<Double>>()
        val api = FakeTransporterApi()
        api.onRoute = { a, b, c, d ->
            calls += listOf(a, b, c, d)
            sampleRoute()
        }
        openRoutePreview(api)
        waitForText("4h 47m · 322.1 km")
        compose.onNodeWithText("Wait on Primary road · F119").assertExists()
        compose.onNodeWithText("Get off on Primary road · F126").assertExists()
        compose.onNodeWithContentDescription("Swap route").assertDoesNotExist()
        assertEquals(listOf(7.8, 6.7, 7.8, 6.7), calls.first())
    }

    @Test
    fun routePreview_showsASkeleton_whileTheRouteLoads() {
        val gate = CompletableDeferred<RouteResponse>()
        val api = FakeTransporterApi()
        api.onRoute = { _, _, _, _ -> gate.await() }
        openRoutePreview(api)
        waitForTag("route_skeleton")
        compose.onNodeWithText("4h 47m · 322.1 km").assertDoesNotExist()
        gate.complete(sampleRoute())
        waitForText("4h 47m · 322.1 km")
        waitForTagGone("route_skeleton")
        compose.onNodeWithText("Wait on Primary road · F119").assertExists()
    }

    @Test
    fun startedForTo_withAnOrigin_showsIt_andFinishesFromTheRoutePreview() {
        val picked = arrayOfNulls<PickedLocations>(1)
        val api = FakeTransporterApi()
        api.onSearchPlaces = { _, _, _ -> PlaceSearchResponse(listOf(result("Lokoja"))) }
        render(vm(api, LocationField.TO, origin = "Abuja"), onPicked = { picked[0] = it })
        openSearch("Where to?")
        compose.onNodeWithText("Abuja").assertExists()
        compose.onNodeWithTag("location_search_input").performTextInput("lok")
        waitForText("Lokoja")
        compose.onNodeWithText("Lokoja").performClick()
        waitForText("Confirm Trip")
        compose.waitForIdle()
        compose.onNodeWithText("Confirm Trip").performClick()
        compose.waitUntil(timeoutMillis = 4_000) { picked[0] != null }
        assertEquals(
            PickedLocations(from = "Abuja", to = "Lokoja", toLat = 7.8, toLng = 6.7),
            picked[0],
        )
    }

    @Test
    fun startedForTo_withoutAnOrigin_choosingAResultFinishesRightAway() {
        val picked = arrayOfNulls<PickedLocations>(1)
        val api = FakeTransporterApi()
        api.onSearchPlaces = { _, _, _ -> PlaceSearchResponse(listOf(result("Lokoja"))) }
        render(vm(api, LocationField.TO), onPicked = { picked[0] = it })
        openSearch("Where to?")
        compose.onNodeWithTag("location_search_input").performTextInput("lok")
        waitForText("Lokoja")
        compose.onNodeWithText("Lokoja").performClick()
        compose.waitUntil(timeoutMillis = 4_000) { picked[0] != null }
        assertEquals(PickedLocations(from = null, to = "Lokoja", toLat = 7.8, toLng = 6.7), picked[0])
    }

    @Test
    fun routePreview_editTo_returnsToYourRouteWithTheOrigin() {
        val api = FakeTransporterApi()
        api.onSearchPlaces = { _, _, _ -> PlaceSearchResponse(listOf(result("Lokoja"))) }
        render(vm(api, LocationField.TO, origin = "Abuja"))
        openSearch("Where to?")
        compose.onNodeWithTag("location_search_input").performTextInput("lok")
        waitForText("Lokoja")
        compose.onNodeWithText("Lokoja").performClick()
        waitForText("Confirm Trip")
        compose.waitForIdle()
        compose.onNodeWithTag("preview_to").performClick()
        waitForText("Your route")
        waitForText("Where to?")
        compose.onNodeWithText("Abuja").assertExists()
        compose.onNodeWithTag("location_search_input").assertExists()
    }

    @Test
    fun routePreview_editFrom_startsOverFromWhereFrom() {
        val api = FakeTransporterApi()
        api.onSearchPlaces = { _, _, _ -> PlaceSearchResponse(listOf(result("Lokoja"))) }
        render(vm(api, LocationField.TO, origin = "Abuja"))
        openSearch("Where to?")
        compose.onNodeWithTag("location_search_input").performTextInput("lok")
        waitForText("Lokoja")
        compose.onNodeWithText("Lokoja").performClick()
        waitForText("Confirm Trip")
        compose.waitForIdle()
        compose.onNodeWithTag("preview_from").performClick()
        waitForText("Your route")
        waitForText("Where from?")
        compose.onNodeWithTag("location_search_input").assertExists()
        compose.onNodeWithText("Abuja").assertDoesNotExist()
    }

    @Test
    fun routePreview_backArrow_returnsToEditingTo() {
        val api = FakeTransporterApi()
        api.onSearchPlaces = { _, _, _ -> PlaceSearchResponse(listOf(result("Lokoja"))) }
        render(vm(api, LocationField.TO, origin = "Abuja"))
        openSearch("Where to?")
        compose.onNodeWithTag("location_search_input").performTextInput("lok")
        waitForText("Lokoja")
        compose.onNodeWithText("Lokoja").performClick()
        waitForText("Confirm Trip")
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("Your route")
        waitForText("Where to?")
        compose.onNodeWithTag("location_search_input").assertExists()
    }

    @Test
    fun backButton_onTheMap_callsOnBack() {
        var backed = false
        render(vm(), onBack = { backed = true })
        waitForText("Current location")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitUntil(timeoutMillis = 4_000) { backed }
        assertTrue(backed)
    }

    @Test
    fun closeOnYourRoute_callsOnBack() {
        var backed = false
        render(vm(), onBack = { backed = true })
        openSearch()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.waitUntil(timeoutMillis = 4_000) { backed }
        assertTrue(backed)
    }

    @Test
    fun showMap_collapsesBackToTheMapPane() {
        render(vm())
        openSearch()
        compose.onNodeWithContentDescription("Show map").performClick()
        waitForTagGone("location_search_input")
        waitForText("Current location")
        compose.onNodeWithContentDescription("Back").assertExists()
    }

    @Test
    fun clearSearch_emptiesTheField() {
        val api = FakeTransporterApi()
        api.onSearchPlaces = { _, _, _ -> PlaceSearchResponse(listOf(result("Lokoja"))) }
        render(vm(api))
        openSearch()
        compose.onNodeWithTag("location_search_input").performTextInput("lok")
        waitForText("Lokoja")
        compose.onNodeWithContentDescription("Clear search").performClick()
        waitForText("Where from?")
        compose.onNodeWithText("Lokoja").assertDoesNotExist()
    }

    @Test
    fun error_showsTheMessage_andTryAgainReloads() {
        var fail = true
        val api = FakeTransporterApi()
        api.onSearchPlaces = { _, _, _ ->
            if (fail) throw IOException("offline") else PlaceSearchResponse(listOf(result("Lokoja")))
        }
        render(vm(api))
        openSearch()
        compose.onNodeWithTag("location_search_input").performTextInput("lok")
        waitForText("No connection. Check your internet and try again.")
        fail = false
        compose.onNodeWithText("Try again").performClick()
        waitForText("Lokoja")
    }

    @Test
    fun emptyResults_showsNoPlacesFound() {
        val api = FakeTransporterApi()
        api.onSearchPlaces = { _, _, _ -> PlaceSearchResponse(emptyList()) }
        render(vm(api))
        openSearch()
        compose.onNodeWithTag("location_search_input").performTextInput("zzz")
        waitForText("No places found for \"zzz\".")
        assertFalse(compose.onAllNodesWithText("Lokoja").fetchSemanticsNodes().isNotEmpty())
    }
}
