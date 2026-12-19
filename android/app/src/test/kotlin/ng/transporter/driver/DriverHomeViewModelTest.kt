package ng.transporter.driver

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.model.ServerEvent
import ng.transporter.model.TripStatus
import ng.transporter.network.TripsResponse
import ng.transporter.testing.FakeRealtime
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testDriverMe
import ng.transporter.testing.testOffer
import ng.transporter.testing.testTrip
import ng.transporter.testing.testTripView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class DriverHomeViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: FakeTransporterApi
    private lateinit var realtime: FakeRealtime
    private lateinit var context: Context

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = FakeTransporterApi()
        realtime = FakeRealtime(InMemorySessionStore())
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun vm() = DriverHomeViewModel(context, api, realtime)

    @Test
    fun init_loadsWhetherTheDriverIsOnline() = runTest(dispatcher) {
        api.onDriverMe = { testDriverMe(online = true) }

        val vm = vm()
        advanceUntilIdle()

        assertTrue(vm.state.value.online)
        assertNull(vm.state.value.error)
    }

    @Test
    fun init_resumesAnOpenTrip() = runTest(dispatcher) {
        api.onTrips = { TripsResponse(listOf(testTrip(id = "open-trip", status = TripStatus.IN_PROGRESS))) }

        val vm = vm()
        advanceUntilIdle()

        assertEquals("open-trip", vm.openTrip.first())
    }

    @Test
    fun goOffline_callsApi_andFlipsState() = runTest(dispatcher) {
        api.onDriverMe = { testDriverMe(online = true) }
        val vm = vm()
        advanceUntilIdle()
        var called = false
        api.onGoOffline = { called = true }

        vm.goOffline()
        advanceUntilIdle()

        assertTrue(called)
        assertFalse(vm.state.value.online)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun goOffline_failure_showsMessage() = runTest(dispatcher) {
        api.onDriverMe = { testDriverMe(online = true) }
        val vm = vm()
        advanceUntilIdle()
        api.onGoOffline = { throw java.io.IOException("offline") }

        vm.goOffline()
        advanceUntilIdle()

        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertTrue(vm.state.value.online)
    }

    @Test
    fun offerEvent_showsTheOfferWithItsCountdown() = runTest(dispatcher) {
        val vm = vm()
        advanceUntilIdle()

        realtime.emit(ServerEvent.Offer(testOffer(expiresInS = 15)))
        runCurrent()

        val offer = vm.state.value.offer
        assertNotNull(offer)
        assertEquals("t1", offer?.trip?.id)
        assertEquals(15, vm.state.value.secondsLeft)
    }

    @Test
    fun offerCountdown_ticksDownAndClearsWhenItExpires() = runTest(dispatcher) {
        val vm = vm()
        advanceUntilIdle()
        realtime.emit(ServerEvent.Offer(testOffer(expiresInS = 2)))
        runCurrent()

        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(1, vm.state.value.secondsLeft)
        assertNotNull(vm.state.value.offer)

        advanceTimeBy(1_000)
        runCurrent()
        assertNull(vm.state.value.offer)
        assertEquals(0, vm.state.value.secondsLeft)
    }

    @Test
    fun accept_acceptsTheTrip_andOpensIt() = runTest(dispatcher) {
        val vm = vm()
        advanceUntilIdle()
        realtime.emit(ServerEvent.Offer(testOffer(expiresInS = 15)))
        runCurrent()
        var accepted: String? = null
        api.onAcceptTrip = { accepted = it; testTripView() }

        vm.accept()
        advanceUntilIdle()

        assertEquals("t1", accepted)
        assertNull(vm.state.value.offer)
        assertEquals("t1", vm.openTrip.first())
    }

    @Test
    fun decline_declinesTheTrip_andClearsTheOffer() = runTest(dispatcher) {
        val vm = vm()
        advanceUntilIdle()
        realtime.emit(ServerEvent.Offer(testOffer(expiresInS = 15)))
        runCurrent()
        var declined: String? = null
        api.onDeclineTrip = { declined = it }

        vm.decline()
        advanceUntilIdle()

        assertEquals("t1", declined)
        assertNull(vm.state.value.offer)
    }

    @Test
    fun offerExpiredEvent_forTheShownOffer_clearsIt() = runTest(dispatcher) {
        val vm = vm()
        advanceUntilIdle()
        realtime.emit(ServerEvent.Offer(testOffer(expiresInS = 30)))
        runCurrent()

        realtime.emit(ServerEvent.OfferExpired("t1"))
        runCurrent()

        assertNull(vm.state.value.offer)
    }

    @Test
    fun offerExpiredEvent_forAnotherTrip_keepsTheOffer() = runTest(dispatcher) {
        val vm = vm()
        advanceUntilIdle()
        realtime.emit(ServerEvent.Offer(testOffer(expiresInS = 30)))
        runCurrent()

        realtime.emit(ServerEvent.OfferExpired("other-trip"))
        runCurrent()

        assertNotNull(vm.state.value.offer)
    }
}
