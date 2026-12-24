package ng.transporter.driver

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.SavedStateHandle
import ng.transporter.model.DriverBookingRequest
import ng.transporter.model.DriverBookingRequestsResponse
import ng.transporter.model.DriverPublishedTrip
import ng.transporter.model.DriverTripsResponse
import ng.transporter.model.LatLng
import ng.transporter.model.LiveFix
import ng.transporter.model.PlannedStop
import ng.transporter.rider.LocationAccess
import ng.transporter.rider.LocationStatus
import ng.transporter.testing.FakeRealtime
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.apiError
import ng.transporter.ui.MapScene
import ng.transporter.ui.TransporterTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.IOException

private const val NOW_MS = 1_766_570_000_000L

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DriverTripScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val jabi = PlannedStop(seq = 1, name = "Jabi Park", city = "Abuja", lat = 9.07, lng = 7.42, at = "2026-12-24T07:30:00+01:00")
    private val lokoja = PlannedStop(seq = 2, name = "Ganaja Junction", city = "Lokoja", lat = 7.8, lng = 6.74, at = "2026-12-24T10:10:00+01:00")
    private var trip = DriverPublishedTrip(id = "t1", status = "in_progress", seatsTotal = 4, stops = listOf(jabi, lokoja))
    private var bookings = listOf(DriverBookingRequest(id = "b1", passengerName = "Ada Musa", seats = 2, status = "confirmed", board = jabi))
    private val api = FakeTransporterApi().apply {
        onDriverTrips = { DriverTripsResponse(listOf(trip)) }
        onDriverTripBookings = { DriverBookingRequestsResponse(bookings) }
    }
    private var scene: MapScene? = null
    private val sharing = mutableListOf<Boolean>()
    private var directions: PlannedStop? = null
    private var done = 0
    private var resolved = 0

    private val realtime = FakeRealtime(InMemorySessionStore())
    private var fix: LiveFix? = LiveFix(LatLng(9.0, 7.0), NOW_MS - 20_000)

    private fun render(status: LocationStatus = LocationStatus.READY, hour: Int = 9) {
        val vm = DriverTripViewModel(SavedStateHandle(mapOf("id" to "t1")), api, realtime)
        compose.setContent {
            TransporterTheme {
                DriverTripScreen(
                    onDone = { done++ }, vm = vm, hour = hour,
                    locationAccess = { LocationAccess(status) { resolved++ } },
                    driverAt = { fix },
                    now = { NOW_MS },
                    map = { s, modifier -> scene = s; Box(modifier) },
                    onShareLocation = { _, on -> sharing += on },
                    onDirections = { _, stop -> directions = stop },
                )
            }
        }
    }

    private fun waitForText(text: String) = compose.waitUntil(timeoutMillis = 4_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()

    private fun enter(code: String) = code.forEach { tap(it.toString()) }

    private fun board() {
        bookings = bookings.map { it.copy(boardedAt = "2026-12-24T07:31:00+01:00") }
    }

    @Test
    fun driving_showsTheNextPickup_seatsAndMap_andSharesLocation() {
        render(hour = 21)
        waitForText("Jabi Park")
        compose.onNodeWithText("Next").assertExists()
        compose.onNodeWithText("Pick up Ada Musa, 2 seats").assertExists()
        compose.onNodeWithText("0 of 4 seats taken").assertExists()
        assertEquals(LatLng(9.07, 7.42), scene?.pickup)
        assertEquals(LatLng(9.0, 7.0), scene?.driver)
        assertTrue(scene!!.look.night)
        assertEquals(listOf(true), sharing)
        tap("Directions")
        assertEquals("Jabi Park", directions?.name)
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, done)
    }

    @Test
    fun code_boardsTheRider_thenOnlyTheDestinationIsLeft() {
        api.onBoardPassenger = { _, _ -> board() }
        render()
        waitForText("I'm here")
        tap("I'm here")
        waitForText("Ask Ada for the 4-digit code")
        compose.onNodeWithText("You're here").assertExists()
        enter("4821")
        waitForText("Ada is on board.")
        compose.onNodeWithText("2 of 4 seats taken").assertExists()
        compose.onNodeWithText("Ganaja Junction").assertExists()
        compose.onNodeWithText("End trip").assertExists()
        assertEquals(LatLng(7.8, 6.74), scene?.dropoff)
    }

    @Test
    fun wrongCode_saysSo_andTooManyLocksThePad() {
        var code = 400
        api.onBoardPassenger = { _, _ -> throw apiError(code, "contact support to sort it out") }
        render()
        waitForText("I'm here")
        tap("I'm here")
        enter("0000")
        waitForText("That code doesn't match.")
        compose.onNodeWithText("left", substring = true).assertDoesNotExist()
        code = 429
        enter("1111")
        waitForText("Ada's code is locked")
        compose.onNodeWithText("contact support to sort it out").assertExists()
        compose.onNodeWithText("5").assertDoesNotExist()
        tap("Back to the trip")
        waitForText("I'm here")
    }

    @Test
    fun notHere_asksFirst_thenShowsTheServersReason() {
        var asked = 0
        api.onReportNoShow = { asked++; throw apiError(409, "wait at Jabi Park until 10 minutes after the planned pickup time") }
        render()
        waitForText("I'm here")
        tap("I'm here")
        tap("Not here?")
        waitForText("Ada isn't here?")
        compose.onNodeWithText("Not yet").performClick()
        compose.waitForIdle()
        assertEquals(0, asked)
        tap("Not here?")
        compose.onNodeWithText("Report not here").performClick()
        waitForText("wait at Jabi Park until 10 minutes after the planned pickup time")
        assertEquals(1, asked)
    }

    @Test
    fun endingEarly_warnsAboutRidersLeftBehind() {
        var ended = false
        api.onCompleteTrip = { ended = true; trip = trip.copy(status = "completed"); trip }
        render()
        waitForText("End trip early")
        tap("End trip early")
        waitForText("End without Ada?")
        compose.onNodeWithText("They get all their money back", substring = true).assertExists()
        assertFalse(ended)
        compose.onNodeWithText("End it").performClick()
        waitForText("You made it to Lokoja")
        compose.onNodeWithText("Nobody shared this trip.").assertExists()
        assertEquals(listOf(true, false), sharing)
        tap("Done")
        assertEquals(1, done)
    }

    @Test
    fun endingWithEveryoneOnBoard_doesNotWarn() {
        board()
        render()
        waitForText("End trip")
        tap("End trip")
        waitForText("End this trip?")
        compose.onNodeWithText("money back", substring = true).assertDoesNotExist()
    }

    @Test
    fun locationOff_blocksTheScreen_andStopsSharing() {
        render(status = LocationStatus.DEVICE_OFF)
        waitForText("Riders can't see you")
        compose.onNodeWithText("I'm here").assertDoesNotExist()
        tap("Turn on location")
        assertEquals(1, resolved)
        tap("Back to Home")
        assertEquals(1, done)
        assertEquals(listOf(false), sharing)
    }

    @Test
    fun locationBlocked_leadsToSettings() {
        render(status = LocationStatus.BLOCKED)
        waitForText("Open settings")
    }

    @Test
    fun loadFailure_canBeRetried() {
        var fail = true
        api.onDriverTrips = { if (fail) throw IOException("offline") else DriverTripsResponse(listOf(trip)) }
        render()
        waitForText("We couldn't open this trip")
        fail = false
        tap("Try again")
        waitForText("Jabi Park")
    }

    @Test
    fun notStartedYet_offersToStart() {
        trip = trip.copy(status = "published")
        api.onStartTrip = { trip = trip.copy(status = "in_progress"); trip }
        render()
        waitForText("Ready to go?")
        tap("Start trip")
        waitForText("I'm here")
    }

    @Test
    fun cancelledTrip_saysSo() {
        trip = trip.copy(status = "cancelled")
        render()
        waitForText("This trip was cancelled")
        tap("Back to Home")
        assertEquals(1, done)
    }

    private fun waitForPart(text: String) = compose.waitUntil(timeoutMillis = 4_000) {
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun freshGps_saysHowOld_andThePinLooksLive() {
        render()
        waitForText("Updated 20 s ago")
        compose.onNodeWithContentDescription("Live location").assertExists()
        assertFalse(scene!!.look.driverDimmed)
    }

    @Test
    fun gpsOverAMinuteOld_dimsThePin_andSaysSinceWhen() {
        fix = LiveFix(LatLng(9.0, 7.0), NOW_MS - 90_000)
        render()
        waitForPart("Location hasn't updated since")
        compose.onNodeWithContentDescription("Old location").assertExists()
        assertTrue(scene!!.look.driverDimmed)
        assertEquals("an old position is still drawn, faintly", LatLng(9.0, 7.0), scene?.driver)
    }

    @Test
    fun gpsOverFiveMinutesOld_isLost() {
        fix = LiveFix(LatLng(9.0, 7.0), NOW_MS - 6 * 60_000L)
        render()
        waitForPart("Location lost. Last seen at")
        assertTrue(scene!!.look.driverDimmed)
    }

    @Test
    fun noGpsYet_noPin_andSaysSo() {
        fix = null
        render()
        waitForText("Looking for your location.")
        assertEquals(null, scene?.driver)
        assertTrue(compose.onAllNodesWithContentDescription("Live location").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aDroppedConnection_tellsTheDriverRidersCantSeeThem() {
        realtime.setConnected(false)
        render()
        waitForText("Riders can't see where you are right now. Reconnecting.")
        realtime.setConnected(true)
        compose.waitUntil(timeoutMillis = 4_000) {
            compose.onAllNodesWithText("Riders can't see where you are right now. Reconnecting.").fetchSemanticsNodes().isEmpty()
        }
    }
}
