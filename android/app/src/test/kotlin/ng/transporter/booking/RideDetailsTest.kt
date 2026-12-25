package ng.transporter.booking

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CompletableDeferred
import ng.transporter.model.BookingsResponse
import ng.transporter.network.BookBody
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RideDetailsTest {
    @get:Rule val compose = createComposeRule()
    private val api = FakeTransporterApi().apply { onTripDetail = { _, _, _ -> trip() } }
    private val booked = mutableListOf<String>()

    private fun render(seats: Int = 2, walkTo: Int = -1, walkFrom: Int = -1): RideDetailsViewModel {
        val handle = SavedStateHandle(
            mapOf(
                "id" to "t1", "boardM" to 50_000, "alightM" to 200_000, "board" to "Jabi Park", "alight" to "Lokoja Market", "seats" to seats,
                "walkTo" to walkTo, "walkFrom" to walkFrom,
            ),
        )
        val vm = RideDetailsViewModel(handle, api, InMemorySessionStore(testSession(userId = "u1")))
        compose.setContent { TransporterTheme { RideDetailsScreen({}, { booked += it }, vm) } }
        return vm
    }

    private fun waitForText(text: String) =
        compose.waitUntil(4_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun aManualRide_saysTheyPayOnlyOnceApproved_andAsksForTheirOwnStretch() {
        var sent: BookBody? = null
        api.onBook = { _, body -> sent = body; booking("pending") }
        render()
        waitForText("Ask for 2 seats")
        compose.onNodeWithText("You pay only after the driver approves.").assertExists()
        compose.onNodeWithText("₦15,000").assertExists()
        compose.onNodeWithText("ID and vehicle checked", substring = true, useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Ask for 2 seats").performClick()
        compose.waitUntil(4_000) { booked.isNotEmpty() }
        assertEquals(BookBody(50_000, 200_000, "Jabi Park", "Lokoja Market", 2), sent)
        assertEquals(listOf("b1"), booked)
    }

    @Test
    fun anInstantRide_isBooked() {
        api.onTripDetail = { _, _, _ -> trip("auto") }
        render(seats = 1)
        waitForText("Book 1 seat")
    }

    @Test
    fun tappingTwice_asksOnce() {
        val gate = CompletableDeferred<Unit>()
        var asked = 0
        api.onBook = { _, _ -> asked++; gate.await(); booking("pending") }
        val vm = render()
        waitForText("Ask for 2 seats")
        compose.runOnIdle { vm.ask(); vm.ask() }
        gate.complete(Unit)
        compose.waitUntil(4_000) { booked.isNotEmpty() }
        assertEquals(1, asked)
    }

    @Test
    fun anAnswerThatGotLost_opensTheBookingThatWasMade() {
        api.onBook = { _, _ -> throw IOException("offline") }
        api.onBookings = { BookingsResponse(listOf(booking("pending"))) }
        render()
        waitForText("Ask for 2 seats")
        compose.onNodeWithText("Ask for 2 seats").performClick()
        compose.waitUntil(4_000) { booked.isNotEmpty() }
        assertEquals(listOf("b1"), booked)
    }

    @Test
    fun aRealFailure_isShown_andNothingOpens() {
        api.onBook = { _, _ -> throw IOException("offline") }
        render()
        waitForText("Ask for 2 seats")
        compose.onNodeWithText("Ask for 2 seats").performClick()
        waitForText("No connection. Check your internet and try again.")
        assertTrue(booked.isEmpty())
    }

    @Test
    fun aRideWithTooFewSeats_cannotBeAskedFor() {
        api.onTripDetail = { _, _, _ -> trip(left = 1) }
        render()
        waitForText("Only 1 seat is left, and you need 2.")
        compose.onNodeWithText("Ask for 2 seats").assertDoesNotExist()
    }

    @Test
    fun yourOwnTrip_cannotBeAskedFor() {
        api.onTripDetail = { _, _, _ -> trip(driverId = "u1") }
        render()
        waitForText("This is your own trip.")
    }

    @Test
    fun aCarThatLeft_saysSo() {
        api.onTripDetail = { _, _, _ -> trip(status = "in_progress") }
        render()
        waitForText("This car has already left.")
    }

    @Test
    fun timesFollowTheDistance() {
        // An eighth of the way through an eight-hour trip.
        assertEquals("2026-12-24T08:00+01:00", trip().timeAt(50_000))
    }

    @Test
    fun theWalkToThePickupAndFromTheDropOff_isSaid() {
        api.onTripDetail = { _, _, _ -> trip().copy(notes = "I wait by the Total filling station.") }
        render(walkTo = 600, walkFrom = 4_000)
        waitForText("Ask for 2 seats")
        compose.onNodeWithText("600 m from your start, about 9 min on foot", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("4 km from where you're going, too far to walk", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Note from Adebayo").performScrollTo().assertExists()
        compose.onNodeWithText("\u201CI wait by the Total filling station.\u201D").assertExists()
    }

    @Test
    fun withoutKnownPlaces_noWalkIsGuessed() {
        render()
        waitForText("Ask for 2 seats")
        compose.onNodeWithText("on foot", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }
}
