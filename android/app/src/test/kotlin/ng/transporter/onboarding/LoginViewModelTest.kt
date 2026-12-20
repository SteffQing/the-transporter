package ng.transporter.onboarding

import android.app.Activity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.auth.PasskeyException
import ng.transporter.network.EmailBody
import ng.transporter.testing.FakePasskeys
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testSession
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class LoginViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: FakeTransporterApi
    private lateinit var sessions: InMemorySessionStore
    private lateinit var passkeys: FakePasskeys
    private lateinit var draft: OnboardingDraft
    private lateinit var activity: Activity

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = FakeTransporterApi()
        sessions = InMemorySessionStore()
        passkeys = FakePasskeys(api)
        draft = OnboardingDraft()
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun vm() = LoginViewModel(api, sessions, passkeys, draft)

    @Test
    fun passkeySignIn_rider_savesSession_andGoesToRiderHome() = runTest(dispatcher) {
        val session = testSession(role = "rider")
        passkeys.onSignIn = { session }
        val vm = vm()

        vm.signInWithPasskey(activity)
        runCurrent()

        assertEquals(session, sessions.current())
        assertEquals(Routes.RIDER_HOME, vm.navigate.first())
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun passkeySignIn_driver_goesToDriverHome() = runTest(dispatcher) {
        passkeys.onSignIn = { testSession(role = "driver") }
        val vm = vm()
        vm.signInWithPasskey(activity)
        runCurrent()
        assertEquals(Routes.DRIVER_HOME, vm.navigate.first())
    }

    @Test
    fun passkeySignIn_cancelledByUser_staysSilently() = runTest(dispatcher) {
        passkeys.onSignIn = { null }
        val vm = vm()
        vm.signInWithPasskey(activity)
        runCurrent()
        assertNull(vm.state.value.error)
        assertNull(sessions.current())
        assertFalse(vm.state.value.passkeyLoading)
    }

    @Test
    fun passkeySignIn_noPasskey_showsGuidanceMessage() = runTest(dispatcher) {
        passkeys.onSignIn = { throw PasskeyException("No passkey on this phone yet. Sign in with email, then add one.") }
        val vm = vm()
        vm.signInWithPasskey(activity)
        runCurrent()
        assertEquals("No passkey on this phone yet. Sign in with email, then add one.", vm.state.value.error)
        assertNull(sessions.current())
    }

    @Test
    fun passkeySignIn_networkFailure_showsMessage() = runTest(dispatcher) {
        passkeys.onSignIn = { throw IOException("offline") }
        val vm = vm()
        vm.signInWithPasskey(activity)
        runCurrent()
        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
    }

    @Test
    fun sendCode_needsAValidEmail() = runTest(dispatcher) {
        var called = false
        api.onRequestOtp = { called = true }
        val vm = vm()
        vm.onEmail("nope")
        assertFalse(vm.state.value.canSendCode)
        vm.sendCode()
        runCurrent()
        assertFalse(called)
    }

    @Test
    fun sendCode_success_storesEmail_andOpensTheCodeScreen() = runTest(dispatcher) {
        var sentTo: EmailBody? = null
        api.onRequestOtp = { sentTo = it }
        val vm = vm()
        vm.onEmail("  tunde@example.com ")
        vm.sendCode()
        runCurrent()

        assertEquals(EmailBody("tunde@example.com"), sentTo)
        assertEquals("tunde@example.com", draft.email)
        assertEquals(Routes.code(Routes.MODE_LOGIN), vm.navigate.first())
        assertFalse(vm.state.value.codeLoading)
    }

    @Test
    fun sendCode_failure_showsMessage_andStays() = runTest(dispatcher) {
        api.onRequestOtp = { throw IOException("offline") }
        val vm = vm()
        vm.onEmail("tunde@example.com")
        vm.sendCode()
        runCurrent()
        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertEquals("", draft.email)
    }

    @Test
    fun onEmail_trims_andClearsError() = runTest(dispatcher) {
        api.onRequestOtp = { throw IOException("offline") }
        val vm = vm()
        vm.onEmail("tunde@example.com")
        vm.sendCode()
        runCurrent()
        vm.onEmail("  tunde@example.com  ")
        assertEquals("tunde@example.com", vm.state.value.email)
        assertNull(vm.state.value.error)
    }
}
