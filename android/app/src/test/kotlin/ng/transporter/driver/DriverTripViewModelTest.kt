package ng.transporter.driver

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.model.DriverBookingRequest
import ng.transporter.model.DriverBookingRequestsResponse
import ng.transporter.model.DriverPublishedTrip
import ng.transporter.model.DriverTripsResponse
import ng.transporter.model.LatLng
import ng.transporter.model.PlannedStop
import ng.transporter.model.RoutePoint
import ng.transporter.model.RouteResponse
import ng.transporter.model.ServerEvent
import ng.transporter.testing.FakeRealtime
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.apiError
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class DriverTripViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: FakeTransporterApi
    private lateinit var realtime: FakeRealtime

    private val abuja = PlannedStop(seq = 1, name = "Jabi Park", city = "Abuja", lat = 9.07, lng = 7.42, at = "2026-12-24T07:30:00+01:00")
    private val abaji = PlannedStop(seq = 1, name = "Abaji", city = "Abaji", lat = 8.47, lng = 6.94, at = "2026-12-24T08:40:00+01:00")
    private val lokoja = PlannedStop(seq = 2, name = "Lokoja", city = "Lokoja", lat = 7.8, lng = 6.74, at = "2026-12-24T10:10:00+01:00")
    private var trip = DriverPublishedTrip(id = "t1", status = "in_progress", seatsTotal = 4, stops = listOf(abuja, lokoja))
    private var bookings = listOf(
        DriverBookingRequest(id = "b2", passengerName = "Chi Obi", status = "confirmed", board = abaji),
        DriverBookingRequest(id = "b1", passengerName = "Ada Musa", status = "confirmed", board = abuja),
        DriverBookingRequest(id = "b3", passengerName = "Unpaid Person", status = "approved", board = abuja),
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = FakeTransporterApi()
        api.onDriverTrips = { DriverTripsResponse(listOf(trip)) }
        api.onDriverTripBookings = { DriverBookingRequestsResponse(bookings) }
        realtime = FakeRealtime(InMemorySessionStore())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.vm() =
        DriverTripViewModel(SavedStateHandle(mapOf("id" to "t1")), api, realtime).also { runCurrent() }

    private fun change(id: String, block: (DriverBookingRequest) -> DriverBookingRequest) {
        bookings = bookings.map { if (it.id == id) block(it) else it }
    }

    private fun DriverTripViewModel.enter(code: String) = code.forEach { type(it.digitToInt()) }

    @Test
    fun load_putsTheEarliestPaidPickupNext() = runTest(dispatcher) {
        val s = vm().state.value
        assertFalse(s.loading)
        assertEquals("b1", s.next?.id)
        assertEquals("Jabi Park", s.nextStop?.name)
        // Someone who hasn't paid isn't picked up.
        assertEquals(listOf("b1", "b2"), s.waiting.map { it.id })
        assertTrue(s.onBoard.isEmpty())
    }

    @Test
    fun load_failure_andUnknownTrip_showWhy() = runTest(dispatcher) {
        api.onDriverTrips = { throw IOException("offline") }
        val vm = vm()
        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        api.onDriverTrips = { DriverTripsResponse() }
        vm.load()
        runCurrent()
        assertEquals("We couldn't find this trip.", vm.state.value.error)
    }

    @Test
    fun rightCode_boardsTheRider_andMovesOn() = runTest(dispatcher) {
        val sent = mutableListOf<Pair<String, String>>()
        api.onBoardPassenger = { id, code -> sent += id to code; change(id) { it.copy(boardedAt = "2026-12-24T07:31:00+01:00") } }
        val vm = vm()
        vm.arrive()
        vm.enter("48")
        vm.erase()
        vm.enter("821")
        assertTrue(vm.state.value.busy)
        runCurrent()
        val s = vm.state.value
        assertEquals(listOf("b1" to "4821"), sent)
        assertEquals("Ada is on board.", s.notice)
        assertEquals(listOf("b1"), s.onBoard.map { it.id })
        assertEquals("b2", s.next?.id)
        assertFalse(s.atPickup)
        assertFalse(s.busy)
    }

    @Test
    fun wrongCode_clearsTheBoxes_withoutInventingTriesLeft() = runTest(dispatcher) {
        api.onBoardPassenger = { _, _ -> throw apiError(400, "that code doesn't match; ask the passenger to check it") }
        val vm = vm()
        vm.arrive()
        vm.enter("0000")
        runCurrent()
        val s = vm.state.value
        assertEquals("That code doesn't match.", s.codeError)
        assertEquals("", s.code)
        assertTrue(s.atPickup)
        assertFalse(s.isLocked)
        vm.type(1)
        assertNull(vm.state.value.codeError)
    }

    @Test
    fun tooManyWrongCodes_locksOnlyThatRider() = runTest(dispatcher) {
        api.onBoardPassenger = { _, _ -> throw apiError(429, "too many wrong codes for this passenger") }
        val vm = vm()
        vm.arrive()
        vm.enter("0000")
        runCurrent()
        assertTrue(vm.state.value.isLocked)
        assertEquals("too many wrong codes for this passenger", vm.state.value.codeError)
        vm.type(1)
        assertEquals("", vm.state.value.code)
        vm.choose(vm.state.value.waiting.last())
        assertFalse(vm.state.value.isLocked)
    }

    @Test
    fun noShow_refused_givesTheServersReason() = runTest(dispatcher) {
        api.onReportNoShow = { throw apiError(409, "you need to be at Jabi Park to report a no-show") }
        val vm = vm()
        vm.arrive()
        vm.noShow()
        runCurrent()
        assertEquals("you need to be at Jabi Park to report a no-show", vm.state.value.notice)
        assertEquals("b1", vm.state.value.next?.id)
    }

    @Test
    fun noShow_accepted_movesOn_andTheRiderCanStillTurnUp() = runTest(dispatcher) {
        api.onReportNoShow = { id -> change(id) { it.copy(noShowAt = "2026-12-24T07:41:00+01:00") } }
        val vm = vm()
        vm.arrive()
        vm.noShow()
        runCurrent()
        assertEquals("b2", vm.state.value.next?.id)
        assertEquals(listOf("b1"), vm.state.value.missing.map { it.id })
        vm.turnedUp(vm.state.value.missing.single())
        assertEquals("b1", vm.state.value.next?.id)
        assertTrue(vm.state.value.atPickup)
    }

    @Test
    fun complete_endsTheTrip() = runTest(dispatcher) {
        api.onCompleteTrip = {
            trip = trip.copy(status = "completed")
            change("b1") { it.copy(status = "completed", boardedAt = "2026-12-24T07:31:00+01:00") }
            trip
        }
        val vm = vm()
        vm.complete()
        runCurrent()
        assertTrue(vm.state.value.isOver)
        assertEquals(1, vm.state.value.onBoard.size)
    }

    @Test
    fun start_refused_saysWhy() = runTest(dispatcher) {
        trip = trip.copy(status = "published")
        api.onStartTrip = { throw apiError(409, "you can start a trip up to 2 hours before departure") }
        val vm = vm()
        assertFalse(vm.state.value.isLive)
        vm.start()
        runCurrent()
        assertEquals("you can start a trip up to 2 hours before departure", vm.state.value.notice)
    }

    @Test
    fun theRoad_isDrawnFromTheDriver_onceForEachStop() = runTest(dispatcher) {
        val asked = mutableListOf<LatLng>()
        api.onRoute = { fromLat, fromLng, _, _ -> asked += LatLng(fromLat, fromLng); RouteResponse(geometry = listOf(RoutePoint(1.0, 2.0))) }
        val vm = vm()
        vm.driverMoved(LatLng(9.0, 7.0))
        runCurrent()
        vm.driverMoved(LatLng(9.01, 7.0))
        vm.load()
        runCurrent()
        assertEquals(listOf(LatLng(9.0, 7.0)), asked)
        assertEquals(listOf(LatLng(1.0, 2.0)), vm.state.value.leg)
        api.onRoute = { _, _, _, _ -> throw IOException("offline") }
        vm.choose(vm.state.value.waiting.last())
        runCurrent()
        assertTrue(vm.state.value.leg.isEmpty())
        assertNull(vm.state.value.notice)
    }

    @Test
    fun realtime_onlyThisTripRefreshes() = runTest(dispatcher) {
        val vm = vm()
        change("b3") { it.copy(status = "confirmed") }
        realtime.emit(ServerEvent.PlannedTripChanged("booking.confirmed", "other"))
        runCurrent()
        assertEquals(2, vm.state.value.waiting.size)
        realtime.emit(ServerEvent.PlannedTripChanged("booking.confirmed", "t1"))
        runCurrent()
        assertEquals(3, vm.state.value.waiting.size)
    }

    @Test
    fun comingBackAfterADrop_looksAgain() = runTest(dispatcher) {
        val vm = vm()
        assertTrue(vm.state.value.connected)
        realtime.setConnected(false)
        runCurrent()
        assertFalse("riders can't see the driver while the socket is down", vm.state.value.connected)
        // Someone cancelled while the socket was down; that event is never sent again.
        change("b2") { it.copy(status = "cancelled") }
        realtime.setConnected(true)
        runCurrent()
        assertTrue(vm.state.value.connected)
        assertEquals(listOf("b1"), vm.state.value.waiting.map { it.id })
    }
}
