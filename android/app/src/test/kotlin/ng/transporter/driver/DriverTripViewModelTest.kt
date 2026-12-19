package ng.transporter.driver

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class DriverTripViewModelTest {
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

    private fun vm() = DriverTripViewModel(SavedStateHandle(mapOf("id" to "t1")), api, realtime)

    @Test
    fun load_resolvesPickupAndDropoff() = runTest(dispatcher) {
        api.onTrip = { testTripView(id = "t1", pickupPointId = 1, dropoffPointId = 2) }
        api.onPickupPoints = { PointsResponse(listOf(testPoint(1, "Ganaja"), testPoint(2, "Felele"))) }

        val vm = vm()
        advanceUntilIdle()

        assertEquals("Ganaja", vm.state.value.pickup?.name)
        assertEquals("Felele", vm.state.value.dropoff?.name)
        assertNull(vm.state.value.error)
    }

    @Test
    fun next_whenMatched_reportsArrived() = runTest(dispatcher) {
        api.onTrip = { testTripView(status = TripStatus.MATCHED) }
        var arrivedFor: String? = null
        api.onArrived = { arrivedFor = it; testTrip(id = it, status = TripStatus.DRIVER_ARRIVED) }
        val vm = vm()
        advanceUntilIdle()

        vm.next()
        advanceUntilIdle()

        assertEquals("t1", arrivedFor)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun next_whenDriverArrived_startsTrip() = runTest(dispatcher) {
        api.onTrip = { testTripView(status = TripStatus.DRIVER_ARRIVED) }
        var startedFor: String? = null
        api.onStartTrip = { startedFor = it; testTrip(id = it, status = TripStatus.IN_PROGRESS) }
        val vm = vm()
        advanceUntilIdle()

        vm.next()
        advanceUntilIdle()

        assertEquals("t1", startedFor)
    }

    @Test
    fun next_whenInProgress_completesTrip() = runTest(dispatcher) {
        api.onTrip = { testTripView(status = TripStatus.IN_PROGRESS) }
        var completedFor: String? = null
        api.onCompleteTrip = { completedFor = it; testTrip(id = it, status = TripStatus.COMPLETED) }
        val vm = vm()
        advanceUntilIdle()

        vm.next()
        advanceUntilIdle()

        assertEquals("t1", completedFor)
    }

    @Test
    fun next_whenAlreadyFinished_doesNothing() = runTest(dispatcher) {
        var called = false
        api.onTrip = { testTripView(status = TripStatus.COMPLETED) }
        api.onArrived = { called = true; testTrip() }
        api.onStartTrip = { called = true; testTrip() }
        api.onCompleteTrip = { called = true; testTrip() }
        val vm = vm()
        advanceUntilIdle()

        vm.next()
        advanceUntilIdle()

        assertFalse(called)
    }

    @Test
    fun cancel_sendsTheReason() = runTest(dispatcher) {
        var cancelArgs: Pair<String, CancelBody>? = null
        api.onCancelTrip = { id, body -> cancelArgs = id to body; testTrip(id = id, status = TripStatus.CANCELLED) }
        val vm = vm()
        advanceUntilIdle()

        vm.cancel("rider no-show")
        advanceUntilIdle()

        assertEquals("t1" to CancelBody("rider no-show"), cancelArgs)
    }

    @Test
    fun actionFailure_showsMessage() = runTest(dispatcher) {
        api.onTrip = { testTripView(status = TripStatus.MATCHED) }
        api.onArrived = { throw IOException("offline") }
        val vm = vm()
        advanceUntilIdle()

        vm.next()
        advanceUntilIdle()

        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun tripUpdatedEvent_forThisTrip_reloads() = runTest(dispatcher) {
        var tripCalls = 0
        api.onTrip = { tripCalls++; testTripView(id = "t1") }
        val vm = vm()
        advanceUntilIdle()

        realtime.emit(ServerEvent.TripUpdated("trip.cancelled", testTripView(id = "t1", status = TripStatus.CANCELLED)))
        advanceUntilIdle()

        assertEquals(2, tripCalls)
    }
}
