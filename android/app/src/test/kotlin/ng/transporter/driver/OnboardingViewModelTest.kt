package ng.transporter.driver

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.network.ApplyBody
import ng.transporter.network.RefreshBody
import ng.transporter.network.UpdateMeBody
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testDriverMe
import ng.transporter.testing.testSession
import ng.transporter.testing.testUser
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: FakeTransporterApi
    private lateinit var sessions: InMemorySessionStore

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = FakeTransporterApi()
        sessions = InMemorySessionStore()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun vm() = OnboardingViewModel(api, sessions)

    @Test
    fun riderAccount_seesTheApplyForm() = runTest(dispatcher) {
        sessions.save(testSession(role = "rider"))

        val vm = vm()
        advanceUntilIdle()

        assertEquals(OnboardingStep.APPLY, vm.state.value.step)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun signedOut_seesTheApplyForm() = runTest(dispatcher) {
        val vm = vm()
        advanceUntilIdle()
        assertEquals(OnboardingStep.APPLY, vm.state.value.step)
    }

    @Test
    fun approvedDriver_isAutoApproved() = runTest(dispatcher) {
        sessions.save(testSession(role = "driver"))
        api.onDriverMe = { testDriverMe(status = "approved") }

        val vm = vm()
        advanceUntilIdle()

        assertEquals(OnboardingStep.APPROVED, vm.state.value.step)
    }

    @Test
    fun pendingDriver_seesPending() = runTest(dispatcher) {
        sessions.save(testSession(role = "driver"))
        api.onDriverMe = { testDriverMe(status = "pending") }

        val vm = vm()
        advanceUntilIdle()

        assertEquals(OnboardingStep.PENDING, vm.state.value.step)
    }

    @Test
    fun suspendedDriver_seesSuspended() = runTest(dispatcher) {
        sessions.save(testSession(role = "driver"))
        api.onDriverMe = { testDriverMe(status = "suspended") }

        val vm = vm()
        advanceUntilIdle()

        assertEquals(OnboardingStep.SUSPENDED, vm.state.value.step)
    }

    @Test
    fun driverWithNoProfileYet_404_seesTheApplyForm() = runTest(dispatcher) {
        sessions.save(testSession(role = "driver"))
        api.onDriverMe = {
            throw HttpException(retrofit2.Response.error<Any>(404, "{}".toResponseBody()))
        }

        val vm = vm()
        advanceUntilIdle()

        assertEquals(OnboardingStep.APPLY, vm.state.value.step)
    }

    @Test
    fun driverMeFailure_showsMessage() = runTest(dispatcher) {
        sessions.save(testSession(role = "driver"))
        api.onDriverMe = { throw IOException("offline") }

        val vm = vm()
        advanceUntilIdle()

        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertEquals(OnboardingStep.CHECKING, vm.state.value.step)
    }

    @Test
    fun checkButtonRechecksStatus_andMovesToApproved() = runTest(dispatcher) {
        sessions.save(testSession(role = "driver"))
        var status = "pending"
        api.onDriverMe = { testDriverMe(status = status) }
        val vm = vm()
        advanceUntilIdle()
        assertEquals(OnboardingStep.PENDING, vm.state.value.step)

        status = "approved"
        vm.check()
        advanceUntilIdle()

        assertEquals(OnboardingStep.APPROVED, vm.state.value.step)
    }

    @Test
    fun update_changesFormFields() {
        val vm = vm()
        vm.update { it.copy(fullName = "Ada Obi", make = "Toyota") }
        assertEquals("Ada Obi", vm.state.value.fullName)
        assertEquals("Toyota", vm.state.value.make)
    }

    @Test
    fun submit_updatesProfileApplies_refreshesSession_andWaitsForApproval() = runTest(dispatcher) {
        sessions.save(testSession(role = "rider", refresh = "old-refresh"))
        val vm = vm()
        advanceUntilIdle()
        vm.update {
            it.copy(
                fullName = " Ada Obi ",
                phone = " +2348012345678 ",
                make = "Toyota",
                model = "Corolla",
                color = "Silver",
                plate = "ABC123",
                seats = 4,
            )
        }
        var updateBody: UpdateMeBody? = null
        var applyBody: ApplyBody? = null
        var refreshBody: RefreshBody? = null
        api.onUpdateMe = { updateBody = it; testUser() }
        api.onApplyAsDriver = { applyBody = it }
        api.onRefresh = { refreshBody = it; testSession(role = "driver", refresh = "new-refresh") }

        vm.submit()
        advanceUntilIdle()

        assertEquals(UpdateMeBody(fullName = "Ada Obi", phone = "+2348012345678"), updateBody)
        assertEquals(
            ApplyBody(vehicleMake = "Toyota", vehicleModel = "Corolla", vehicleColor = "Silver", plateNumber = "ABC123", seats = 4),
            applyBody,
        )
        assertEquals(RefreshBody("old-refresh"), refreshBody)
        assertEquals("driver", sessions.current()?.role)
        assertEquals("new-refresh", sessions.current()?.refreshToken)
        assertEquals(OnboardingStep.PENDING, vm.state.value.step)
        assertFalse(vm.state.value.loading)
        assertNull(vm.state.value.error)
    }

    @Test
    fun submit_failure_showsMessage_andStaysOnApply() = runTest(dispatcher) {
        sessions.save(testSession(role = "rider"))
        val vm = vm()
        advanceUntilIdle()
        api.onApplyAsDriver = { throw IOException("offline") }

        vm.submit()
        advanceUntilIdle()

        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertEquals(OnboardingStep.APPLY, vm.state.value.step)
        assertFalse(vm.state.value.loading)
    }
}
