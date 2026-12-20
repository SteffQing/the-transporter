package ng.transporter.onboarding

import android.app.Activity
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.auth.PasskeyException
import ng.transporter.testing.FakePasskeys
import ng.transporter.testing.FakeTransporterApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PasskeyOfferViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var passkeys: FakePasskeys
    private lateinit var activity: Activity

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        passkeys = FakePasskeys(FakeTransporterApi())
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun vm(next: String = Routes.NEXT_DONE_RIDER) =
        PasskeyOfferViewModel(SavedStateHandle(mapOf("next" to next)), passkeys)

    @Test
    fun notNow_continuesToTheNextScreen() = runTest(dispatcher) {
        val vm = vm(Routes.NEXT_DONE_RIDER)
        vm.skip()
        assertEquals(Routes.DONE_RIDER, vm.navigate.first())
    }

    @Test
    fun notNow_forTheDriverNextKey_goesToIdCheck() = runTest(dispatcher) {
        val vm = vm(Routes.NEXT_DRIVER_ID)
        vm.skip()
        assertEquals(Routes.DRIVER_ID, vm.navigate.first())
    }

    @Test
    fun addPasskey_success_continues() = runTest(dispatcher) {
        var created = false
        passkeys.onCreate = { created = true; true }
        val vm = vm(Routes.NEXT_RIDER_HOME)
        vm.addPasskey(activity)
        runCurrent()
        assertEquals(true, created)
        assertEquals(Routes.RIDER_HOME, vm.navigate.first())
    }

    @Test
    fun addPasskey_userBacksOut_staysWithoutError() = runTest(dispatcher) {
        passkeys.onCreate = { false }
        val vm = vm()
        vm.addPasskey(activity)
        runCurrent()
        assertNull(vm.state.value.error)
        assertFalse(vm.state.value.adding)
    }

    @Test
    fun addPasskey_failure_showsItsMessage_andAllowsNotNow() = runTest(dispatcher) {
        passkeys.onCreate = { throw PasskeyException("Passkey not supported here") }
        val vm = vm(Routes.NEXT_DONE_RIDER)
        vm.addPasskey(activity)
        runCurrent()
        assertEquals("Passkey not supported here", vm.state.value.error)
        assertFalse(vm.state.value.adding)

        vm.skip()
        assertEquals(Routes.DONE_RIDER, vm.navigate.first())
    }

    @Test
    fun notNow_whileTheSystemSheetIsStuck_cancelsIt_andContinues() = runTest(dispatcher) {
        val stuck = CompletableDeferred<Boolean>()
        passkeys.onCreate = { stuck.await() }
        val vm = vm(Routes.NEXT_DONE_RIDER)
        vm.addPasskey(activity)
        runCurrent()
        assertTrue(vm.state.value.adding)

        vm.skip()
        runCurrent()
        assertEquals(Routes.DONE_RIDER, vm.navigate.first())
        assertFalse(vm.state.value.adding)
        stuck.cancel()
    }
}
