package ng.transporter.booking

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.model.FixState
import ng.transporter.model.LatLng
import ng.transporter.model.LiveLocation
import ng.transporter.model.ServerEvent
import ng.transporter.model.TripDetail
import ng.transporter.model.fixState
import ng.transporter.network.WallClock
import ng.transporter.testing.FakeRealtime
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testSession
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.Instant

/** The driver's position on a passenger's booking while the trip is on the road. */
@OptIn(ExperimentalCoroutinesApi::class)
class BookingViewModelLiveTest {
    private val dispatcher = StandardTestDispatcher()
    private val api = FakeTransporterApi()
    private val realtime = FakeRealtime(InMemorySessionStore(testSession()))
    private var now = NOW.toEpochMilli()
    private var trip = "in_progress"
    private var serverAt: String? = Instant.ofEpochMilli(now - 20_000).toString()
    private var bookingCalls = 0
    private var liveCalls = 0

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api.onBooking = { bookingCalls++; booking("confirmed", trip = trip) }
        api.onLiveTrip = { id ->
            liveCalls++
            TripDetail(id = id, status = trip, location = serverAt?.let { LiveLocation(9.0, 7.4, it) })
        }
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun vm() = BookingViewModel(SavedStateHandle(mapOf("id" to "b1")), api, realtime, WallClock { now })

    private fun located(lat: Double, lng: Double, at: Instant? = Instant.ofEpochMilli(now)) =
        ServerEvent.TripLocation("t1", LatLng(lat, lng), at)

    @Test
    fun onTheRoad_showsTheServersLastPosition_withItsAge() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        val s = vm.state.value
        assertTrue(s.riding)
        assertEquals(LatLng(9.0, 7.4), s.driverFix?.position)
        assertEquals(now - 20_000, s.driverFix?.atMs)
        assertEquals(FixState.LIVE, fixState(s.driverFix, now, s.connected))
    }

    @Test
    fun beforeTheTripStarts_nothingIsAskedOrShown() = runTest(dispatcher) {
        trip = "published"
        val vm = vm()
        runCurrent()
        realtime.emit(located(9.1, 7.5))
        runCurrent()
        assertFalse(vm.state.value.riding)
        assertEquals(0, liveCalls)
        assertNull(vm.state.value.driverFix)
    }

    @Test
    fun noPositionYet_staysEmpty_notAGuess() = runTest(dispatcher) {
        serverAt = null
        val vm = vm()
        runCurrent()
        assertNull(vm.state.value.driverFix)
        assertEquals(FixState.NONE, fixState(vm.state.value.driverFix, now))
    }

    @Test
    fun socketPositions_moveThePin_andOlderOnesFromRestDontPullItBack() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        now += 5_000
        realtime.emit(located(9.2, 7.6))
        runCurrent()
        assertEquals(LatLng(9.2, 7.6), vm.state.value.driverFix?.position)
        assertEquals(now, vm.state.value.driverFix?.atMs)
        vm.refresh(force = true) // the server still has the older point
        runCurrent()
        assertEquals(LatLng(9.2, 7.6), vm.state.value.driverFix?.position)
    }

    @Test
    fun anotherTripsPosition_isIgnored() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        realtime.emit(ServerEvent.TripLocation("other", LatLng(1.0, 1.0), Instant.ofEpochMilli(now)))
        runCurrent()
        assertEquals(LatLng(9.0, 7.4), vm.state.value.driverFix?.position)
    }

    @Test
    fun updatesStopping_makeThePinStale_thenLost_withoutAnythingNew() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        realtime.emit(located(9.2, 7.6))
        runCurrent()
        val fix = vm.state.value.driverFix
        assertEquals(FixState.LIVE, fixState(fix, now + 30_000))
        assertEquals(FixState.STALE, fixState(fix, now + 61_000))
        assertEquals(FixState.LOST, fixState(fix, now + 5 * 60_000L + 1))
    }

    @Test
    fun aDroppedSocket_marksThePositionNotLive_andComingBackLooksAgain() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        realtime.setConnected(false)
        runCurrent()
        assertFalse(vm.state.value.connected)
        assertEquals("a fresh point is still not live while disconnected", FixState.STALE, fixState(vm.state.value.driverFix, now, false))
        val asked = bookingCalls to liveCalls
        // Back after 90 s; the server has a newer point by then.
        now += 90_000
        serverAt = Instant.ofEpochMilli(now - 2_000).toString()
        realtime.setConnected(true)
        runCurrent()
        assertTrue(vm.state.value.connected)
        assertEquals(asked.first + 1, bookingCalls)
        assertEquals(asked.second + 1, liveCalls)
        assertEquals(now - 2_000, vm.state.value.driverFix?.atMs)
        assertEquals(FixState.LIVE, fixState(vm.state.value.driverFix, now, vm.state.value.connected))
    }

    @Test
    fun aFailedLook_keepsTheLastPosition() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        api.onLiveTrip = { throw IOException("offline") }
        vm.refresh(force = true)
        runCurrent()
        assertEquals(LatLng(9.0, 7.4), vm.state.value.driverFix?.position)
    }

    @Test
    fun theTripEnding_clearsThePosition() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        trip = "completed"
        realtime.emit(ServerEvent.PlannedTripChanged("trip.completed", "t1"))
        runCurrent()
        assertFalse(vm.state.value.riding)
        assertNull(vm.state.value.driverFix)
    }
}
