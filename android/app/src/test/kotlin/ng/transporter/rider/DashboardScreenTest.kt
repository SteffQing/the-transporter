package ng.transporter.rider

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import kotlinx.coroutines.CompletableDeferred
import ng.transporter.model.BookingsResponse
import ng.transporter.model.PassengerBooking
import ng.transporter.model.PickupPoint
import ng.transporter.model.PlannedDriverCard
import ng.transporter.model.PlannedStop
import ng.transporter.model.SearchResult
import ng.transporter.model.SearchResultsResponse
import ng.transporter.model.User
import ng.transporter.network.PointsResponse
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testSession
import ng.transporter.ui.TransporterTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.IOException
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DashboardScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun vm(api: FakeTransporterApi = FakeTransporterApi(), sessions: InMemorySessionStore = InMemorySessionStore(testSession())) =
        DashboardViewModel(api, sessions)

    private fun waitForText(text: String) {
        compose.waitUntil(timeoutMillis = 3_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForPickerClosed() {
        compose.waitUntil(timeoutMillis = 3_000) {
            compose.onAllNodesWithTag("location_search_input").fetchSemanticsNodes().isEmpty()
        }
    }

    private fun booking() = PassengerBooking(
        id = "b1",
        tripId = "t1",
        seats = 1,
        amountKobo = 750000,
        status = "confirmed",
        tripStatus = "published",
        board = PlannedStop(seq = 1, name = "Jabi Park", city = "Abuja", at = "2026-12-21T07:30:00+01:00"),
        alight = PlannedStop(seq = 2, name = "Lokoja Main Market", city = "Lokoja", at = "2026-12-21T10:10:00+01:00"),
        driver = PlannedDriverCard(
            userId = "d1",
            name = "Adebayo O.",
            initials = "AO",
            vehicleModel = "Camry",
            vehicleColor = "Silver",
        ),
    )

    private fun point(id: Long, name: String, area: String, city: String) =
        PickupPoint(id = id, name = name, area = area, city = city, lat = 0.0, lng = 0.0)

    private fun result() = SearchResult(
        tripId = "t1",
        board = PlannedStop(seq = 1, name = "Jabi Park", city = "Abuja", at = "2026-12-21T07:30:00+01:00"),
        alight = PlannedStop(seq = 2, name = "Lokoja Main Market", city = "Lokoja", at = "2026-12-21T10:10:00+01:00"),
        driver = PlannedDriverCard(userId = "d1", name = "Adebayo O.", initials = "AO", vehicleColor = "Silver", vehicleModel = "Camry"),
        seatsLeft = 2,
        priceKobo = 750000,
    )

    private fun pickTo(name: String) {
        compose.onNodeWithTag("search_to").performClick()
        waitForText(name)
        compose.onNodeWithText(name).performClick()
        waitForPickerClosed()
    }

    private fun pickFreeText(fieldTag: String, prompt: String, city: String) {
        compose.onNodeWithTag(fieldTag).performClick()
        waitForText(prompt)
        compose.onNodeWithTag("location_search_input").performTextInput(city)
        compose.onNodeWithText("Use \"$city\"").performClick()
        waitForPickerClosed()
    }

    @Test
    fun noUpcomingTrip_showsTheSearchCardByDefault_andThreeTabNav() {
        val api = FakeTransporterApi()
        api.onMe = { User("u1", "tunde@example.com", null, "Tunde Adeyemi", "rider") }
        val vm = vm(api)
        compose.setContent { TransporterTheme { RiderDashboardScreen(onDrive = {}, vm = vm) } }
        waitForText("Where to today?")
        compose.onNodeWithText("Tunde", substring = true).assertExists()
        compose.onNodeWithText("From").assertExists()
        compose.onNodeWithText("Current location").assertExists()
        compose.onNodeWithText("To").assertExists()
        compose.onNodeWithText("Where are you going?").assertExists()
        compose.onNodeWithText("Tomorrow").assertExists()
        compose.onNodeWithText("1 seat").assertExists()
        compose.onNodeWithText("Search trips").assertIsNotEnabled()
        compose.onNodeWithText("Your next trip").assertDoesNotExist()
        compose.onNodeWithText("Driving somewhere soon?").assertExists()
        compose.onNodeWithText("Home").assertExists()
        compose.onNodeWithText("Trips").assertExists()
        compose.onNodeWithText("Profile").assertExists()
    }

    @Test
    fun upcomingTrip_showsTheNextTripCard_belowTheSearchCard() {
        val api = FakeTransporterApi()
        api.onMe = { User("u1", "tunde@example.com", null, "Tunde Adeyemi", "rider") }
        api.onBookings = { BookingsResponse(listOf(booking())) }
        val vm = vm(api)
        compose.setContent { TransporterTheme { RiderDashboardScreen(onDrive = {}, vm = vm) } }
        waitForText("Your next trip")
        compose.onNodeWithText("Abuja → Lokoja").assertExists()
        compose.onNodeWithText("Adebayo O.", substring = true).assertExists()
        compose.onNodeWithText("Jabi Park", substring = true).assertExists()
        compose.onNodeWithText("✓ Confirmed").assertExists()
        compose.onNodeWithText("All trips").assertExists()
        // The Search card stays at the top even when a trip is upcoming.
        compose.onNodeWithText("Where are you going?").assertExists()
        compose.onNodeWithText("Search trips").assertExists()
    }

    @Test
    fun allTrips_opensTheTripsTab() {
        val api = FakeTransporterApi()
        api.onBookings = { BookingsResponse(listOf(booking())) }
        val vm = vm(api)
        compose.setContent { TransporterTheme { RiderDashboardScreen(onDrive = {}, vm = vm) } }
        waitForText("Your next trip")
        compose.onNodeWithText("All trips").performClick()
        waitForText("My trips")
    }

    @Test
    fun tabs_switchBetweenHomeTripsAndProfile() {
        val api = FakeTransporterApi()
        api.onMe = { User("u1", "tunde@example.com", "+2348030000000", "Tunde Adeyemi", "rider") }
        api.onBookings = { BookingsResponse(listOf(booking())) }
        val vm = vm(api)
        compose.setContent { TransporterTheme { RiderDashboardScreen(onDrive = {}, vm = vm) } }
        waitForText("Where to today?")

        compose.onNodeWithText("Trips").performClick()
        waitForText("My trips")

        compose.onNodeWithText("Profile").performClick()
        waitForText("Sign out")
        compose.onNodeWithText("tunde@example.com").assertExists()
        compose.onNodeWithText("+2348030000000").assertExists()
        compose.onNodeWithText("TA").assertExists()

        compose.onNodeWithText("Home").performClick()
        waitForText("Where to today?")
    }

    @Test
    fun tripsTab_withNoBookings_showsEmptyState_andFindTripGoesHome() {
        val vm = vm()
        compose.setContent { TransporterTheme { RiderDashboardScreen(onDrive = {}, vm = vm) } }
        waitForText("Where to today?")
        compose.onNodeWithText("Trips").performClick()
        waitForText("My trips")
        compose.onNodeWithText("No trips yet. Find a seat on a trip going your way.").assertExists()
        compose.onNodeWithText("Find a trip").performClick()
        waitForText("Where to today?")
    }

    @Test
    fun drivingBanner_click_callsOnDrive() {
        var drove = false
        val vm = vm()
        compose.setContent { TransporterTheme { RiderDashboardScreen(onDrive = { drove = true }, vm = vm) } }
        waitForText("Driving somewhere soon?")
        compose.onNodeWithText("Post your trip and share the cost.").performClick()
        assertTrue(drove)
    }

    @Test
    fun locationSearch_usesTheBoltStyleList_filters_andFillsTheField() {
        val api = FakeTransporterApi()
        api.onPickupPoints = {
            PointsResponse(listOf(point(1, "Jabi Park", "Jabi", "Abuja"), point(2, "Lokoja Main Market", "Ganaja", "Lokoja")))
        }
        val vm = vm(api)
        compose.setContent { TransporterTheme { RiderDashboardScreen(onDrive = {}, vm = vm) } }
        waitForText("Where to today?")

        compose.onNodeWithTag("search_to").performClick()
        waitForText("Where to?")
        waitForText("Jabi Park")
        compose.onNodeWithText("Jabi, Abuja").assertExists()
        compose.onNodeWithText("Ganaja, Lokoja").assertExists()

        compose.onNodeWithTag("location_search_input").performTextInput("lok")
        waitForText("Use \"lok\"")
        compose.onNodeWithText("Lokoja Main Market").assertExists()
        compose.onNodeWithText("Jabi Park").assertDoesNotExist()

        compose.onNodeWithText("Lokoja Main Market").performClick()
        waitForPickerClosed()
        compose.onNodeWithText("Lokoja Main Market").assertExists()
        compose.onNodeWithText("Where are you going?").assertDoesNotExist()
        compose.onNodeWithText("Search trips").assertIsEnabled()
    }

    @Test
    fun locationSearch_freeTextRow_fillsTheTypedCity_andSearchesByName() {
        var args: List<Any?>? = null
        val api = FakeTransporterApi()
        api.onPickupPoints = { PointsResponse(emptyList()) }
        api.onSearchTrips = { fromCity, toCity, date, seats, fromPointId, toPointId ->
            args = listOf(fromCity, toCity, date, seats, fromPointId, toPointId)
            SearchResultsResponse(listOf(result()))
        }
        val vm = vm(api)
        compose.setContent { TransporterTheme { RiderDashboardScreen(onDrive = {}, vm = vm) } }
        waitForText("Where to today?")

        compose.onNodeWithTag("search_from").performClick()
        waitForText("Where from?")
        waitForText("No pickup points yet. Type a city to search.")
        compose.onNodeWithTag("location_search_input").performTextInput("Abuja")
        compose.onNodeWithText("Use \"Abuja\"").performClick()
        waitForPickerClosed()
        compose.onNodeWithText("Abuja").assertExists()

        compose.onNodeWithTag("search_to").performClick()
        waitForText("Where to?")
        // The From picker closed and re-opened for To with an empty query.
        waitForText("No pickup points yet. Type a city to search.")
        compose.onNodeWithTag("location_search_input").performTextInput("Lokoja")
        compose.onNodeWithText("Use \"Lokoja\"").performClick()
        waitForPickerClosed()
        compose.onNodeWithText("Lokoja").assertExists()

        compose.onNodeWithText("Search trips").performClick()
        waitForText("Abuja → Lokoja")
        assertEquals(listOf<Any?>("Abuja", "Lokoja", LocalDate.now().plusDays(1).toString(), 1, null, null), args)
        compose.onNodeWithText("₦7,500").assertExists()
    }

    @Test
    fun search_withCurrentLocationOrigin_opensTheFromPicker() {
        var called = false
        val api = FakeTransporterApi()
        api.onPickupPoints = { PointsResponse(listOf(point(1, "Jabi Park", "Jabi", "Abuja"))) }
        api.onSearchTrips = { _, _, _, _, _, _ -> called = true; SearchResultsResponse() }
        val vm = vm(api)
        compose.setContent { TransporterTheme { RiderDashboardScreen(onDrive = {}, vm = vm) } }
        waitForText("Where to today?")
        pickTo("Jabi Park")
        waitForText("Search trips")
        compose.onNodeWithText("Search trips").assertIsEnabled().performClick()
        waitForText("Where from?")
        waitForText("Jabi Park")
        assertTrue(!called)
    }

    @Test
    fun locationSearch_cancel_closesWithoutChangingTheField() {
        val api = FakeTransporterApi()
        api.onPickupPoints = { PointsResponse(listOf(point(1, "Jabi Park", "Jabi", "Abuja"))) }
        val vm = vm(api)
        compose.setContent { TransporterTheme { RiderDashboardScreen(onDrive = {}, vm = vm) } }
        waitForText("Where to today?")
        compose.onNodeWithTag("search_to").performClick()
        waitForText("Jabi Park")
        compose.onNodeWithText("Cancel").performClick()
        waitForPickerClosed()
        waitForText("Where are you going?")
        compose.onNodeWithText("Jabi Park").assertDoesNotExist()
        compose.onNodeWithText("Search trips").assertIsNotEnabled()
    }

    @Test
    fun locationSearch_loading_thenShowsPlaces() {
        val gate = CompletableDeferred<PointsResponse>()
        val api = FakeTransporterApi()
        api.onPickupPoints = { gate.await() }
        val vm = vm(api)
        compose.setContent { TransporterTheme { RiderDashboardScreen(onDrive = {}, vm = vm) } }
        waitForText("Where to today?")
        compose.onNodeWithTag("search_to").performClick()
        waitForText("Finding pickup points…")
        gate.complete(PointsResponse(listOf(point(1, "Jabi Park", "Jabi", "Abuja"))))
        waitForText("Jabi Park")
    }

    @Test
    fun locationSearch_failure_showsError_andTryAgainReloads() {
        var fail = true
        val api = FakeTransporterApi()
        api.onPickupPoints = {
            if (fail) throw IOException("offline")
            else PointsResponse(listOf(point(1, "Jabi Park", "Jabi", "Abuja")))
        }
        val vm = vm(api)
        compose.setContent { TransporterTheme { RiderDashboardScreen(onDrive = {}, vm = vm) } }
        waitForText("Where to today?")
        compose.onNodeWithTag("search_to").performClick()
        waitForText("No connection. Check your internet and try again.")
        fail = false
        compose.onNodeWithText("Try again").performClick()
        waitForText("Jabi Park")
    }

    @Test
    fun swap_afterPickingDestination_swapsTheFields() {
        val api = FakeTransporterApi()
        api.onPickupPoints = { PointsResponse(listOf(point(1, "Jabi Park", "Jabi", "Abuja"))) }
        val vm = vm(api)
        compose.setContent { TransporterTheme { RiderDashboardScreen(onDrive = {}, vm = vm) } }
        waitForText("Where to today?")
        pickTo("Jabi Park")
        waitForText("Search trips")
        compose.onNodeWithContentDescription("Swap from and to").performClick()
        waitForText("Current location")
        compose.onNodeWithText("Jabi Park").assertExists()
        compose.onNodeWithText("Current location").assertExists()
    }

    @Test
    fun searchCard_emptyResult_showsNoTripsMessage() {
        val api = FakeTransporterApi()
        api.onPickupPoints = { PointsResponse(emptyList()) }
        api.onSearchTrips = { _, _, _, _, _, _ -> SearchResultsResponse(emptyList()) }
        val vm = vm(api)
        compose.setContent { TransporterTheme { RiderDashboardScreen(onDrive = {}, vm = vm) } }
        waitForText("Where to today?")
        pickFreeText("search_from", "Where from?", "Abuja")
        pickFreeText("search_to", "Where to?", "Lokoja")
        compose.onNodeWithText("Search trips").assertIsEnabled().performClick()
        waitForText("No trips found for that route yet.")
    }

    @Test
    fun profile_signOut_clearsTheSession() {
        val sessions = InMemorySessionStore(testSession())
        val vm = vm(FakeTransporterApi(), sessions)
        compose.setContent { TransporterTheme { RiderDashboardScreen(onDrive = {}, vm = vm) } }
        waitForText("Where to today?")
        compose.onNodeWithText("Profile").performClick()
        waitForText("Sign out")
        compose.onNodeWithText("Sign out").performClick()
        compose.waitUntil(timeoutMillis = 3_000) {
            kotlinx.coroutines.runBlocking { sessions.current() } == null
        }
        assertNull(kotlinx.coroutines.runBlocking { sessions.current() })
    }
}
