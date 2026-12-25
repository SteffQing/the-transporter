package ng.transporter.rider

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.SavedStateHandle
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import ng.transporter.model.LatLng
import ng.transporter.model.PlannedDriverCard
import ng.transporter.model.PlannedStop
import ng.transporter.model.RoutePoint
import ng.transporter.model.RouteResponse
import ng.transporter.model.RouteStand
import ng.transporter.model.SearchResult
import ng.transporter.model.SearchResultsResponse
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.ui.MapScene
import ng.transporter.ui.TransporterTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SearchResultsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private var scene: MapScene? = null
    private var chosen: Pair<String, Int>? = null

    private fun vm(api: FakeTransporterApi, seats: Int = 1, date: String = LocalDate.now().plusDays(1).toString(), located: Boolean = false) =
        SearchResultsViewModel(
            SavedStateHandle(
                mapOf("from" to "Abuja", "to" to "Lokoja", "date" to date, "seats" to seats) +
                    if (located) mapOf("fromLat" to "9.06", "fromLng" to "7.49", "toLat" to "7.8", "toLng" to "6.74") else emptyMap(),
            ),
            api,
        )

    private fun render(vm: SearchResultsViewModel, onBack: () -> Unit = {}) {
        compose.setContent {
            TransporterTheme { SearchResultsScreen(onBack = onBack, onChoose = { ride, seats, _ -> chosen = ride.tripId to seats }, vm = vm, map = { s, modifier -> scene = s; Box(modifier) }) }
        }
    }

    private fun waitForText(text: String) {
        compose.waitUntil(timeoutMillis = 4_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun result(approval: String = "auto", id: String = "t1", price: Long = 750000) = SearchResult(
        tripId = id,
        approval = approval,
        board = PlannedStop(seq = 1, name = "Jabi Park", city = "Abuja", at = "2026-12-21T07:30:00+01:00", lat = 9.07, lng = 7.42),
        alight = PlannedStop(seq = 2, name = "Lokoja Main Market", city = "Lokoja", at = "2026-12-21T10:10:00+01:00", lat = 7.8, lng = 6.74),
        driver = PlannedDriverCard(userId = "d1", name = "Adebayo O.", initials = "AO", rating = 4.9),
        seatsLeft = 2,
        priceKobo = price,
    )

    private fun api(vararg rides: SearchResult) = FakeTransporterApi().apply {
        onSearchTrips = { _, _, _, _, _, _, _, _, _ -> SearchResultsResponse(rides.toList()) }
        onRoute = { _, _, _, _ ->
            RouteResponse(
                geometry = listOf(RoutePoint(9.07, 7.42), RoutePoint(7.8, 6.74)),
                from = RouteStand(9.0, 7.4), to = RouteStand(7.8, 6.7),
            )
        }
    }

    @Test
    fun loading_showsSkeletons_thenRidesWithTheFirstOneChosen() {
        val gate = CompletableDeferred<SearchResultsResponse>()
        val api = api()
        api.onSearchTrips = { _, _, _, _, _, _, _, _, _ -> gate.await() }
        render(vm(api, seats = 2))
        compose.waitUntil(timeoutMillis = 4_000) {
            compose.onAllNodesWithTag("result_skeleton").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Abuja to Lokoja").assertExists()

        gate.complete(SearchResultsResponse(listOf(result("auto"))))
        waitForText("₦7,500")
        compose.onNodeWithText("Tomorrow, 2 seats, 1 ride going your way").assertExists()
        compose.onNodeWithText("2 left").assertExists()
        compose.onNodeWithText("Instant").assertExists()
        compose.onNodeWithText("4.9").assertExists()
        // The total covers the whole group.
        compose.onNodeWithText("₦15,000 for 2 seats").assertExists()
        compose.onNodeWithText("Adebayo O. accepts riders instantly").assertExists()
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithTag("result_skeleton").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun manualApproval_saysTheDriverAnswersFirst() {
        render(vm(api(result("manual"))))
        waitForText("₦7,500")
        compose.onNodeWithText("Instant").assertDoesNotExist()
        compose.onNodeWithText("Adebayo O. answers each rider first").assertExists()
    }

    @Test
    fun chosenRide_putsItsRoadAndMeetingPointsOnTheMap() {
        render(vm(api(result()), located = true))
        waitForText("Get in at Jabi Park")
        compose.onNodeWithText("Get out at Lokoja Main Market").assertExists()
        compose.onNodeWithText("from your start", substring = true).assertExists()
        assertEquals(2, scene?.route?.size)
        assertEquals(LatLng(9.0, 7.4), scene?.pickup)
        assertEquals(LatLng(9.06, 7.49), scene?.requestedOrigin)
        assertTrue(scene!!.look.vehicle)
    }

    @Test
    fun routeFailure_isShownOnTheChosenRide() {
        val api = api(result())
        api.onRoute = { _, _, _, _ -> throw IOException("offline") }
        render(vm(api))
        waitForText("No connection. Check your internet and try again.")
        compose.onNodeWithText("₦7,500").assertExists()
    }

    @Test
    fun tappingAnotherRide_choosesIt() {
        val vm = vm(api(result(id = "t1"), result(id = "t2", price = 600000)))
        render(vm)
        waitForText("₦6,000")
        compose.onNodeWithText("₦6,000").performClick()
        waitForText("₦6,000 for 1 seat")
        assertEquals("t2", vm.state.value.selectedTrip?.tripId)
        compose.onNodeWithText("Choose this ride").performClick()
        assertEquals("t2" to 1, chosen)
    }

    @Test
    fun radius_canBeWidened_whenTheStartIsKnown() {
        val vm = vm(api(result()), located = true)
        render(vm)
        waitForText("₦7,500")
        compose.onNodeWithText("Closest").assertExists()
        compose.onNodeWithText("Pick-up within 10 km").performScrollTo().performClick()
        waitForText("Within 20 km of your start")
        compose.onNodeWithText("Within 20 km of your start").performClick()
        waitForText("Pick-up within 20 km")
        assertEquals(20, vm.state.value.searchRadiusKm)
    }

    @Test
    fun withoutCoordinates_thereIsNoRadiusOrClosest() {
        render(vm(api(result())))
        waitForText("₦7,500")
        compose.onNodeWithText("Pick-up within 10 km").assertDoesNotExist()
        compose.onNodeWithText("Closest").assertDoesNotExist()
    }

    @Test
    fun back_callsOnBack() {
        var backs = 0
        render(vm(api(result())), onBack = { backs++ })
        waitForText("₦7,500")
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun error_showsMessage_andTryAgainReloads() {
        var fail = true
        val api = api()
        api.onSearchTrips = { _, _, _, _, _, _, _, _, _ ->
            if (fail) throw IOException("offline") else SearchResultsResponse(listOf(result()))
        }
        render(vm(api))
        waitForText("No connection. Check your internet and try again.")
        fail = false
        compose.onNodeWithText("Try again").performScrollTo().performClick()
        waitForText("₦7,500")
    }

    @Test
    fun emptyResult_offersTheNextDay_andChangingTheSearch() {
        var backed = false
        val vm = vm(api())
        render(vm, onBack = { backed = true })
        waitForText("No rides on this day yet")
        val next = LocalDate.now().plusDays(2)
        compose.onNodeWithText("Try ${dateLabel(next)}").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(next.toString(), vm.state.value.date)
        waitForText("Change search")
        compose.onNodeWithText("Change search").performScrollTo().performClick()
        assertTrue(backed)
    }

    @Test
    fun lastSearchableDay_offersNoNextDay() {
        render(vm(api(), date = LocalDate.now().plusDays(29).toString()))
        waitForText("No rides on this day yet")
        compose.onNodeWithText("Try ", substring = true).assertDoesNotExist()
    }

    @Test
    fun nothingClose_offersToLookFurther_andTheMapShowsTheArea() {
        val vm = vm(api(), located = true)
        render(vm)
        waitForText("No pick-ups within 10 km yet")
        assertEquals(10_000, scene?.overlay?.reach?.radiusM)
        assertEquals(LatLng(9.06, 7.49), scene?.overlay?.reach?.center)
        compose.onNodeWithText("Look within 15 km").performScrollTo().performClick()
        waitForText("No pick-ups within 15 km yet")
        assertEquals(15, vm.state.value.searchRadiusKm)
        compose.waitUntil(4_000) { scene?.overlay?.reach?.radiusM == 15_000 }
    }

    @Test
    fun atTheWidestRadius_theNextDayIsOffered() {
        val vm = vm(api(), located = true)
        render(vm)
        waitForText("No pick-ups within 10 km yet")
        vm.setSearchRadius(30)
        waitForText("No rides on this day yet")
        compose.onNodeWithText("Look within", substring = true).assertDoesNotExist()
    }

    @Test
    fun withoutAStart_thereIsNoArea() {
        render(vm(api(result())))
        waitForText("₦7,500")
        assertNull(scene?.overlay?.reach)
    }
}
