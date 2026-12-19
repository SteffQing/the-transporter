package ng.transporter.auth

import android.app.Activity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.model.Session
import ng.transporter.network.EmailBody
import ng.transporter.network.VerifyBody
import ng.transporter.testing.FakePasskeys
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testSession
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SignInViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: FakeTransporterApi
    private lateinit var sessions: InMemorySessionStore
    private lateinit var passkeys: FakePasskeys
    private lateinit var activity: Activity

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = FakeTransporterApi()
        sessions = InMemorySessionStore()
        passkeys = FakePasskeys(api)
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun vm() = SignInViewModel(api, sessions, passkeys)

    @Test
    fun startsOnTheEmailStep() {
        val vm = vm()
        assertEquals(SignInStep.EMAIL, vm.state.value.step)
        assertFalse(vm.state.value.loading)
        assertNull(vm.state.value.error)
    }

    @Test
    fun onEmail_trimsSpaces_andClearsError() = runTest(dispatcher) {
        api.onRequestOtp = { throw IOException("offline") }
        val vm = vm()
        vm.onEmail("ada@example.com")
        vm.sendCode()
        advanceUntilIdle()
        assertNotNull(vm.state.value.error)

        vm.onEmail("  ada@example.com  ")

        assertEquals("ada@example.com", vm.state.value.email)
        assertNull(vm.state.value.error)
    }

    @Test
    fun sendCode_requestsOtp_andMovesToTheCodeStep() = runTest(dispatcher) {
        var sent: EmailBody? = null
        api.onRequestOtp = { sent = it }
        val vm = vm()
        vm.onEmail("ada@example.com")

        vm.sendCode()
        advanceUntilIdle()

        assertEquals(EmailBody("ada@example.com"), sent)
        assertEquals(SignInStep.CODE, vm.state.value.step)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun sendCode_failure_showsMessageAndStaysOnEmail() = runTest(dispatcher) {
        api.onRequestOtp = { throw IOException("offline") }
        val vm = vm()
        vm.onEmail("ada@example.com")

        vm.sendCode()
        advanceUntilIdle()

        assertEquals(SignInStep.EMAIL, vm.state.value.step)
        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun onCode_keepsDigitsOnly_upToSix() {
        val vm = vm()
        vm.onCode("12a3456789")
        assertEquals("123456", vm.state.value.code)
    }

    @Test
    fun verify_savesSession_andOffersToAddAPasskey() = runTest(dispatcher) {
        val session = testSession(access = "a", refresh = "r", role = "driver")
        var verified: VerifyBody? = null
        api.onVerifyOtp = { verified = it; session }
        val vm = vm()
        vm.onEmail("ada@example.com")
        vm.onCode("123456")

        vm.verify()
        advanceUntilIdle()

        assertEquals(VerifyBody("ada@example.com", "123456"), verified)
        assertEquals(session, sessions.current())
        assertEquals(SignInStep.OFFER_PASSKEY, vm.state.value.step)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun verify_failure_showsMessageAndStaysOnCodeStep() = runTest(dispatcher) {
        val vm = vm()
        vm.onEmail("ada@example.com")
        vm.sendCode()
        advanceUntilIdle()
        assertEquals(SignInStep.CODE, vm.state.value.step)
        api.onVerifyOtp = { throw IOException("offline") }
        vm.onCode("123456")

        vm.verify()
        advanceUntilIdle()

        assertEquals(SignInStep.CODE, vm.state.value.step)
        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertNull(sessions.current())
    }

    @Test
    fun skipPasskey_finishesSignIn() {
        val vm = vm()
        vm.verify()
        vm.skipPasskey()
        assertEquals(SignInStep.DONE, vm.state.value.step)
    }

    @Test
    fun addPasskey_createsOne_andFinishes() = runTest(dispatcher) {
        var created = false
        passkeys.onCreate = { created = true; true }
        val vm = vm()
        vm.verify()
        advanceUntilIdle()

        vm.addPasskey(activity)
        advanceUntilIdle()

        assertTrue(created)
        assertEquals(SignInStep.DONE, vm.state.value.step)
    }

    @Test
    fun addPasskey_failure_showsItsMessage() = runTest(dispatcher) {
        passkeys.onCreate = { throw PasskeyException("Passkey not supported here") }
        val vm = vm()
        vm.onEmail("ada@example.com")
        vm.onCode("123456")
        vm.verify()
        advanceUntilIdle()

        vm.addPasskey(activity)
        advanceUntilIdle()

        assertEquals("Passkey not supported here", vm.state.value.error)
        assertEquals(SignInStep.OFFER_PASSKEY, vm.state.value.step)
    }

    @Test
    fun signInWithPasskey_savesSession_andFinishes() = runTest(dispatcher) {
        val session = testSession(access = "pk-access")
        passkeys.onSignIn = { session }
        val vm = vm()

        vm.signInWithPasskey(activity)
        advanceUntilIdle()

        assertEquals(session, sessions.current())
        assertEquals(SignInStep.DONE, vm.state.value.step)
    }

    @Test
    fun signInWithPasskey_whenUserCancels_staysOnEmailWithoutError() = runTest(dispatcher) {
        passkeys.onSignIn = { null }
        val vm = vm()

        vm.signInWithPasskey(activity)
        advanceUntilIdle()

        assertEquals(SignInStep.EMAIL, vm.state.value.step)
        assertNull(vm.state.value.error)
        assertNull(sessions.current())
    }

    @Test
    fun signInWithPasskey_failure_showsItsMessage() = runTest(dispatcher) {
        passkeys.onSignIn = { throw PasskeyException("No passkey on this phone yet.") }
        val vm = vm()

        vm.signInWithPasskey(activity)
        advanceUntilIdle()

        assertEquals("No passkey on this phone yet.", vm.state.value.error)
        assertEquals(SignInStep.EMAIL, vm.state.value.step)
    }

    @Test
    fun changeEmail_returnsToEmailStep_andClearsCode() = runTest(dispatcher) {
        val vm = vm()
        vm.onEmail("ada@example.com")
        vm.sendCode()
        advanceUntilIdle()
        vm.onCode("123456")

        vm.changeEmail()

        assertEquals(SignInStep.EMAIL, vm.state.value.step)
        assertEquals("", vm.state.value.code)
    }
}
