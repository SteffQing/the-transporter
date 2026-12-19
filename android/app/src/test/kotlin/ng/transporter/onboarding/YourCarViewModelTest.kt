package ng.transporter.onboarding

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.network.ApplyBody
import ng.transporter.network.RefreshBody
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
class YourCarViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: FakeTransporterApi
    private lateinit var sessions: InMemorySessionStore

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = FakeTransporterApi()
        sessions = InMemorySessionStore(testSession(refresh = "refresh-1"))
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun vm() = YourCarViewModel(api, sessions)

    private fun YourCarViewModel.fillValid() {
        onMake(" Toyota ")
        onModel(" Corolla ")
        onColor(" Silver ")
        onPlate("abc123")
        onSeats("4")
    }

    @Test
    fun plate_isUppercased_andSeatsKeepDigitsOnly() {
        val vm = vm()
        vm.onPlate("abc-123")
        assertEquals("ABC-123", vm.state.value.plate)
        vm.onSeats("4a5")
        assertEquals("45", vm.state.value.seats)
    }

    @Test
    fun continueNeedsMakeModelPlateAndSeatsOneToFourteen() {
        val vm = vm()
        assertFalse(vm.state.value.canContinue)
        vm.fillValid()
        assertTrue(vm.state.value.canContinue)

        vm.onSeats("0")
        assertFalse(vm.state.value.canContinue)
        vm.onSeats("15")
        assertFalse(vm.state.value.canContinue)
        vm.onSeats("14")
        assertTrue(vm.state.value.canContinue)
        vm.onPlate("  ")
        assertFalse(vm.state.value.canContinue)
    }

    @Test
    fun submit_applies_refreshesSession_andEmitsDone() = runTest(dispatcher) {
        var applyBody: ApplyBody? = null
        var refreshed: RefreshBody? = null
        api.onApplyAsDriver = { applyBody = it }
        api.onRefresh = { refreshed = it; testSession(access = "driver-access", refresh = "refresh-2", role = "driver") }
        val vm = vm()
        vm.fillValid()

        vm.submit()
        runCurrent()

        assertEquals(
            ApplyBody(vehicleMake = "Toyota", vehicleModel = "Corolla", vehicleColor = "Silver", plateNumber = "ABC123", seats = 4),
            applyBody,
        )
        assertEquals(RefreshBody("refresh-1"), refreshed)
        assertEquals("driver", sessions.current()?.role)
        assertEquals("driver-access", sessions.current()?.accessToken)
        assertFalse(vm.state.value.loading)
        vm.done.first()
    }

    @Test
    fun submit_failure_showsMessage_andDoesNotRefresh() = runTest(dispatcher) {
        var refreshed = false
        api.onApplyAsDriver = { throw IOException("offline") }
        api.onRefresh = { refreshed = true; testSession() }
        val vm = vm()
        vm.fillValid()

        vm.submit()
        runCurrent()

        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertFalse(refreshed)
        assertEquals("rider", sessions.current()?.role)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun submit_invalidForm_doesNothing() = runTest(dispatcher) {
        var called = false
        api.onApplyAsDriver = { called = true }
        val vm = vm()
        vm.onMake("Toyota")
        vm.submit()
        runCurrent()
        assertFalse(called)
        assertNull(vm.state.value.error)
    }
}
