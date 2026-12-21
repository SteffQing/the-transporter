package ng.transporter.onboarding

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.network.EmailBody
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.testLegalDocument
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class CreateAccountViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: FakeTransporterApi
    private lateinit var draft: OnboardingDraft

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = FakeTransporterApi()
        draft = OnboardingDraft()
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun vm() = CreateAccountViewModel(api, draft)

    @Test
    fun init_fetchesThePrivacyNoticeVersion() = runTest(dispatcher) {
        api.onLegalDocument = { testLegalDocument(version = "2026-12-01") }
        vm()
        advanceUntilIdle()
        assertEquals("2026-12-01", draft.privacyVersion)
    }

    @Test
    fun continueNeedsValidNameEmailAndPhone() = runTest(dispatcher) {
        val vm = vm()
        advanceUntilIdle()
        assertFalse(vm.state.value.canContinue)

        vm.onFullName("Tunde Masoyinbo")
        assertFalse(vm.state.value.canContinue)
        vm.onEmail("tunde@example.com")
        assertFalse(vm.state.value.canContinue)
        vm.onPhone("0803 123 4567")
        assertTrue(vm.state.value.canContinue)

        vm.onEmail("not-an-email")
        assertFalse(vm.state.value.canContinue)
    }

    @Test
    fun email_isTrimmed_andClearsPreviousError() = runTest(dispatcher) {
        api.onRequestOtp = { throw IOException("offline") }
        val vm = vm()
        advanceUntilIdle()
        vm.onFullName("Tunde Masoyinbo")
        vm.onEmail("tunde@example.com")
        vm.onPhone("0803 123 4567")
        vm.continueWithEmail()
        advanceUntilIdle()
        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)

        vm.onEmail("  tunde@example.com  ")

        assertEquals("tunde@example.com", vm.state.value.email)
        assertNull(vm.state.value.error)
    }

    @Test
    fun continue_sendsTheCode_storesTheDraft_andEmitsSent() = runTest(dispatcher) {
        var sentTo: EmailBody? = null
        api.onRequestOtp = { sentTo = it }
        val vm = vm()
        advanceUntilIdle()
        vm.onFullName("  Tunde Masoyinbo ")
        vm.onEmail("tunde@example.com")
        vm.onPhone("0803 123 4567")

        vm.continueWithEmail()
        advanceUntilIdle()

        assertEquals(EmailBody("tunde@example.com"), sentTo)
        assertEquals("Tunde Masoyinbo", draft.fullName)
        assertEquals("+2348031234567", draft.phone)
        assertEquals("tunde@example.com", draft.email)
        assertFalse(vm.state.value.loading)
        vm.sent.first()
    }

    @Test
    fun continue_failure_showsMessage_andDoesNotAdvance() = runTest(dispatcher) {
        api.onRequestOtp = { throw IOException("offline") }
        val vm = vm()
        advanceUntilIdle()
        vm.onFullName("Tunde Masoyinbo")
        vm.onEmail("tunde@example.com")
        vm.onPhone("0803 123 4567")

        vm.continueWithEmail()
        advanceUntilIdle()

        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertEquals("", draft.email)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun invalidForm_doesNotCallTheApi() = runTest(dispatcher) {
        var called = false
        api.onRequestOtp = { called = true }
        val vm = vm()
        advanceUntilIdle()
        vm.onFullName("Tunde")
        vm.onEmail("tunde@example")
        assertNull(vm.state.value.emailProblem) // not while they are still typing

        vm.continueWithEmail()
        advanceUntilIdle()

        assertFalse(called)
        assertNull(vm.state.value.nameProblem)
        assertEquals("Enter an email like tunde@example.com.", vm.state.value.emailProblem)
        assertEquals("Enter a Nigerian number like 0803 123 4567.", vm.state.value.phoneProblem)
        vm.onPhone("0803 123 4567")
        assertNull(vm.state.value.phoneProblem)
    }

    @Test
    fun fields_prefillFromTheDraft() = runTest(dispatcher) {
        draft.fullName = "Ada Obi"
        draft.email = "ada@example.com"
        draft.phone = "+2348031234567"
        val vm = vm()
        advanceUntilIdle()
        assertEquals("Ada Obi", vm.state.value.fullName)
        assertEquals("ada@example.com", vm.state.value.email)
        assertTrue(vm.state.value.canContinue)
    }
}
