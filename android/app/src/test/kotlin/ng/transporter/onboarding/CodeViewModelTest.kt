package ng.transporter.onboarding

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.network.ConsentBody
import ng.transporter.network.EmailBody
import ng.transporter.network.PasskeyInfo
import ng.transporter.network.PasskeysResponse
import ng.transporter.network.UpdateMeBody
import ng.transporter.network.VerifyBody
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testLegalDocument
import ng.transporter.testing.testSession
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class CodeViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: FakeTransporterApi
    private lateinit var sessions: InMemorySessionStore
    private lateinit var draft: OnboardingDraft

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = FakeTransporterApi()
        sessions = InMemorySessionStore()
        draft = OnboardingDraft().apply {
            role = "rider"
            fullName = "Tunde Masoyinbo"
            phone = "+2348031234567"
            email = "tunde@example.com"
            privacyVersion = "2026-11-14"
        }
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun vm(mode: String = Routes.MODE_SIGNUP) =
        CodeViewModel(SavedStateHandle(mapOf("mode" to mode)), api, sessions, draft)

    private fun enterCode(vm: CodeViewModel, code: String = "123456") {
        vm.onCode(code)
    }

    @Test
    fun startsWithAFullResendCountdown() = runTest(dispatcher) {
        val vm = vm()
        assertEquals(60, vm.state.value.secondsLeft)
        assertFalse(vm.state.value.canResend)

        advanceTimeBy(59_000)
        runCurrent()
        assertEquals(1, vm.state.value.secondsLeft)
        assertFalse(vm.state.value.canResend)

        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(0, vm.state.value.secondsLeft)
        assertTrue(vm.state.value.canResend)
    }

    @Test
    fun onCode_keepsDigitsOnlyUpToSix_andClearsWrongCode() = runTest(dispatcher) {
        api.onVerifyOtp = { throw http401() }
        val vm = vm()
        enterCode(vm, "123456")
        runCurrent()
        assertTrue(vm.state.value.wrongCode)

        vm.onCode("12a3456789")

        assertEquals("123456", vm.state.value.code)
        assertFalse(vm.state.value.wrongCode)
        assertNull(vm.state.value.error)
    }

    @Test
    fun theSixthDigit_sendsTheCode_onlyOnce() = runTest(dispatcher) {
        var calls = 0
        api.onVerifyOtp = { calls++; testSession(role = "rider") }
        val vm = vm()
        enterCode(vm)
        vm.verify()
        runCurrent()
        vm.onCode("123456")
        runCurrent()
        assertEquals(1, calls)
    }

    @Test
    fun verifyWithFewerThanSixDigits_doesNothing() = runTest(dispatcher) {
        var called = false
        api.onVerifyOtp = { called = true; testSession() }
        val vm = vm()
        enterCode(vm, "12345")
        assertFalse(vm.state.value.canVerify)

        vm.verify()
        runCurrent()

        assertFalse(called)
    }

    @Test
    fun verifySignupRider_savesProfileAndConsent_andGoesToPasskeyOfferThenWelcome() = runTest(dispatcher) {
        val session = testSession(role = "rider")
        var verified: VerifyBody? = null
        var updated: UpdateMeBody? = null
        val consents = mutableListOf<ConsentBody>()
        api.onVerifyOtp = { verified = it; session }
        api.onUpdateMe = { updated = it; ng.transporter.testing.testUser() }
        api.onAcceptConsent = { consents += it }
        val vm = vm()

        enterCode(vm)
        runCurrent()

        assertEquals(VerifyBody("tunde@example.com", "123456"), verified)
        assertEquals(session, sessions.current())
        assertEquals(UpdateMeBody(fullName = "Tunde Masoyinbo", phone = "+2348031234567"), updated)
        assertEquals(listOf(ConsentBody("privacy_notice", "2026-11-14")), consents)
        assertEquals(Routes.passkeyOffer(Routes.NEXT_WELCOME), vm.navigate.first())
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun verifySignupDriver_goesToIdCheckAfterPasskeyOffer() = runTest(dispatcher) {
        draft.role = "driver"
        api.onVerifyOtp = { testSession(role = "driver") }
        val vm = vm()
        enterCode(vm)
        runCurrent()
        assertEquals(Routes.passkeyOffer(Routes.NEXT_DRIVER_ID), vm.navigate.first())
    }

    @Test
    fun verify_whenAccountAlreadyHasAPasskey_skipsTheOffer() = runTest(dispatcher) {
        api.onVerifyOtp = { testSession(role = "rider") }
        api.onPasskeys = { PasskeysResponse(listOf(PasskeyInfo(1, "Pixel"))) }
        val vm = vm()
        enterCode(vm)
        runCurrent()
        assertEquals(Routes.WELCOME, vm.navigate.first())
    }

    @Test
    fun verifyLogin_rider_withPasskey_goesStraightHome_withoutProfileUpdate() = runTest(dispatcher) {
        var updated = false
        api.onVerifyOtp = { testSession(role = "rider") }
        api.onPasskeys = { PasskeysResponse(listOf(PasskeyInfo(1, "Pixel"))) }
        api.onUpdateMe = { updated = true; ng.transporter.testing.testUser() }
        val vm = vm(Routes.MODE_LOGIN)
        enterCode(vm)
        runCurrent()
        assertEquals(Routes.RIDER_HOME, vm.navigate.first())
        assertFalse(updated)
    }

    @Test
    fun verifyLogin_driver_goesToDriverHome() = runTest(dispatcher) {
        api.onVerifyOtp = { testSession(role = "driver") }
        api.onPasskeys = { PasskeysResponse(listOf(PasskeyInfo(1, "Pixel"))) }
        val vm = vm(Routes.MODE_LOGIN)
        enterCode(vm)
        runCurrent()
        assertEquals(Routes.DRIVER_HOME, vm.navigate.first())
    }

    @Test
    fun verify_wrongCode_showsTheDesignMessage_andStays() = runTest(dispatcher) {
        api.onVerifyOtp = { throw http401() }
        val vm = vm()
        enterCode(vm)
        runCurrent()

        assertEquals("That code didn't work. Check it and try again.", vm.state.value.error)
        assertTrue(vm.state.value.wrongCode)
        assertEquals("", vm.state.value.code)
        assertNull(sessions.current())
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun verify_networkFailure_showsNoConnectionMessage() = runTest(dispatcher) {
        api.onVerifyOtp = { throw IOException("offline") }
        val vm = vm()
        enterCode(vm)
        runCurrent()

        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertFalse(vm.state.value.wrongCode)
        assertNull(sessions.current())
    }

    @Test
    fun verify_whenConsentIsRejectedAsStale_fetchesLatestVersionAndRetries() = runTest(dispatcher) {
        api.onVerifyOtp = { testSession() }
        val consents = mutableListOf<ConsentBody>()
        api.onAcceptConsent = { body ->
            consents += body
            if (consents.size == 1) {
                throw HttpException(retrofit2.Response.error<Any>(409, "{}".toResponseBody()))
            }
        }
        api.onLegalDocument = { testLegalDocument(version = "2026-12-01") }
        val vm = vm()
        enterCode(vm)
        runCurrent()

        assertEquals(
            listOf(ConsentBody("privacy_notice", "2026-11-14"), ConsentBody("privacy_notice", "2026-12-01")),
            consents,
        )
        assertEquals("2026-12-01", draft.privacyVersion)
        assertNotNull(vm.state.value)
        assertTrue(vm.navigate.first().startsWith("passkey-offer/"))
    }

    @Test
    fun resend_afterCountdown_requestsNewCode_resetsTimer_andClearsCode() = runTest(dispatcher) {
        var sentTo: EmailBody? = null
        api.onRequestOtp = { sentTo = it }
        val vm = vm()
        enterCode(vm, "123456")
        advanceTimeBy(60_000)
        runCurrent()
        assertTrue(vm.state.value.canResend)

        vm.resend()
        runCurrent()

        assertEquals(EmailBody("tunde@example.com"), sentTo)
        assertEquals("", vm.state.value.code)
        assertEquals(60, vm.state.value.secondsLeft)
        assertFalse(vm.state.value.canResend)
    }

    @Test
    fun resend_beforeCountdownEnds_doesNothing() = runTest(dispatcher) {
        var called = false
        api.onRequestOtp = { called = true }
        val vm = vm()
        advanceTimeBy(30_000)
        runCurrent()
        vm.resend()
        runCurrent()
        assertFalse(called)
    }

    @Test
    fun resend_failure_showsMessage() = runTest(dispatcher) {
        api.onRequestOtp = { throw IOException("offline") }
        val vm = vm()
        advanceTimeBy(60_000)
        runCurrent()
        vm.resend()
        runCurrent()
        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
    }

    @Test
    fun signupProfileFailure_doesNotNavigateAndCanRetryWithoutReusingOtp() = runTest(dispatcher) {
        api.onVerifyOtp = { testSession(role = "rider") }
        var updateAttempts = 0
        api.onUpdateMe = {
            updateAttempts++
            if (updateAttempts == 1) throw IOException("offline")
            ng.transporter.testing.testUser()
        }
        api.onAcceptConsent = {}
        val vm = vm()
        enterCode(vm)
        runCurrent()

        assertTrue(vm.state.value.signupRetryPending)
        assertEquals("Your email is verified, but account setup couldn't be completed. Try again below.", vm.state.value.error)
        assertTrue(sessions.current() != null)
        assertEquals(1, updateAttempts)

        vm.retrySignupSetup()
        runCurrent()

        assertEquals(2, updateAttempts)
        assertFalse(vm.state.value.signupRetryPending)
        assertEquals(Routes.passkeyOffer(Routes.NEXT_WELCOME), vm.navigate.first())
    }

    @Test
    fun signupConsentFailure_doesNotNavigateAndCanRetrySetup() = runTest(dispatcher) {
        api.onVerifyOtp = { testSession(role = "rider") }
        api.onUpdateMe = { ng.transporter.testing.testUser() }
        var consentAttempts = 0
        api.onAcceptConsent = {
            consentAttempts++
            if (consentAttempts == 1) throw IOException("offline")
        }
        val vm = vm()
        enterCode(vm)
        runCurrent()

        assertTrue(vm.state.value.signupRetryPending)
        assertEquals(1, consentAttempts)

        vm.retrySignupSetup()
        runCurrent()

        assertEquals(2, consentAttempts)
        assertFalse(vm.state.value.signupRetryPending)
        assertEquals(Routes.passkeyOffer(Routes.NEXT_WELCOME), vm.navigate.first())
    }

    private fun http401(): HttpException =
        HttpException(retrofit2.Response.error<Any>(401, """{"error":{"message":"invalid or expired code"}}""".toResponseBody()))
}
