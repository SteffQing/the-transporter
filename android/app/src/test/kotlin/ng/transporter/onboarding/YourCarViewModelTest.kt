package ng.transporter.onboarding

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.model.DriverMe
import ng.transporter.model.DriverProfile
import ng.transporter.network.ApplyBody
import ng.transporter.network.RefreshBody
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.apiError
import ng.transporter.testing.testDriverMe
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
    }

    @Test
    fun plate_isUppercased_andTheRestIsNeeded() {
        val vm = vm()
        assertFalse(vm.state.value.canContinue)
        vm.fillValid()
        assertEquals("ABC123", vm.state.value.plate)
        assertTrue(vm.state.value.canContinue)
        vm.onPlate("  ")
        assertFalse(vm.state.value.canContinue)
    }

    @Test
    fun seats_startFull_andStopAtTheLimitOfTheType() {
        val vm = vm()
        assertEquals(4, vm.state.value.seats)
        vm.onSeats(5)
        assertEquals(4, vm.state.value.seats)
        listOf(VehicleType.SUV to 7, VehicleType.MINIBUS to 18, VehicleType.BUS to 60).forEach { (type, seats) ->
            vm.onType(type)
            assertEquals(seats, vm.state.value.seats)
        }
        vm.onSeats(0)
        assertEquals(1, vm.state.value.seats)
        vm.onType(VehicleType.BUS) // tapping the same one again keeps the seats
        assertEquals(1, vm.state.value.seats)
        vm.onType(VehicleType.CAR)
        assertEquals(4, vm.state.value.seats)
    }

    @Test
    fun aRefusal_isShownInTheServersWords() = runTest(dispatcher) {
        api.onApplyAsDriver = { throw apiError(400, "a car carries at most 4 passengers") }
        val vm = vm()
        vm.fillValid()
        vm.submit()
        runCurrent()
        assertEquals("a car carries at most 4 passengers", vm.state.value.error)
        assertFalse(vm.state.value.loading)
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
            ApplyBody(vehicleMake = "Toyota", vehicleModel = "Corolla", vehicleColor = "Silver", plateNumber = "ABC123", seats = 4, vehicleType = "car"),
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
    fun prefill_fillsTheFormFromTheDriversOwnCar() = runTest(dispatcher) {
        api.onDriverMe = {
            DriverMe(
                DriverProfile(
                    userId = "u1", status = "approved", vehicleMake = "Toyota", vehicleModel = "Hiace",
                    vehicleColor = "White", plateNumber = "abc123aa", seats = 14, vehicleType = "minibus",
                ),
            )
        }
        val vm = vm()
        vm.prefill()
        assertTrue(vm.state.value.prefilling)
        assertFalse(vm.state.value.canContinue)
        runCurrent()
        val s = vm.state.value
        assertFalse(s.prefilling)
        assertEquals("Toyota", s.make)
        assertEquals("Hiace", s.model)
        assertEquals("White", s.color)
        assertEquals("ABC123AA", s.plate)
        assertEquals(VehicleType.MINIBUS, s.type)
        assertEquals(14, s.seats)
        assertTrue(s.canContinue)
    }

    @Test
    fun prefill_ofAnUnknownType_startsAsACar_withSeatsInsideTheLimit() = runTest(dispatcher) {
        api.onDriverMe = { testDriverMe() }
        val vm = vm()
        vm.prefill()
        runCurrent()
        assertEquals(VehicleType.CAR, vm.state.value.type)
        assertEquals(4, vm.state.value.seats)
    }

    @Test
    fun prefill_failure_showsTheMessage_andLeavesTheFormToFill() = runTest(dispatcher) {
        api.onDriverMe = { throw IOException("offline") }
        val vm = vm()
        vm.prefill()
        runCurrent()
        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertFalse(vm.state.value.prefilling)
        assertEquals("", vm.state.value.make)
    }

    @Test
    fun savingAnEditedCar_sendsTheSameApplyAgain() = runTest(dispatcher) {
        var applyBody: ApplyBody? = null
        api.onApplyAsDriver = { applyBody = it }
        api.onDriverMe = { testDriverMe() }
        val vm = vm()
        vm.prefill()
        runCurrent()
        vm.onColor("Black")
        vm.submit()
        runCurrent()
        assertEquals(
            ApplyBody(vehicleMake = "Toyota", vehicleModel = "Corolla", vehicleColor = "Black", plateNumber = "ABC123", seats = 4, vehicleType = "car"),
            applyBody,
        )
        vm.done.first()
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
