package ng.transporter.onboarding

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.network.ConsentBody
import ng.transporter.network.NinLink
import ng.transporter.network.VerificationStatus
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.testCheck
import ng.transporter.testing.testLegalDocument
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class DriverIdViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: FakeTransporterApi

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = FakeTransporterApi()
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun vm() = DriverIdViewModel(api)

    @Test
    fun verify_loadsTheIdentityCheckConsentText() = runTest(dispatcher) {
        var docRequested: String? = null
        api.onLegalDocument = { docRequested = it; testLegalDocument(document = it, title = "Identity check", version = "v-ic") }
        val vm = vm()

        vm.verify()
        runCurrent()

        assertEquals("identity_check", docRequested)
        assertEquals(IdCheckStep.CONSENT, vm.state.value.step)
        assertEquals("Identity check", vm.state.value.consent?.title)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun verify_failure_showsMessage_andStaysOnIntro() = runTest(dispatcher) {
        api.onLegalDocument = { throw IOException("offline") }
        val vm = vm()
        vm.verify()
        runCurrent()
        assertEquals(IdCheckStep.INTRO, vm.state.value.step)
        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
    }

    @Test
    fun cancelConsent_returnsToIntro() = runTest(dispatcher) {
        val vm = vm()
        vm.verify()
        runCurrent()
        vm.cancelConsent()
        assertEquals(IdCheckStep.INTRO, vm.state.value.step)
        assertNull(vm.state.value.consent)
    }

    @Test
    fun agree_recordsConsent_startsTheCheck_opensTheLink_andWaits() = runTest(dispatcher) {
        var consent: ConsentBody? = null
        api.onAcceptConsent = { consent = it }
        api.onStartNin = { NinLink("https://kyc.ninja.ng/l/abc") }
        val vm = vm()
        vm.verify()
        runCurrent()

        vm.acceptConsentAndStart()
        runCurrent()

        assertEquals(ConsentBody("identity_check", "2026-11-14"), consent)
        assertEquals("https://kyc.ninja.ng/l/abc", vm.openUrl.first())
        assertEquals(IdCheckStep.WAITING, vm.state.value.step)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun startCheckFailure_returnsToIntro_withMessage() = runTest(dispatcher) {
        api.onStartNin = { throw IOException("offline") }
        val vm = vm()
        vm.verify()
        runCurrent()

        vm.acceptConsentAndStart()
        runCurrent()

        assertEquals(IdCheckStep.INTRO, vm.state.value.step)
        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertNull(vm.state.value.consent)
    }

    @Test
    fun checkStatus_approved_movesToApproved() = runTest(dispatcher) {
        api.onVerification = { VerificationStatus(listOf(testCheck(status = "approved"))) }
        val vm = submittedVm()

        vm.checkStatus()
        runCurrent()

        assertEquals(IdCheckStep.APPROVED, vm.state.value.step)
    }

    @Test
    fun checkStatus_submitted_staysWaiting() = runTest(dispatcher) {
        api.onVerification = { VerificationStatus(listOf(testCheck(status = "submitted"))) }
        val vm = submittedVm()
        vm.checkStatus()
        runCurrent()
        assertEquals(IdCheckStep.WAITING, vm.state.value.step)
    }

    @Test
    fun checkStatus_rejected_showsTheReviewerNote() = runTest(dispatcher) {
        api.onVerification = {
            VerificationStatus(listOf(testCheck(status = "rejected", note = "The selfie was blurry")))
        }
        val vm = submittedVm()
        vm.checkStatus()
        runCurrent()
        assertEquals(IdCheckStep.REJECTED, vm.state.value.step)
        assertEquals("The selfie was blurry", vm.state.value.note)
    }

    @Test
    fun checkStatus_failure_showsMessage_andStaysWaiting() = runTest(dispatcher) {
        api.onVerification = { throw IOException("offline") }
        val vm = submittedVm()
        vm.checkStatus()
        runCurrent()
        assertEquals(IdCheckStep.WAITING, vm.state.value.step)
        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
    }

    @Test
    fun checkStatus_beforeWaiting_doesNotCallTheApi() = runTest(dispatcher) {
        var called = false
        api.onVerification = { called = true; VerificationStatus() }
        val vm = vm()
        vm.checkStatus()
        runCurrent()
        assertFalse(called)
    }

    @Test
    fun onResumed_whenWaiting_checksStatus() = runTest(dispatcher) {
        api.onVerification = { VerificationStatus(listOf(testCheck(status = "approved"))) }
        val vm = submittedVm()
        vm.onResumed()
        runCurrent()
        assertEquals(IdCheckStep.APPROVED, vm.state.value.step)
    }

    @Test
    fun tryAfterRejection_loadsTheConsentAgain() = runTest(dispatcher) {
        api.onLegalDocument = { testLegalDocument(document = "identity_check", title = "Identity check") }
        val vm = vm()
        vm.verify()
        runCurrent()
        vm.acceptConsentAndStart()
        runCurrent()
        assertNotNull(vm.state.value.step)

        vm.tryAgain()
        runCurrent()

        assertEquals(IdCheckStep.CONSENT, vm.state.value.step)
    }

    private fun TestScope.submittedVm(): DriverIdViewModel {
        val vm = vm()
        vm.verify()
        runCurrent()
        vm.acceptConsentAndStart()
        runCurrent()
        assertEquals(IdCheckStep.WAITING, vm.state.value.step)
        return vm
    }

    @Test
    fun checkedByHand_goesToTheUploadForm_andCarriesOnOnceItIsSent() = runTest(dispatcher) {
        var nin: String? = null
        api.onVerification = { VerificationStatus(listOfNotNull(nin?.let { testCheck(status = it) }), ninMethod = "upload") }
        api.onStartNin = { error("there is no partner to send them to") }
        val vm = vm()
        vm.verify()
        runCurrent()
        vm.openUpload.first()
        assertEquals("they may come back without sending", IdCheckStep.INTRO, vm.state.value.step)
        vm.onResumed()
        runCurrent()
        assertEquals(IdCheckStep.INTRO, vm.state.value.step)
        nin = "submitted"
        vm.onResumed()
        runCurrent()
        assertEquals(IdCheckStep.SUBMITTED, vm.state.value.step)
    }
}
