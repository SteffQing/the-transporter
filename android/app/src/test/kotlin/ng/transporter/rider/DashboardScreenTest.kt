package ng.transporter.rider

import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import ng.transporter.account.PhotoViewModel
import ng.transporter.model.BookingsResponse
import ng.transporter.model.PassengerBooking
import ng.transporter.model.PlaceResult
import ng.transporter.model.PlannedDriverCard
import ng.transporter.model.PlannedStop
import ng.transporter.model.User
import ng.transporter.papers.FakePaperFiles
import ng.transporter.testing.FakeRealtime
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testSession
import ng.transporter.ui.TransporterTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DashboardScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun vm(api: FakeTransporterApi = FakeTransporterApi(), sessions: InMemorySessionStore = InMemorySessionStore(testSession())) =
        DashboardViewModel(api, sessions, FakeRealtime(sessions))

    private fun render(
        vm: DashboardViewModel,
        onDrive: () -> Unit = {},
        onSearch: (TripSearch) -> Unit = {},
        onPickLocation: (LocationField, Boolean) -> Unit = { _, _ -> },
        hour: Int = 9,
        access: LocationAccess = LocationAccess(LocationStatus.NEEDS_PERMISSION),
        photo: PhotoViewModel? = null,
    ) {
        compose.setContent {
            TransporterTheme {
                DashboardScreen(
                    onDrive = onDrive,
                    onSearch = onSearch,
                    onPickLocation = onPickLocation,
                    hour = hour,
                    locationAccess = { access },
                    vm = vm,
                    photo = photo,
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
        compose.onNodeWithText("Find my ride").assertIsNotEnabled()
        compose.onNodeWithText("Your next trip").assertDoesNotExist()
        // Cards the redesign removed must not come back.
        compose.onNodeWithText("No trips yet").assertDoesNotExist()
        compose.onNodeWithText("Driving somewhere soon?").assertDoesNotExist()
        compose.onNodeWithText("Home").assertExists()
        compose.onNodeWithText("Trips").assertExists()
        compose.onNodeWithText("Profile").assertExists()
        // Only drivers can switch. Riders become drivers from Profile.
        compose.onNodeWithText("Ride").assertDoesNotExist()
        compose.onNodeWithText("Drive").assertDoesNotExist()
    }

    @Test
    fun rideSwitch_forDriver_switchesBackToRiding() {
        val api = FakeTransporterApi()
        api.onMe = { User("u1", "d@example.com", null, "Dele Driver", "driver") }
        render(vm(api))
        waitForText("Publish a ride")
        compose.onNodeWithText("Drive").assertIsSelected()
        compose.onNodeWithText("Ride").assertIsNotSelected()
        compose.onNodeWithText("Ride").performClick()
        waitForText("Where to today?")
        compose.waitForIdle()
    }

    @Test
    fun fromAndTo_openTheSearch_forRidersAndDrivers() {
        val picked = mutableListOf<Pair<LocationField, Boolean>>()
        val api = FakeTransporterApi()
        api.onMe = { User("u1", "d@example.com", null, "Dele Driver", "driver") }
        render(vm(api), onPickLocation = { field, drive -> picked += field to drive })
        waitForText("Publish a ride")
        compose.onNodeWithTag("search_to").performClick()
        compose.onNodeWithText("Ride").performClick()
        waitForText("Where to today?")
        // To can come first: the search asks for the other end.
        compose.onNodeWithTag("search_to").performClick()
        compose.onNodeWithTag("search_from").performClick()
        compose.waitForIdle()
        assertEquals(listOf(LocationField.TO to true, LocationField.TO to false, LocationField.FROM to false), picked)
    }

    @Test
    fun aRouteFromTheSearch_fillsTheForm_andHopsOnce() {
        val vm = vm()
        render(vm)
        waitForText("Where to today?")
        compose.runOnIdle {
            vm.routePicked(PickedRoute(PlaceResult("Abuja", lat = 9.06, lng = 7.49), PlaceResult("Lokoja", lat = 7.8, lng = 6.74)))
        }
        waitForText("Lokoja")
        compose.waitUntil(3_000) { !vm.state.value.hop }
        assertEquals(7.8, vm.state.value.toLat)
        compose.onNodeWithText("Find my ride").assertIsEnabled()
    }

    @Test
    fun search_isDisabledUntilFromAndToAreSet_thenCallsOnSearchWithAllDataAndCoordinates() {
        var searched: TripSearch? = null
        val vm = vm()
        render(vm, onSearch = { searched = it })
        waitForText("Where to today?")
        compose.onNodeWithText("Find my ride").assertIsNotEnabled()

        compose.runOnIdle { vm.chooseLocation(LocationField.FROM, "Abuja", 9.06, 7.49) }
        compose.waitForIdle()
        compose.onNodeWithText("Abuja").assertExists()
        compose.onNodeWithText("Find my ride").assertIsNotEnabled()

        compose.runOnIdle { vm.chooseLocation(LocationField.TO, "Lokoja", 7.8, 6.74) }
        compose.waitForIdle()
        compose.onNodeWithText("Find my ride").assertIsEnabled().performClick()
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
    fun seatsField_opensTheSeatsSheet_andFitsABusFull() {
        val vm = vm()
        render(vm)
        waitForText("Where to today?")
        compose.onNodeWithTag("seats_field").assertHasClickAction()
        compose.onNodeWithTag("seats_field").performClick()
        waitForText("How many of you?")
        compose.onNodeWithContentDescription("Remove seat").assertIsNotEnabled()
        compose.onNodeWithText("Fits in an ordinary car.").assertExists()

        compose.runOnIdle { vm.selectSeats(6) }
        waitForText("A group of 6 needs an SUV or a minivan.")
        compose.runOnIdle { vm.selectSeats(MAX_BOOKING_SEATS) }
        waitForText("A group of 60 needs a big bus.")
        // A bus is drawn instead of sixty seats, so the buttons stay in reach.
        compose.onNodeWithContentDescription("Choose 3 seats").assertDoesNotExist()
        compose.onNodeWithContentDescription("Add seat").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Remove seat").performClick()
        compose.waitForIdle()
        assertEquals(59, vm.state.value.seats)
        compose.runOnIdle { vm.selectSeats(5) }
        compose.waitForIdle()

        // Tapping the third seat means three seats.
        compose.onNodeWithContentDescription("Choose 3 seats").performClick()
        compose.waitForIdle()
        assertEquals(3, vm.state.value.seats)
        compose.onNodeWithContentDescription("Remove seat").performClick()
        compose.waitForIdle()
        assertEquals(2, vm.state.value.seats)

        compose.onNodeWithText("Done").performClick()
        compose.waitUntil(timeoutMillis = 4_000) {
            compose.onAllNodesWithContentDescription("Add seat").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText("2 seats").assertExists()
    }

    @Test
    fun dateField_opensTheCalendar_andSelectingADateUpdatesTheFieldAndClosesIt() {
        val vm = vm()
        render(vm)
        waitForText("Where to today?")
        val today = LocalDate.now()
        val target = today.plusDays(2)
        compose.onNodeWithTag("date_field").performClick()
        compose.waitUntil(timeoutMillis = 4_000) {
            compose.onAllNodesWithContentDescription("Later days").fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription(target.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH))).performClick()
        compose.waitUntil(timeoutMillis = 4_000) {
            compose.onAllNodesWithContentDescription("Later days").fetchSemanticsNodes().isEmpty()
        }
        assertEquals(target, vm.state.value.date)
        compose.onNodeWithText(dateLabel(target, today)).assertExists()
    }

    @Test
    fun scene_followsTheTimeOfDay() {
        render(vm(), hour = 21)
        waitForText("Where to today?")
        compose.onNodeWithTag("scene_night").assertExists()
        compose.onNodeWithText("Good evening", substring = true).assertExists()
        assertFalse(isNight(6))
        assertFalse(isNight(18))
        assertTrue(isNight(19))
        assertTrue(isNight(5))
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
    fun upcomingTrip_showsTheTicket_belowTheForm() {
        val api = FakeTransporterApi()
        api.onMe = { User("u1", "tunde@example.com", null, "Tunde Adeyemi", "rider") }
        api.onBookings = { BookingsResponse(listOf(booking())) }
        render(vm(api))
        waitForText("Your next trip")
        compose.onNodeWithText("Abuja to Lokoja").assertExists()
        compose.onNodeWithText("Adebayo O.", substring = true).assertExists()
        compose.onNodeWithText("Jabi Park", substring = true).assertExists()
        compose.onNodeWithText("Confirmed").assertExists()
        compose.onNodeWithText("All trips").assertExists()
        compose.onNodeWithText("Where are you going?").assertExists()
        compose.onNodeWithText("Find my ride").assertExists()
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
        compose.onNodeWithText("Coming up").assertExists()
        compose.onNodeWithText("₦7,500").assertExists()
        compose.onNodeWithText("Lokoja").assertExists()

        compose.onNodeWithText("Profile").performClick()
        waitForText("Settings")
        // The name is enough up there: no email, no phone.
        compose.onNodeWithText("Tunde Adeyemi").assertExists()
        compose.onNodeWithText("tunde@example.com").assertDoesNotExist()
        compose.onNodeWithText("+2348030000000").assertDoesNotExist()
        compose.onNodeWithText("TA").assertExists()
        compose.onNodeWithText("Become a driver").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertTrue(drove)

        compose.onNodeWithText("Home").performClick()
        waitForText("Where to today?")
    }

    @Test
    fun aPhotoSavedFromProfile_showsOnTheDashboardAtOnce() {
        val api = FakeTransporterApi()
        api.onMe = { User("u1", "tunde@example.com", null, "Tunde Adeyemi", "rider") }
        val photoVm = PhotoViewModel(api, FakePaperFiles(File(System.getProperty("java.io.tmpdir"), "faces").apply { mkdirs() }))
        val dashboard = vm(api)
        render(dashboard, photo = photoVm)
        waitForText("Where to today?")
        compose.onNodeWithText("Profile").performClick()
        waitForText("Settings")
        compose.onNodeWithContentDescription("Change profile photo").performClick()
        compose.onNodeWithText("Remove photo").assertDoesNotExist()
        compose.runOnIdle { photoVm.setPhoto(Uri.parse("content://photos/1")) }
        compose.waitUntil(3_000) { dashboard.state.value.photo == "p1" }
        waitForText("Remove photo")
    }

    @Test
    fun profile_forDriver_hidesBecomeADriver() {
        val api = FakeTransporterApi()
        api.onMe = { User("u1", "d@example.com", null, "Dele Driver", "driver") }
        render(vm(api))
        waitForText("Publish a ride")
        compose.onNodeWithText("Profile").performClick()
        waitForText("Settings")
        compose.onNodeWithText("Become a driver").assertDoesNotExist()
    }

    @Test
    fun tripsTab_withNoBookings_showsEmptyState_andFindTripGoesHome() {
        render(vm())
        waitForText("Where to today?")
        compose.onNodeWithText("Trips").performClick()
        waitForText("My rides")
        waitForText("Your first trip is waiting")
        compose.onNodeWithText("Find my ride").performClick()
        waitForText("Where to today?")
    }

    @Test
    fun someoneWhoJustJoined_isWelcomed() {
        compose.setContent {
            TransporterTheme { DashboardScreen(onDrive = {}, joined = true, hour = 9, locationAccess = { LocationAccess(LocationStatus.NEEDS_PERMISSION) }, vm = vm()) }
        }
        waitForText("Where to first?")
        waitForText("Welcome, Ada")
        compose.onNodeWithText("Good morning", substring = true).assertDoesNotExist()
    }
}
