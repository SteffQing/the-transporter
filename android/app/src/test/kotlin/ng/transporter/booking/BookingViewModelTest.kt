package ng.transporter.booking

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.model.PayResponse
import ng.transporter.model.ServerEvent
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

@OptIn(ExperimentalCoroutinesApi::class)
class BookingViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val api = FakeTransporterApi()
    private val realtime = FakeRealtime(InMemorySessionStore(testSession()))
    private var status = "pending"
    private var received = 0L
    private var accounts = 0

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api.onBooking = { booking(status) }
        api.onPayBooking = { accounts++; PayResponse(account(received)) }
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun vm(handle: SavedStateHandle = SavedStateHandle(mapOf("id" to "b1"))) = BookingViewModel(handle, api, realtime)

    @Test
    fun waiting_thenTheDriverApproves_andTheAccountAppears() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        assertEquals(BookingStep.WAITING, vm.state.value.step)
        assertEquals("no account is made before the driver says yes", 0, accounts)
        status = "approved"
        realtime.emit(ServerEvent.BookingChanged("booking.approved", "b1"))
        runCurrent()
        assertEquals(BookingStep.PAY, vm.state.value.step)
        assertEquals("0123456789", vm.state.value.payTo?.accountNumber)
    }

    @Test
    fun someoneElsesBooking_changesNothing() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        status = "approved"
        realtime.emit(ServerEvent.BookingChanged("booking.approved", "other"))
        runCurrent()
        assertEquals(BookingStep.WAITING, vm.state.value.step)
    }

    @Test
    fun sayingItIsSent_isNeverTakenAsPaid() = runTest(dispatcher) {
        status = "approved"
        val vm = vm()
        runCurrent()
        vm.sent()
        runCurrent()
        assertEquals(BookingStep.CHECKING, vm.state.value.step)
        status = "confirmed"
        realtime.emit(ServerEvent.PlannedTripChanged("booking.confirmed", "t1"))
        runCurrent()
        assertEquals(BookingStep.PAID, vm.state.value.step)
    }

    @Test
    fun tooLittle_asksForTheRest_thenChecksAgain() = runTest(dispatcher) {
        status = "approved"
        val vm = vm()
        runCurrent()
        vm.sent()
        received = 1_000_000
        vm.refresh(force = true)
        runCurrent()
        assertEquals(BookingStep.PART_PAID, vm.state.value.step)
        assertEquals(500_000L, vm.state.value.payTo?.missingKobo)
        vm.sent()
        runCurrent()
        assertEquals("the same money again is not news", BookingStep.CHECKING, vm.state.value.step)
    }

    @Test
    fun checking_survivesTheAppBeingClosed() = runTest(dispatcher) {
        status = "approved"
        val handle = SavedStateHandle(mapOf("id" to "b1"))
        vm(handle).also { runCurrent(); it.sent() }
        val again = vm(handle)
        runCurrent()
        assertEquals(BookingStep.CHECKING, again.state.value.step)
    }

    @Test
    fun aLostConnection_keepsWhatIsOnScreen() = runTest(dispatcher) {
        status = "approved"
        val vm = vm()
        runCurrent()
        api.onBooking = { throw IOException("offline") }
        vm.refresh()
        runCurrent()
        assertEquals(BookingStep.PAY, vm.state.value.step)
        assertNull(vm.state.value.loadError)
    }

    @Test
    fun cancelling_twice_asksOnce_andShowsHowItEnded() = runTest(dispatcher) {
        status = "confirmed"
        val vm = vm()
        runCurrent()
        var asked = 0
        api.onCancelBooking = { asked++; status = "cancelled"; throw IOException("the answer got lost") }
        vm.cancel()
        vm.cancel()
        runCurrent()
        assertEquals(1, asked)
        assertEquals(BookingStep.CANCELLED, vm.state.value.step)
        assertFalse(vm.state.value.canCancel)
        assertNull("it worked, so no error is left behind", vm.state.value.cancelError)
    }

    @Test
    fun onceTheCarHasLeft_itCannotBeCancelled() = runTest(dispatcher) {
        api.onBooking = { booking("confirmed", trip = "in_progress") }
        val vm = vm()
        runCurrent()
        assertFalse(vm.state.value.canCancel)
        api.onCancelBooking = { error("must not be called") }
        vm.cancel()
        runCurrent()
        assertTrue(vm.state.value.cancelError == null)
    }

    @Test
    fun aPaidSeat_isShared_thenStopped() = runTest(dispatcher) {
        status = "confirmed"
        val sent = mutableListOf<String>()
        val vm = vm()
        runCurrent()
        assertTrue(vm.state.value.canShare)
        vm.share { sent += it }
        runCurrent()
        assertEquals(listOf("https://example.test/share#tok"), sent)
        assertEquals("https://example.test/share#tok", vm.state.value.booking?.shareUrl)
        vm.stopSharing()
        runCurrent()
        assertNull(vm.state.value.booking?.shareUrl)
        assertFalse(vm.state.value.sharing)
    }

    @Test
    fun anUnpaidSeat_isNotShared_andAFailedShareSaysWhy() = runTest(dispatcher) {
        var asked = 0
        api.onShareTrip = { asked++; throw IOException("offline") }
        val vm = vm()
        runCurrent()
        assertFalse(vm.state.value.canShare)
        vm.share { }
        runCurrent()
        assertEquals("nothing is asked before the seat is paid", 0, asked)
        status = "confirmed"
        vm.refresh(force = true)
        runCurrent()
        val sent = mutableListOf<String>()
        vm.share { sent += it }
        runCurrent()
        assertEquals(1, asked)
        assertTrue(sent.isEmpty())
        assertTrue(vm.state.value.shareError != null)
        assertFalse(vm.state.value.sharing)
    }
}
