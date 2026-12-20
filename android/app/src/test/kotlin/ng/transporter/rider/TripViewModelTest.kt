package ng.transporter.rider

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.model.LatLng
import ng.transporter.model.ServerEvent
import ng.transporter.model.TripStatus
import ng.transporter.network.CancelBody
import ng.transporter.network.PointsResponse
import ng.transporter.testing.FakeRealtime
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testPoint
import ng.transporter.testing.testTrip
import ng.transporter.testing.testTripView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class TripViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: FakeTransporterApi
    private lateinit var realtime: FakeRealtime

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = FakeTransporterApi()
        realtime = FakeRealtime(InMemorySessionStore())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun vm() = TripViewModel(SavedStateHandle(mapOf("id" to "t1")), api, realtime)

    @Test
    fun load_resolvesStops_andDriverLocation() = runTest(dispatcher) {
        api.onTrip = { testTripView(id = "t1", pickupPointId = 1, dropoffPointId = 2, driverLocation = LatLng(7.8, 6.74)) }
        api.onPickupPoints = { PointsResponse(listOf(testPoint(1, "Ganaja"), testPoint(2, "Felele"))) }

        val vm = vm()
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals("t1", s.trip?.id)
        assertEquals("Ganaja", s.pickup?.name)
        assertEquals("Felele", s.dropoff?.name)
        assertEquals(LatLng(7.8, 6.74), s.driverLocation)
        assertNull(s.error)
    }

    @Test
    fun load_failure_showsMessage() = runTest(dispatcher) {
        api.onTrip = { throw IOException("offline") }

        val vm = vm()
        advanceUntilIdle()

        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
    }

    @Test
    fun cancel_callsApi_andReloadsTheTrip() = runTest(dispatcher) {
        var cancelArgs: Pair<String, CancelBody>? = null
        var tripCalls = 0
        api.onTrip = {
            tripCalls++
            if (tripCalls == 1) testTripView(status = TripStatus.MATCHED)
            else testTripView(status = TripStatus.CANCELLED, cancelReason = "changed plans")
        }
        api.onCancelTrip = { id, body -> cancelArgs = id to body; testTrip(id = id, status = TripStatus.CANCELLED) }

        val vm = vm()
        advanceUntilIdle()

        vm.cancel()
        advanceUntilIdle()

        assertEquals("t1" to CancelBody(reason = ""), cancelArgs)
        assertEquals(2, tripCalls)
        assertEquals(TripStatus.CANCELLED, vm.state.value.trip?.status)
        assertEquals("changed plans", vm.state.value.trip?.cancelReason)
    }

    @Test
    fun cancel_failure_showsMessage() = runTest(dispatcher) {
        api.onCancelTrip = { _, _ -> throw IOException("offline") }

        val vm = vm()
        advanceUntilIdle()

        vm.cancel()
        advanceUntilIdle()

        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
    }

    @Test
    fun driverLocationEvent_updatesTheMapMarker() = runTest(dispatcher) {
        val vm = vm()
        advanceUntilIdle()

        realtime.emit(ServerEvent.DriverLocation(LatLng(7.9, 6.8)))
        advanceUntilIdle()

        assertEquals(LatLng(7.9, 6.8), vm.state.value.driverLocation)
    }

    @Test
    fun tripUpdatedEvent_forThisTrip_reloadsIt() = runTest(dispatcher) {
        var tripCalls = 0
        api.onTrip = {
            tripCalls++
            testTripView(id = "t1", status = if (tripCalls == 1) TripStatus.MATCHED else TripStatus.IN_PROGRESS)
        }
        val vm = vm()
        advanceUntilIdle()
        assertEquals(1, tripCalls)

        realtime.emit(ServerEvent.TripUpdated("trip.started", testTripView(id = "t1", status = TripStatus.IN_PROGRESS)))
        advanceUntilIdle()

        assertEquals(2, tripCalls)
        assertEquals(TripStatus.IN_PROGRESS, vm.state.value.trip?.status)
    }

    @Test
    fun tripUpdatedEvent_forAnotherTrip_isIgnored() = runTest(dispatcher) {
        var tripCalls = 0
        api.onTrip = { tripCalls++; testTripView(id = "t1") }
        val vm = vm()
        advanceUntilIdle()

        realtime.emit(ServerEvent.TripUpdated("trip.started", testTripView(id = "other-trip", status = TripStatus.IN_PROGRESS)))
        advanceUntilIdle()

        assertEquals(1, tripCalls)
    }
}
