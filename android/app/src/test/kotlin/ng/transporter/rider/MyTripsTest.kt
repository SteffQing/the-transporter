package ng.transporter.rider

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import kotlinx.coroutines.CompletableDeferred
import ng.transporter.model.BookingsResponse
import ng.transporter.model.DriverPublishedTrip
import ng.transporter.model.DriverTripsResponse
import ng.transporter.model.PassengerBooking
import ng.transporter.model.PlannedDriverCard
import ng.transporter.model.PlannedStop
import ng.transporter.model.User
import ng.transporter.onboarding.Routes
import ng.transporter.testing.FakeRealtime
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MyTripsTest {
    @get:Rule
    val compose = createComposeRule()

    private val abuja = PlannedStop(seq = 1, name = "Jabi Park", city = "Abuja", lat = 9.07, lng = 7.42)
    private val ada = PlannedDriverCard(name = "Adebayo O.", vehicleModel = "Camry", vehicleColor = "Silver", plateNumber = "ABC 123 XY")

    private fun ride(id: String, to: String, at: String, status: String, trip: String = "completed") = PassengerBooking(
        id = id, tripId = "t-$id", seats = 2, amountKobo = 750000, status = status, tripStatus = trip,
        board = abuja.copy(at = at), alight = PlannedStop(seq = 2, name = "$to Park", city = to, lat = 7.8, lng = 6.74), driver = ada,
    )

    private fun drive(id: String, to: String, at: String, status: String, pending: Int = 0) = DriverPublishedTrip(
        id = id, status = status, departureAt = at, seatsTotal = 4, seatsConfirmed = 3, contributionKobo = 600000, pendingRequests = pending,
        stops = listOf(abuja, PlannedStop(seq = 2, name = "$to Park", city = to, lat = 7.8, lng = 6.74)),
    )

    private val opened = mutableListOf<String>()
    private var bookings = emptyList<PassengerBooking>()
    private var trips = emptyList<DriverPublishedTrip>()
    private val api = FakeTransporterApi().apply {
        onBookings = { BookingsResponse(bookings) }
        onDriverTrips = { DriverTripsResponse(trips) }
    }
    private var published: TripSearch? = null
    private var managed: String? = null
    private var road: String? = null
    private var drove = false

    private fun openTrips(role: String = "rider"): DashboardViewModel {
        api.onMe = { User("u1", "a@example.com", null, "Tunde Bakare", role) }
        val sessions = InMemorySessionStore(testSession())
        val vm = DashboardViewModel(api, sessions, FakeRealtime(sessions))
        compose.setContent {
            TransporterTheme {
                DashboardScreen(
                    onDrive = { drove = true },
                    onPublishTrip = { published = it },
                    onOpenDriverRequests = { managed = it },
                    onOpenRoad = { road = it },
                    onOpenRoute = { opened += it },
                    hour = 9,
                    locationAccess = { LocationAccess(LocationStatus.READY) },
                    vm = vm,
                )
            }
        }
        waitForText(if (role == "driver") "Where are you driving?" else "Where to today?")
        compose.onNodeWithText("Trips").performClick()
        waitForText(if (role == "driver") "My drives" else "My rides")
        compose.waitForIdle()
        return vm
    }

    private fun waitForText(text: String) = compose.waitUntil(timeoutMillis = 4_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun openDetails(row: String) {
        waitForText(row)
        compose.onNodeWithText(row).performClick()
        compose.waitUntil(timeoutMillis = 4_000) { compose.onAllNodesWithTag("trip_details").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun tapInDetails(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()

    private fun top(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y

    @Test
    fun rides_putWhatIsComingFirst_thenMonthsNewestFirst() {
        bookings = listOf(
            ride("old", "Minna", "2026-10-10T09:30:00+01:00", "completed"),
            ride("later", "Lagos", "2027-01-05T10:00:00+01:00", "confirmed", trip = "published"),
            ride("new", "Kaduna", "2026-11-14T14:00:00+01:00", "completed"),
            ride("soon", "Lokoja", "2027-01-02T07:30:00+01:00", "confirmed", trip = "published"),
        )
        openTrips()
        waitForText("Coming up")
        val order = listOf("Coming up", "Lokoja", "Lagos", "November 2026", "Kaduna", "October 2026", "Minna").map(::top)
        assertEquals(order.sorted(), order)
        compose.onAllNodesWithText("₦7,500").assertCountEquals(4)
        // Only the two still ahead have something to say.
        compose.onAllNodesWithText("Confirmed").assertCountEquals(2)
        compose.onNodeWithText("Completed").assertDoesNotExist()
    }

    @Test
    fun rides_labelOnlyWhatTheApiSays() {
        val at = "2026-10-10T09:30:00+01:00"
        bookings = listOf(
            ride("a", "Lokoja", "2027-01-02T10:00:00+01:00", "approved", trip = "published").copy(payBy = "2020-01-01T14:20:00+01:00"),
            ride("b", "Minna", at, "cancelled"),
            ride("c", "Kaduna", at, "no_show").copy(noShowFeeKobo = 300000),
            ride("d", "Lagos", at, "released"),
        )
        openTrips()
        waitForText("Cancelled")
        compose.onNodeWithText("Pay by 1 Jan", substring = true).assertExists()
        compose.onNodeWithText("Missed").assertExists()
        compose.onNodeWithText("Not paid in time").assertExists()
        compose.onNodeWithText("Refunded", substring = true).assertDoesNotExist()
    }

    @Test
    fun confirmedRide_showsTheCodeAndTheDriver() {
        bookings = listOf(ride("a", "Lokoja", "2027-01-02T07:30:00+01:00", "confirmed", trip = "published").copy(boardingCode = "4721"))
        openTrips()
        openDetails("Lokoja")
        compose.onNodeWithText("Abuja to Lokoja").assertExists()
        compose.onNodeWithText("4 7 2 1").assertExists()
        compose.onNodeWithText("Adebayo O.", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Silver Camry, ABC 123 XY", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Jabi Park", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Paid", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Book again").assertDoesNotExist()
        tapInDetails("Close")
        compose.waitUntil(timeoutMillis = 4_000) { compose.onAllNodesWithTag("trip_details").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun rideToPay_saysHowLongTheSeatIsHeld_andLeadsToPaying() {
        bookings = listOf(ride("a", "Lokoja", "2027-01-02T07:30:00+01:00", "approved", trip = "published").copy(payBy = "2020-01-01T14:20:00+01:00"))
        openTrips()
        openDetails("Lokoja")
        compose.onNodeWithText("Your seat is held. Pay by 1 Jan", substring = true).assertExists()
        compose.onNodeWithText("To pay", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Paid", useUnmergedTree = true).assertDoesNotExist()
        tapInDetails("Pay ₦7,500")
        compose.waitForIdle()
        assertEquals(listOf(Routes.booking("a")), opened)
    }

    @Test
    fun cancelledRide_saysWhereTheRefundIs() {
        bookings = listOf(
            ride("a", "Lokoja", "2026-10-10T09:30:00+01:00", "cancelled").copy(refundKobo = 750000, refundStatus = "ready"),
        )
        openTrips()
        openDetails("Lokoja")
        compose.onNodeWithText("₦7,500 is yours again. You can withdraw it.").assertExists()
        tapInDetails("See refund")
        compose.waitForIdle()
        assertEquals(listOf(Routes.booking("a")), opened)
    }

    @Test
    fun missedRide_showsTheRealRefund() {
        bookings = listOf(ride("a", "Lokoja", "2026-10-10T09:30:00+01:00", "no_show").copy(noShowFeeKobo = 300000))
        openTrips()
        openDetails("Lokoja")
        compose.onNodeWithText("Refund", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("₦4,500", useUnmergedTree = true).assertExists()
    }

    @Test
    fun cancelledRide_neverClaimsARefund() {
        bookings = listOf(ride("a", "Lokoja", "2026-10-10T09:30:00+01:00", "cancelled"))
        openTrips()
        openDetails("Lokoja")
        compose.onNodeWithText("Price", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Refund", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Paid", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun bookAgain_fillsTheFormOnHome() {
        bookings = listOf(ride("a", "Lokoja", "2026-10-10T09:30:00+01:00", "completed"))
        val vm = openTrips()
        openDetails("Lokoja")
        tapInDetails("Book again")
        waitForText("Where to today?")
        val s = vm.state.value
        assertEquals("Jabi Park" to "Lokoja Park", s.from to s.to)
        assertEquals(7.8, s.toLat!!, 0.0)
        assertEquals(2, s.seats)
    }

    @Test
    fun rides_loading_thenEmpty_leadsHome() {
        openTrips()
        waitForText("Your first trip is waiting")
        val gate = CompletableDeferred<BookingsResponse>()
        api.onBookings = { gate.await() }
        compose.onNodeWithText("Home").performClick()
        waitForText("Where to today?")
        compose.onNodeWithText("Trips").performClick()
        compose.waitUntil(timeoutMillis = 4_000) { compose.onAllNodesWithTag("trip_skeleton").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Your first trip is waiting").assertDoesNotExist()
        gate.complete(BookingsResponse())
        waitForText("Your first trip is waiting")
        compose.waitForIdle()
        compose.onNodeWithText("Find my ride").performClick()
        waitForText("Where to today?")
    }

    @Test
    fun rides_failure_canBeRetried_andOpeningThePageLooksAgain() {
        api.onBookings = { throw IOException("offline") }
        openTrips()
        waitForText("We couldn't get your trips")
        bookings = listOf(ride("a", "Lokoja", "2026-10-10T09:30:00+01:00", "completed"))
        api.onBookings = { BookingsResponse(bookings) }
        compose.onNodeWithText("Try again").performClick()
        waitForText("October 2026")
        // A later failure keeps what is already there.
        api.onBookings = { throw IOException("offline") }
        compose.onNodeWithText("Home").performClick()
        waitForText("Where to today?")
        compose.onNodeWithText("Trips").performClick()
        waitForText("No connection. Check your internet and try again.")
        compose.onNodeWithText("October 2026").assertExists()
    }

    @Test
    fun longList_scrollsClearOfTheBottomBar() {
        bookings = (1..12).map { ride("r$it", "Town $it", "2026-10-${10 + it}T09:30:00+01:00", "completed") }
        openTrips()
        waitForText("October 2026")
        compose.onNodeWithTag("trip_list").performScrollToNode(hasText("Town 1"))
        compose.onNodeWithText("Town 1").assertIsDisplayed()
    }

    @Test
    fun drives_showWhatNeedsTheDriver_andNoEarnings() {
        trips = listOf(
            drive("off", "Lagos", "2026-10-09T06:00:00+01:00", "cancelled"),
            drive("asked", "Lokoja", "2027-01-02T07:30:00+01:00", "published", pending = 2),
            drive("quiet", "Minna", "2027-01-03T07:30:00+01:00", "published"),
            drive("done", "Kaduna", "2026-11-23T09:00:00+01:00", "completed"),
        )
        openTrips("driver")
        waitForText("2 requests")
        compose.onNodeWithText("Upcoming").assertExists()
        compose.onNodeWithText("Cancelled").assertExists()
        compose.onAllNodesWithText("₦6,000 a seat").assertCountEquals(4)
        openDetails("Kaduna")
        compose.onNodeWithText("Riders pay", useUnmergedTree = true).assertExists()
        // Three seats at ₦6,000 is what riders paid, not what the driver got.
        compose.onNodeWithText("₦18,000", substring = true, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Seats taken", useUnmergedTree = true).assertDoesNotExist()
        tapInDetails("See riders")
        compose.waitForIdle()
        assertEquals("done", managed)
    }

    @Test
    fun upcomingDrive_leadsToItsRequests() {
        trips = listOf(drive("a", "Lokoja", "2027-01-02T07:30:00+01:00", "published"))
        openTrips("driver")
        openDetails("Lokoja")
        compose.onNodeWithText("3 of 4", useUnmergedTree = true).assertExists()
        tapInDetails("Manage trip")
        compose.waitForIdle()
        assertEquals("a", managed)
    }

    @Test
    fun driveUnderWay_reopensTheRoad() {
        trips = listOf(drive("a", "Lokoja", "2026-12-21T07:30:00+01:00", "in_progress"))
        openTrips("driver")
        waitForText("On the road")
        openDetails("Lokoja")
        tapInDetails("Continue trip")
        compose.waitForIdle()
        assertEquals("a", road)
    }

    @Test
    fun pastDrive_canBePublishedAgain() {
        trips = listOf(drive("a", "Lokoja", "2026-10-02T07:30:00+01:00", "completed"))
        openTrips("driver")
        openDetails("Lokoja")
        tapInDetails("Publish it again")
        compose.waitForIdle()
        assertEquals("Jabi Park" to "Lokoja Park", published?.from to published?.to)
        assertEquals(4, published?.seats)
        assertEquals(9.07, published?.fromLat!!, 0.0)
        assertNull(managed)
    }

    @Test
    fun drives_failure_canBeRetried_thenEmpty() {
        api.onDriverTrips = { throw IOException("offline") }
        openTrips("driver")
        waitForText("We couldn't get your trips")
        api.onDriverTrips = { DriverTripsResponse(trips) }
        compose.onNodeWithText("Try again").performClick()
        waitForText("Your first trip is waiting")
        compose.onNodeWithText("Publish a ride").performClick()
        waitForText("Where are you driving?")
    }

    @Test
    fun drives_forNonDriver_offersToBecomeOne() {
        openTrips()
        compose.onNodeWithText("Home").performClick()
        waitForText("Where to today?")
        compose.waitForIdle()
        compose.onNodeWithText("Drive").performClick()
        waitForText("Where are you driving?")
        compose.onNodeWithText("Trips").performClick()
        waitForText("Your drives will show up here")
        compose.waitForIdle()
        compose.onNodeWithText("Become a driver").performClick()
        assertTrue(drove)
    }
}
