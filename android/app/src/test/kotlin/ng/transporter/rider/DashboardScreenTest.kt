package ng.transporter.rider

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import ng.transporter.model.BookingsResponse
import ng.transporter.model.PassengerBooking
import ng.transporter.model.PlannedDriverCard
import ng.transporter.model.PlannedStop
import ng.transporter.model.User
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testSession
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
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DashboardScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun vm(api: FakeTransporterApi = FakeTransporterApi(), sessions: InMemorySessionStore = InMemorySessionStore(testSession())) =
        DashboardViewModel(api, sessions)

    private fun render(
        vm: DashboardViewModel,
        onDrive: () -> Unit = {},
        onSearch: (TripSearch) -> Unit = {},
        onPickLocation: (LocationField, String) -> Unit = { _, _ -> },
        onSwitchToDriver: () -> Unit = {},
    ) {
        compose.setContent {
            TransporterTheme {
                DashboardScreen(
                    onDrive = onDrive,
                    onSearch = onSearch,
                    onPickLocation = onPickLocation,
                    onSwitchToDriver = onSwitchToDriver,
                    vm = vm,
                )
            }
        }
    }

    private fun waitForText(text: String) {
        compose.waitUntil(timeoutMillis = 3_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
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

    @Test
    fun default_showsSearchCardHeaderAndNav_withSearchDisabled() {
        val api = FakeTransporterApi()
        api.onMe = { User("u1", "tunde@example.com", null, "Tunde Adeyemi", "rider") }
        render(vm(api))
        waitForText("Where to today?")
        compose.onNodeWithText("Tunde", substring = true).assertExists()
        compose.onNodeWithText("Where from?").assertExists()
        compose.onNodeWithText("Where are you going?").assertExists()
        compose.onNodeWithText("Tomorrow").assertExists()
        compose.onNodeWithText("1 seat").assertExists()
        compose.onNodeWithText("Search trips").assertIsNotEnabled()
        compose.onNodeWithText("Your next trip").assertDoesNotExist()
        compose.onNodeWithText("Driving somewhere soon?").assertExists()
        compose.onNodeWithText("Home").assertExists()
        compose.onNodeWithText("Trips").assertExists()
        compose.onNodeWithText("Profile").assertExists()
        // A non-driver sees the muted steering wheel that opens a tooltip.
        compose.onNodeWithContentDescription("Become a driver").assertExists()
    }

    @Test
    fun steeringWheel_forNonDriver_showsTooltip_aboutCreatingADriverAccountInProfile() {
        var switched = false
        render(vm(), onSwitchToDriver = { switched = true })
        waitForText("Where to today?")
        compose.onNodeWithContentDescription("Become a driver").performClick()
        waitForText("Create a driver account in Profile to start driving.")
        assertFalse(switched)
    }

    @Test
    fun steeringWheel_forDriver_switchesBackToRiding() {
        val api = FakeTransporterApi()
        api.onMe = { User("u1", "d@example.com", null, "Dele Driver", "driver") }
        var switched = false
        render(vm(api), onSwitchToDriver = { switched = true })
        waitForText("Your driver workspace")
        compose.onNodeWithContentDescription("Switch to riding").performClick()
        waitForText("Where to today?")
        compose.waitForIdle()
        assertTrue(switched)
    }

    @Test
    fun clickingFromAndTo_callsOnPickLocationWithTheField() {
        val picked = mutableListOf<Pair<LocationField, String>>()
        val vm = vm()
        render(vm, onPickLocation = { field, origin -> picked += field to origin })
        waitForText("Where to today?")
        // To is disabled until From has a location.
        compose.onNodeWithTag("search_to").assertIsNotEnabled()
        compose.onNodeWithTag("search_to").performClick()
        compose.waitForIdle()
        assertTrue(picked.isEmpty())

        compose.onNodeWithTag("search_from").performClick()
        compose.runOnIdle { vm.chooseLocation(LocationField.FROM, "Abuja") }
        compose.waitForIdle()
        compose.onNodeWithTag("search_to").assertIsEnabled()
        compose.onNodeWithTag("search_to").performClick()
        compose.waitForIdle()
        assertEquals(listOf(LocationField.FROM to "", LocationField.TO to "Abuja"), picked)
    }

    @Test
    fun search_isDisabledUntilFromAndToAreSet_thenCallsOnSearchWithAllDataAndCoordinates() {
        var searched: TripSearch? = null
        val vm = vm()
        render(vm, onSearch = { searched = it })
        waitForText("Where to today?")
        compose.onNodeWithText("Search trips").assertIsNotEnabled()

        compose.runOnIdle { vm.chooseLocation(LocationField.FROM, "Abuja", 9.06, 7.49) }
        compose.waitForIdle()
        compose.onNodeWithText("Abuja").assertExists()
        compose.onNodeWithText("Search trips").assertIsNotEnabled()

        compose.runOnIdle { vm.chooseLocation(LocationField.TO, "Lokoja", 7.8, 6.74) }
        compose.waitForIdle()
        compose.onNodeWithText("Search trips").assertIsEnabled().performClick()
        compose.waitForIdle()
        assertEquals(
            TripSearch(
                from = "Abuja", to = "Lokoja", date = LocalDate.now().plusDays(1).toString(), seats = 1,
                fromLat = 9.06, fromLng = 7.49, toLat = 7.8, toLng = 6.74,
            ),
            searched,
        )
    }

    @Test
    fun seatsField_opensAttachedStepper_withPlusAndMinus() {
        val vm = vm()
        render(vm)
        waitForText("Where to today?")
        compose.onNodeWithTag("seats_field").assertHasClickAction()
        compose.onNodeWithTag("seats_field").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Add seat").assertExists()
        compose.onNodeWithContentDescription("Remove seat").assertIsNotEnabled()

        compose.onNodeWithContentDescription("Add seat").performClick()
        compose.onNodeWithContentDescription("Add seat").performClick()
        compose.waitForIdle()
        assertEquals(3, vm.state.value.seats)

        compose.onNodeWithContentDescription("Remove seat").performClick()
        compose.waitForIdle()
        assertEquals(2, vm.state.value.seats)

        compose.onNodeWithContentDescription("Add seat").performClick()
        compose.onNodeWithContentDescription("Add seat").performClick()
        compose.waitForIdle()
        assertEquals(4, vm.state.value.seats)
        compose.onNodeWithContentDescription("Add seat").assertIsNotEnabled()

        // Tapping the field again closes the popup.
        compose.onNodeWithTag("seats_field").performClick()
        compose.waitUntil(timeoutMillis = 4_000) {
            compose.onAllNodesWithContentDescription("Add seat").fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun dateField_opensCalendar_andSelectingADateUpdatesTheFieldAndClosesIt() {
        val vm = vm()
        render(vm)
        waitForText("Where to today?")
        val today = LocalDate.now()
        val target = today.plusDays(2)
        compose.onNodeWithTag("date_field").performClick()
        compose.waitUntil(timeoutMillis = 4_000) {
            compose.onAllNodesWithContentDescription("Previous month").fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        if (YearMonth.from(target) != YearMonth.from(today.plusDays(1))) {
            compose.onNodeWithContentDescription("Next month").performClick()
            compose.waitForIdle()
        }
        compose.onNodeWithText(target.dayOfMonth.toString()).performClick()
        compose.waitUntil(timeoutMillis = 4_000) {
            compose.onAllNodesWithContentDescription("Previous month").fetchSemanticsNodes().isEmpty()
        }
        assertEquals(target, vm.state.value.date)
        compose.onNodeWithText(dateLabel(target, today)).assertExists()
    }

    @Test
    fun calendarAndSeats_arePopups_thatDoNotPushTheCardAround() {
        val vm = vm()
        render(vm)
        waitForText("Where to today?")
        val button = compose.onNodeWithText("Search trips")
        val before = button.fetchSemanticsNode().boundsInRoot

        compose.onNodeWithTag("date_field").performClick()
        compose.waitUntil(timeoutMillis = 4_000) {
            compose.onAllNodesWithContentDescription("Previous month").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(before, button.fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithTag("date_field").performClick()
        compose.waitUntil(timeoutMillis = 4_000) {
            compose.onAllNodesWithContentDescription("Previous month").fetchSemanticsNodes().isEmpty()
        }

        compose.onNodeWithTag("seats_field").performClick()
        compose.waitUntil(timeoutMillis = 4_000) {
            compose.onAllNodesWithContentDescription("Add seat").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(before, button.fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun swap_swapsThePickedPlaces() {
        val vm = vm()
        render(vm)
        waitForText("Where to today?")
        compose.runOnIdle {
            vm.chooseLocation(LocationField.FROM, "Abuja")
            vm.chooseLocation(LocationField.TO, "Lokoja")
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Swap from and to").performClick()
        compose.waitForIdle()
        assertEquals("Lokoja", vm.state.value.from)
        assertEquals("Abuja", vm.state.value.to)
    }

    @Test
    fun upcomingTrip_showsTheNextTripCard_belowTheSearchCard() {
        val api = FakeTransporterApi()
        api.onMe = { User("u1", "tunde@example.com", null, "Tunde Adeyemi", "rider") }
        api.onBookings = { BookingsResponse(listOf(booking())) }
        render(vm(api))
        waitForText("Your next trip")
        compose.onNodeWithText("Abuja → Lokoja").assertExists()
        compose.onNodeWithText("Adebayo O.", substring = true).assertExists()
        compose.onNodeWithText("Jabi Park", substring = true).assertExists()
        compose.onNodeWithText("✓ Confirmed").assertExists()
        compose.onNodeWithText("All trips").assertExists()
        compose.onNodeWithText("Where are you going?").assertExists()
        compose.onNodeWithText("Search trips").assertExists()
    }

    @Test
    fun allTrips_opensTheTripsTab() {
        val api = FakeTransporterApi()
        api.onBookings = { BookingsResponse(listOf(booking())) }
        render(vm(api))
        waitForText("Your next trip")
        compose.onNodeWithText("All trips").performClick()
        waitForText("My rides")
    }

    @Test
    fun tabs_switchBetweenHomeTripsAndProfile_andProfileOffersBecomeADriver() {
        val api = FakeTransporterApi()
        api.onMe = { User("u1", "tunde@example.com", "+2348030000000", "Tunde Adeyemi", "rider") }
        api.onBookings = { BookingsResponse(listOf(booking())) }
        var drove = false
        render(vm(api), onDrive = { drove = true })
        waitForText("Where to today?")

        compose.onNodeWithText("Trips").performClick()
        waitForText("My rides")
        compose.waitForIdle()
        // My rides groups by month: car circle, route, when, price and status.
        compose.onNodeWithText("December 2026").assertExists()
        compose.onNodeWithText("₦7,500").assertExists()
        compose.onNodeWithText("Abuja → Lokoja").assertExists()

        compose.onNodeWithText("Profile").performClick()
        waitForText("Sign out")
        compose.onNodeWithText("tunde@example.com").assertExists()
        compose.onNodeWithText("+2348030000000").assertExists()
        compose.onNodeWithText("TA").assertExists()
        compose.onNodeWithText("Become a driver").performClick()
        compose.waitForIdle()
        assertTrue(drove)

        compose.onNodeWithText("Home").performClick()
        waitForText("Where to today?")
    }

    @Test
    fun profile_forDriver_hidesBecomeADriver() {
        val api = FakeTransporterApi()
        api.onMe = { User("u1", "d@example.com", null, "Dele Driver", "driver") }
        render(vm(api))
        waitForText("Where to today?")
        compose.onNodeWithText("Profile").performClick()
        waitForText("Sign out")
        compose.onNodeWithText("Become a driver").assertDoesNotExist()
    }

    @Test
    fun tripsTab_withNoBookings_showsEmptyState_andFindTripGoesHome() {
        render(vm())
        waitForText("Where to today?")
        compose.onNodeWithText("Trips").performClick()
        waitForText("My rides")
        compose.onNodeWithText("No trips yet. Find a seat on a trip going your way.").assertExists()
        compose.onNodeWithText("Find a trip").performClick()
        waitForText("Where to today?")
    }

    @Test
    fun drivingBanner_click_callsOnDrive() {
        var drove = false
        render(vm(), onDrive = { drove = true })
        waitForText("Driving somewhere soon?")
        compose.onNodeWithText("Post your trip and share the cost.").performClick()
        compose.waitForIdle()
        assertTrue(drove)
    }

    @Test
    fun profile_signOut_clearsTheSession() {
        val sessions = InMemorySessionStore(testSession())
        val vm = vm(FakeTransporterApi(), sessions)
        render(vm)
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
