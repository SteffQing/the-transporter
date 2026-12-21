package ng.transporter.rider

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import ng.transporter.testing.testDriverMe
import ng.transporter.testing.testCheck
import ng.transporter.onboarding.Routes
import ng.transporter.network.VerificationStatus
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import kotlinx.coroutines.CompletableDeferred
import ng.transporter.model.DriverBookingRequest
import ng.transporter.model.DriverBookingRequestsResponse
import ng.transporter.model.DriverPublishedTrip
import ng.transporter.model.DriverTripsResponse
import ng.transporter.model.PlannedStop
import ng.transporter.model.User
import ng.transporter.testing.FakeRealtime
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.apiError
import ng.transporter.testing.testSession
import ng.transporter.ui.TransporterTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.IOException
import java.time.OffsetDateTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DriverHomeTest {
    @get:Rule
    val compose = createComposeRule()

    private val zainab = DriverBookingRequest(
        id = "b1", tripId = "t1", passengerName = "Zainab Bello", seats = 1, status = "pending",
        passengerRating = 4.9, passengerVerified = true, board = PlannedStop(name = "Gwagwalada"),
    )
    private val tosin = zainab.copy(id = "b2", passengerName = "Tosin K", seats = 2, passengerRating = null, passengerVerified = false)
    private var requests = listOf(zainab, tosin)
    private var trips = listOf(trip(minutes = 3 * 24 * 60L))
    private val api = FakeTransporterApi().apply {
        onMe = { User("u1", "d@example.com", null, "Dele Driver", "driver") }
        onDriverTrips = { DriverTripsResponse(trips) }
        onDriverTripBookings = { DriverBookingRequestsResponse(requests) }
    }
    private var published: TripSearch? = null
    private var managed: String? = null
    private var road: String? = null
    private var drove = false
    private var opened: String? = null
    private var resolved = 0

    private fun trip(minutes: Long, status: String = "published") = DriverPublishedTrip(
        id = "t1", status = status, departureAt = OffsetDateTime.now().plusMinutes(minutes).plusSeconds(20).toString(), seatsTotal = 4,
        stops = listOf(PlannedStop(seq = 1, city = "Abuja"), PlannedStop(seq = 2, city = "Lokoja")), pendingRequests = 2,
    )

    private fun render(location: LocationStatus = LocationStatus.READY): DashboardViewModel {
        val sessions = InMemorySessionStore(testSession())
        val vm = DashboardViewModel(api, sessions, FakeRealtime(sessions))
        compose.setContent {
            TransporterTheme {
                DashboardScreen(
                    onDrive = { drove = true },
                    onPublishTrip = { published = it },
                    onOpenDriverRequests = { managed = it },
                    onOpenRoad = { road = it },
                    onOpenRoute = { opened = it },
                    hour = 9,
                    locationAccess = { LocationAccess(location) { resolved++ } },
                    vm = vm,
                )
            }
        }
        waitForText("Where are you driving?")
        return vm
    }

    private fun waitForText(text: String) = compose.waitUntil(timeoutMillis = 4_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()

    /** For the last thing on the page: scrolling only until it shows leaves it under the bottom bar. */
    private fun tapAtTheEnd(text: String) {
        compose.onRoot().performTouchInput { swipeUp(startY = centerY, endY = top + 1f) }
        compose.waitForIdle()
        compose.onNodeWithText(text).performClick()
    }

    @Test
    fun note_liesOverTheForm_withPublishStillThere_andPeelsOffAndBack() {
        render()
        waitForText("Upcoming Trip")
        compose.onNodeWithTag("note_stuck").assertExists()
        compose.onNodeWithText("Abuja to Lokoja").assertExists()
        compose.onNodeWithText("in 3 days", substring = true).assertExists()
        compose.onNodeWithText("Publish a ride").assertIsEnabled()
        // The fields under it can't be reached until it comes off.
        compose.onNodeWithTag("search_from").assertDoesNotExist()
        // Drivers never get the passenger's ticket.
        compose.onNodeWithText("Your next trip").assertDoesNotExist()

        tap("Peel off")
        compose.waitForIdle()
        compose.onNodeWithTag("note_below").assertExists()
        compose.onNodeWithTag("search_from").assertExists()
        compose.onNodeWithText("Publish a ride").assertIsNotEnabled()
        tap("Stick on top")
        compose.waitForIdle()
        compose.onNodeWithTag("note_stuck").assertExists()
    }

    @Test
    fun swipingTheNote_peelsItOff() {
        render()
        waitForText("Upcoming Trip")
        // Starts on the paper: the note is tilted, so the edge of its bounds is just off it.
        compose.onNodeWithTag("note_stuck").performTouchInput { swipeLeft(startX = width * 0.8f, endX = width * 0.65f) }
        compose.waitForIdle()
        compose.onNodeWithTag("note_stuck").assertExists()
        compose.onNodeWithTag("note_stuck").performTouchInput { swipeLeft(startX = width * 0.8f, endX = width * 0.1f) }
        compose.waitForIdle()
        compose.onNodeWithTag("note_below").assertExists()
    }

    @Test
    fun publishUnderTheNote_uncoversTheFieldsFirst() {
        render()
        waitForText("Upcoming Trip")
        tap("Publish a ride")
        compose.waitForIdle()
        compose.onNodeWithTag("search_from").assertExists()
        assertEquals(null, published)
    }

    @Test
    fun publish_carriesTheRouteDayAndSeats() {
        trips = emptyList()
        val vm = render()
        waitForText("4 seats")
        compose.runOnIdle {
            vm.chooseLocation(LocationField.FROM, "Abuja", 9.06, 7.49)
            vm.chooseLocation(LocationField.TO, "Lokoja", 7.8, 6.74)
        }
        compose.onNodeWithTag("seats_field").performClick()
        waitForText("How many seats are free?")
        compose.onNodeWithText("Your Corolla has 4 passenger seats.").assertExists()
        compose.onNodeWithContentDescription("Add seat").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Remove seat").performClick()
        compose.onNodeWithText("Done").performClick()
        compose.waitUntil(timeoutMillis = 4_000) {
            compose.onAllNodesWithText("How many seats are free?").fetchSemanticsNodes().isEmpty()
        }
        tap("Publish a ride")
        assertEquals("Abuja", published?.from)
        assertEquals(3, published?.seats)
        assertEquals(7.8, published?.toLat)
    }

    @Test
    fun farAway_theNoteLeadsToManaging() {
        render()
        waitForText("Manage")
        tap("Manage")
        assertEquals("t1", managed)
    }

    @Test
    fun withinTwoHours_theNoteStartsTheTrip() {
        trips = listOf(trip(minutes = 40))
        render()
        waitForText("Start trip")
        compose.onNodeWithText("Leaves in 40 minutes", substring = true).assertExists()
        tap("Start trip")
        compose.waitForIdle()
        assertEquals("t1", road)
    }

    @Test
    fun startRefused_showsTheReasonOnTheNote() {
        trips = listOf(trip(minutes = 40))
        api.onStartTrip = { throw apiError(409, "only a published trip can be started") }
        render()
        waitForText("Start trip")
        tap("Start trip")
        waitForText("only a published trip can be started")
        assertEquals(null, road)
    }

    @Test
    fun tripUnderWay_canBeReopened() {
        trips = listOf(trip(minutes = -30, status = "in_progress"))
        render()
        waitForText("Continue trip")
        compose.onNodeWithText("You're on the road").assertExists()
        tap("Continue trip")
        assertEquals("t1", road)
    }

    @Test
    fun locationOff_isShownFirst_andStartingAsksForIt() {
        trips = listOf(trip(minutes = 40))
        var started = false
        api.onStartTrip = { started = true; trips.first() }
        render(LocationStatus.DEVICE_OFF)
        waitForText("Your location is off")
        waitForText("Start trip")
        tap("Start trip")
        tap("Turn on")
        assertEquals(2, resolved)
        assertTrue(!started)
    }

    @Test
    fun requests_canBeAcceptedAndDeclined() {
        val answered = mutableListOf<String>()
        api.onApproveBooking = { id -> answered += "yes $id"; requests = requests.filter { it.id != id } }
        api.onDeclineBooking = { id -> answered += "no $id"; requests = requests.filter { it.id != id } }
        render()
        waitForText("Waiting for your answer")
        compose.onNodeWithText("1 seat from Gwagwalada", substring = true, useUnmergedTree = true).assertExists()
        compose.onNodeWithText("New rider", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("ID checked", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("Accept Zainab Bello").performScrollTo().performClick()
        waitForText("Seat held for Zainab. They can pay now.")
        compose.onNodeWithContentDescription("Decline Tosin K").performScrollTo().performClick()
        waitForText("Tosin's request was declined.")
        waitForText("All answered")
        assertEquals(listOf("yes b1", "no b2"), answered)
    }

    @Test
    fun acceptRefused_showsWhy_andRefreshesTheList() {
        requests = listOf(zainab)
        api.onApproveBooking = { requests = emptyList(); throw apiError(409, "not enough seats left on that stretch") }
        render()
        waitForText("Waiting for your answer")
        compose.onNodeWithContentDescription("Accept Zainab Bello").performScrollTo().performClick()
        waitForText("not enough seats left on that stretch")
        waitForText("All answered")
    }

    @Test
    fun requests_loading_thenNoTripYet() {
        val gate = CompletableDeferred<DriverTripsResponse>()
        api.onDriverTrips = { gate.await() }
        render()
        compose.waitUntil(timeoutMillis = 4_000) { compose.onAllNodesWithTag("request_skeleton").fetchSemanticsNodes().isNotEmpty() }
        gate.complete(DriverTripsResponse())
        waitForText("Riders will show up here")
        compose.onNodeWithText("Upcoming Trip").assertDoesNotExist()
    }

    @Test
    fun requests_failure_canBeRetried() {
        api.onDriverTrips = { throw IOException("offline") }
        render()
        waitForText("We couldn't check your requests")
        api.onDriverTrips = { DriverTripsResponse(trips) }
        tapAtTheEnd("Try again")
        waitForText("Waiting for your answer")
    }

    @Test
    fun nonDriver_seesTheFormAndHowToBecomeADriver() {
        api.onMe = { User("u1", "r@example.com", null, "Rita Rider", "rider") }
        val sessions = InMemorySessionStore(testSession())
        val vm = DashboardViewModel(api, sessions, FakeRealtime(sessions))
        compose.setContent {
            TransporterTheme {
                DashboardScreen(onDrive = { drove = true }, hour = 9, locationAccess = { LocationAccess(LocationStatus.DEVICE_OFF) }, vm = vm)
            }
        }
        waitForText("Drive")
        compose.onNodeWithText("Drive").performClick()
        waitForText("Become a driver")
        compose.onNodeWithText("Requests").assertDoesNotExist()
        compose.onNodeWithText("Your location is off").assertDoesNotExist()
        tapAtTheEnd("Become a driver")
        assertTrue(drove)
    }

    @Test
    fun aNewDriver_seesWhatIsLeft_withRealStatus_insteadOfRequests() {
        trips = emptyList()
        api.onDriverMe = { testDriverMe(status = "pending", verified = false) }
        api.onVerification = {
            VerificationStatus(listOf(testCheck("nin", "submitted"), testCheck("licence", "rejected", "The photo is blurry")))
        }
        render()
        waitForText("Before your first trip")
        compose.onNodeWithText("Being checked").assertExists()
        compose.onNodeWithText("The photo is blurry").assertExists()
        compose.onNodeWithText("Photos of your car and its papers").assertExists()
        compose.onNodeWithText("Riders will show up here").assertDoesNotExist()
        compose.onNodeWithContentDescription("Add Your ID").assertDoesNotExist()

        // The bottom bar may float over the row, so press it the way TalkBack does.
        compose.onNodeWithContentDescription("Fix Driver's licence").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(Routes.DRIVER_LICENCE, opened)
    }

    @Test
    fun aCheckedDriver_neverSeesTheList() {
        trips = emptyList()
        render()
        waitForText("Riders will show up here")
        compose.onNodeWithText("Before your first trip").assertDoesNotExist()
    }
}
