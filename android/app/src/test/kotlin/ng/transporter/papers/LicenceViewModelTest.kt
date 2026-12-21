package ng.transporter.papers

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.network.ConsentBody
import ng.transporter.network.VerificationStatus
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.apiError
import ng.transporter.testing.testLegalDocument
import okhttp3.MultipartBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class LicenceViewModelTest {
    @get:Rule val tmp = TemporaryFolder()
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: FakeTransporterApi
    private lateinit var files: FakePaperFiles
    private lateinit var handle: SavedStateHandle

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = FakeTransporterApi()
        files = FakePaperFiles(tmp.newFolder())
        handle = SavedStateHandle()
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun vm() = LicenceViewModel(api, files, handle)

    private val photo = Uri.parse("content://test/photo")

    /** Fills a complete, valid form. */
    private fun kotlinx.coroutines.test.TestScope.fill(vm: LicenceViewModel) {
        vm.setField("number", "ab12345")
        vm.setField("day", "14")
        vm.setField("month", "03")
        vm.setField("year", "1992")
        vm.beginPick(PaperSlot.Licence)
        vm.onPicked(photo)
        runCurrent()
    }

    private fun consent(code: String) = apiError(403, "agree first", code)

    @Test
    fun showsTheForm_whenNothingWasSentYet() = runTest(dispatcher) {
        val vm = vm()
        assertEquals(PapersPhase.Loading, vm.state.value.phase)
        runCurrent()
        assertEquals(PapersPhase.Form, vm.state.value.phase)
        assertNull(vm.state.value.note)
    }

    @Test
    fun loadFailure_showsTheMessage_andTryAgainWorks() = runTest(dispatcher) {
        api.onVerification = { throw IOException("offline") }
        val vm = vm()
        runCurrent()
        assertEquals(PapersPhase.LoadError, vm.state.value.phase)
        assertEquals("No connection. Check your internet and try again.", vm.state.value.loadError)

        api.onVerification = { VerificationStatus(emptyList(), "hosted") }
        vm.load()
        runCurrent()
        assertEquals(PapersPhase.Form, vm.state.value.phase)
    }

    @Test
    fun aCheckBeingReviewed_showsBeingChecked_andClearsLeftoverCopies() = runTest(dispatcher) {
        File(files.dir, "licence-leftover.jpg").writeBytes(ByteArray(2))
        File(files.dir, "vehicle-keep.jpg").writeBytes(ByteArray(2))
        api.onVerification = { VerificationStatus(listOf(checkOf("licence", "submitted")), "hosted") }
        val vm = vm()
        runCurrent()
        assertEquals(PapersPhase.Checking, vm.state.value.phase)
        assertEquals(listOf("licence"), files.cleared)
        assertEquals(listOf("vehicle-keep.jpg"), files.filesLeft())
    }

    @Test
    fun anApprovedCheck_showsApproved() = runTest(dispatcher) {
        api.onVerification = { VerificationStatus(listOf(checkOf("licence", "approved"), checkOf("nin", "rejected", "no")), "hosted") }
        val vm = vm()
        runCurrent()
        assertEquals(PapersPhase.Approved, vm.state.value.phase)
        assertEquals(listOf("licence"), files.cleared)
    }

    @Test
    fun aRejectedCheck_showsTheFormWithTheReviewersNote() = runTest(dispatcher) {
        api.onVerification = { VerificationStatus(listOf(checkOf("licence", "rejected", "The photo is blurry")), "hosted") }
        val vm = vm()
        runCurrent()
        assertEquals(PapersPhase.Form, vm.state.value.phase)
        assertEquals("The photo is blurry", vm.state.value.note)
    }

    @Test
    fun otherKindsOfCheck_areIgnored() = runTest(dispatcher) {
        api.onVerification = { VerificationStatus(listOf(checkOf("vehicle", "approved"), checkOf("nin", "submitted")), "hosted") }
        val vm = vm()
        runCurrent()
        assertEquals(PapersPhase.Form, vm.state.value.phase)
    }

    @Test
    fun theButtonWaitsForTheNumber_theDate_andThePhoto() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        assertFalse(vm.canSend(vm.state.value))
        vm.setField("number", "ab12345")
        assertFalse(vm.canSend(vm.state.value))
        vm.setField("day", "14"); vm.setField("month", "03"); vm.setField("year", "1992")
        assertFalse(vm.canSend(vm.state.value))
        vm.beginPick(PaperSlot.Licence)
        vm.onPicked(photo)
        runCurrent()
        assertTrue(vm.canSend(vm.state.value))
        vm.removeFile(PaperSlot.Licence)
        assertFalse(vm.canSend(vm.state.value))
    }

    @Test
    fun dateOfBirth_mustBeARealDate_andAnAdultUnder101() {
        val today = LocalDate.of(2026, 12, 21)
        assertEquals(LocalDate.of(1992, 3, 14), LicenceRules.birthDate("14", "03", "1992", today))
        assertNull(LicenceRules.birthDate("31", "02", "1992", today))
        assertNull(LicenceRules.birthDate("14", "13", "1992", today))
        assertNull(LicenceRules.birthDate("00", "03", "1992", today))
        assertNull(LicenceRules.birthDate("14", "03", "92", today))
        assertNull(LicenceRules.birthDate("", "", "", today))
        assertNull("17 years old", LicenceRules.birthDate("22", "12", "2008", today))
        assertNotNull("turns 18 today", LicenceRules.birthDate("21", "12", "2008", today))
        assertNotNull("100 years old", LicenceRules.birthDate("22", "12", "1925", today))
        assertNull("101 years old", LicenceRules.birthDate("20", "12", "1925", today))
        assertNull("not born yet", LicenceRules.birthDate("14", "03", "2030", today))
    }

    @Test
    fun fieldsTakeOnlyWhatTheyShould() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        vm.setField("number", "  ab-123/x*y ")
        vm.setField("day", "1a5")
        vm.setField("month", "0b3x")
        vm.setField("year", "19 9234")
        val s = vm.state.value
        assertEquals("  AB-123/XY ", s.field("number"))
        assertEquals("15", s.field("day"))
        assertEquals("03", s.field("month"))
        assertEquals("1992", s.field("year"))
    }

    @Test
    fun sendsTheExactParts_withTheNumberTrimmedAndUppercased() = runTest(dispatcher) {
        var sent: List<MultipartBody.Part> = emptyList()
        api.onSubmitLicence = { sent = it; checkOf("licence", "submitted") }
        val vm = vm()
        runCurrent()
        fill(vm)
        vm.setField("number", "  ab 12345 ")
        vm.send()
        runCurrent()

        assertEquals(listOf("licence_number", "date_of_birth", "licence_photo"), partNames(sent))
        assertEquals("AB 12345", partText(sent, "licence_number"))
        assertEquals("1992-03-14", partText(sent, "date_of_birth"))
        assertEquals("licence.jpg", partFileName(sent, "licence_photo"))
        assertEquals("image/jpeg", partType(sent, "licence_photo"))
        assertEquals(PapersPhase.Checking, vm.state.value.phase)
    }

    @Test
    fun afterTheServerTakesIt_theCopiesAndTheTypedNumbersAreGone() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        fill(vm)
        assertEquals(1, files.filesLeft().size)
        vm.send()
        runCurrent()
        assertEquals(PapersPhase.Checking, vm.state.value.phase)
        assertTrue(files.filesLeft().isEmpty())
        assertTrue(vm.state.value.files.isEmpty())
        assertTrue(vm.state.value.fields.isEmpty())
        assertNull(handle.get<String>("field:number"))
        assertNull(handle.get<String>("file:Licence"))
    }

    @Test
    fun anApprovalInTheReply_showsApproved() = runTest(dispatcher) {
        api.onSubmitLicence = { checkOf("licence", "approved") }
        val vm = vm()
        runCurrent()
        fill(vm)
        vm.send()
        runCurrent()
        assertEquals(PapersPhase.Approved, vm.state.value.phase)
    }

    @Test
    fun sendsBothConsents_thenTheLicence() = runTest(dispatcher) {
        val asked = mutableListOf<String>()
        val agreed = mutableListOf<ConsentBody>()
        var calls = 0
        api.onLegalDocument = { name -> asked += name; testLegalDocument(document = name, version = "v-$name", title = "Title $name") }
        api.onAcceptConsent = { agreed += it }
        api.onSubmitLicence = {
            when (calls++) {
                0 -> throw consent("consent_required:identity_check")
                1 -> throw consent("consent_required:privacy_notice")
                else -> checkOf("licence", "submitted")
            }
        }
        val vm = vm()
        runCurrent()
        fill(vm)

        vm.send()
        runCurrent()
        assertEquals("identity_check", vm.state.value.consent?.document)
        assertEquals(PapersPhase.Form, vm.state.value.phase)

        vm.agree()
        runCurrent()
        assertEquals("privacy_notice", vm.state.value.consent?.document)

        vm.agree()
        runCurrent()
        assertNull(vm.state.value.consent)
        assertEquals(listOf("identity_check", "privacy_notice"), asked)
        assertEquals(listOf(ConsentBody("identity_check", "v-identity_check"), ConsentBody("privacy_notice", "v-privacy_notice")), agreed)
        assertEquals(3, calls)
        assertEquals(PapersPhase.Checking, vm.state.value.phase)
    }

    @Test
    fun oneConsent_isAskedOnce() = runTest(dispatcher) {
        var calls = 0
        api.onSubmitLicence = { if (calls++ == 0) throw consent("consent_required:identity_check") else checkOf("licence", "submitted") }
        val vm = vm()
        runCurrent()
        fill(vm)
        vm.send(); runCurrent()
        vm.agree(); runCurrent()
        assertEquals(2, calls)
        assertEquals(PapersPhase.Checking, vm.state.value.phase)
    }

    @Test
    fun cancellingTheConsent_sendsNothingMore_andKeepsTheForm() = runTest(dispatcher) {
        var calls = 0
        var accepted = false
        api.onAcceptConsent = { accepted = true }
        api.onSubmitLicence = { calls++; throw consent("consent_required:identity_check") }
        val vm = vm()
        runCurrent()
        fill(vm)
        vm.send(); runCurrent()
        vm.cancelConsent()
        runCurrent()
        assertNull(vm.state.value.consent)
        assertEquals(1, calls)
        assertFalse(accepted)
        assertEquals(PapersPhase.Form, vm.state.value.phase)
        assertEquals("AB12345", vm.state.value.field("number"))
        assertTrue(vm.state.value.files.containsKey(PaperSlot.Licence))
        assertTrue(vm.canSend(vm.state.value))
    }

    @Test
    fun aFailedConsent_showsTheMessage_andKeepsTheForm() = runTest(dispatcher) {
        api.onAcceptConsent = { throw IOException("offline") }
        api.onSubmitLicence = { throw consent("consent_required:identity_check") }
        val vm = vm()
        runCurrent()
        fill(vm)
        vm.send(); runCurrent()
        vm.agree(); runCurrent()
        assertNull(vm.state.value.consent)
        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertTrue(vm.canSend(vm.state.value))
    }

    @Test
    fun alreadyBeingReviewed_409_reloadsTheStatus() = runTest(dispatcher) {
        var loads = 0
        api.onVerification = {
            loads++
            if (loads == 1) VerificationStatus(emptyList(), "hosted") else VerificationStatus(listOf(checkOf("licence", "submitted")), "hosted")
        }
        api.onSubmitLicence = { throw apiError(409, "this check is already being reviewed", "conflict") }
        val vm = vm()
        runCurrent()
        fill(vm)
        vm.send(); runCurrent()
        assertEquals(2, loads)
        assertEquals(PapersPhase.Checking, vm.state.value.phase)
        assertNull(vm.state.value.error)
    }

    @Test
    fun aRefusalWithItsOwnWords_isShown_andNothingIsLost() = runTest(dispatcher) {
        api.onSubmitLicence = { throw apiError(403, "apply as a driver first", "forbidden") }
        val vm = vm()
        runCurrent()
        fill(vm)
        vm.send(); runCurrent()
        assertEquals("apply as a driver first", vm.state.value.error)
        assertEquals(PapersPhase.Form, vm.state.value.phase)
        assertTrue(vm.canSend(vm.state.value))
        assertEquals(1, files.filesLeft().size)
    }

    @Test
    fun aBadRequest_showsTheServersMessage() = runTest(dispatcher) {
        api.onSubmitLicence = { throw apiError(400, "that licence photo is not a JPG, PNG, WebP or PDF", "bad_request") }
        val vm = vm()
        runCurrent()
        fill(vm)
        vm.send(); runCurrent()
        assertEquals("that licence photo is not a JPG, PNG, WebP or PDF", vm.state.value.error)
    }

    @Test
    fun offline_keepsEverythingTyped_andShowsAPlainMessage() = runTest(dispatcher) {
        api.onSubmitLicence = { throw IOException("offline") }
        val vm = vm()
        runCurrent()
        fill(vm)
        vm.send(); runCurrent()
        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertEquals(PapersPhase.Form, vm.state.value.phase)
        assertEquals("AB12345", vm.state.value.field("number"))
        assertEquals("1992", vm.state.value.field("year"))
        assertEquals(1, files.filesLeft().size)

        api.onSubmitLicence = { checkOf("licence", "submitted") }
        vm.send(); runCurrent()
        assertEquals(PapersPhase.Checking, vm.state.value.phase)
    }

    @Test
    fun aDoubleTap_sendsOnce() = runTest(dispatcher) {
        var calls = 0
        api.onSubmitLicence = { calls++; checkOf("licence", "submitted") }
        val vm = vm()
        runCurrent()
        fill(vm)
        vm.send()
        vm.send()
        runCurrent()
        assertEquals(1, calls)
    }

    @Test
    fun aCopyThatVanished_isNotSent_andTheTileAsksForItAgain() = runTest(dispatcher) {
        var calls = 0
        api.onSubmitLicence = { calls++; checkOf("licence", "submitted") }
        val vm = vm()
        runCurrent()
        fill(vm)
        File(vm.state.value.files.getValue(PaperSlot.Licence).path).delete()
        vm.send(); runCurrent()
        assertEquals(0, calls)
        assertEquals("That file is gone. Add it again.", vm.state.value.problems[PaperSlot.Licence])
        assertFalse(vm.canSend(vm.state.value))
    }

    @Test
    fun aRefusedFile_showsItsMessageUnderTheTile_andNothingIsAdded() = runTest(dispatcher) {
        files.next = PaperImport.Refused(MSG_OVER_SIZE)
        val vm = vm()
        runCurrent()
        vm.beginPick(PaperSlot.Licence)
        vm.onPicked(photo)
        runCurrent()
        assertEquals(MSG_OVER_SIZE, vm.state.value.problems[PaperSlot.Licence])
        assertTrue(vm.state.value.files.isEmpty())
        assertTrue(vm.state.value.busy.isEmpty())
    }

    @Test
    fun pickingAgain_replacesTheFile_andDeletesTheOldCopy() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        fill(vm)
        val first = vm.state.value.files.getValue(PaperSlot.Licence).path
        vm.beginPick(PaperSlot.Licence)
        vm.onPicked(photo)
        runCurrent()
        val second = vm.state.value.files.getValue(PaperSlot.Licence).path
        assertTrue(first != second)
        assertFalse(File(first).exists())
        assertTrue(File(second).exists())
    }

    @Test
    fun backingOutOfThePicker_changesNothing() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        vm.beginPick(PaperSlot.Licence)
        vm.onPicked(null)
        runCurrent()
        assertTrue(vm.state.value.files.isEmpty())
        assertTrue(vm.state.value.problems.isEmpty())
    }

    @Test
    fun theCamera_writesIntoTheCache_andTheShotBecomesTheFile() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        val target = vm.beginCamera(PaperSlot.Licence)
        assertNotNull(target)
        assertEquals(target!!.path, handle.get<String>("pending_camera"))
        vm.onCameraResult(true)
        runCurrent()
        assertTrue(vm.state.value.files.containsKey(PaperSlot.Licence))
        assertNull(handle.get<String>("pending_camera"))
        assertNull(handle.get<String>("pending_slot"))
    }

    @Test
    fun aCancelledShot_leavesNothingBehind() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        val target = vm.beginCamera(PaperSlot.Licence)!!
        vm.onCameraResult(false)
        runCurrent()
        assertFalse(target.exists())
        assertTrue(vm.state.value.files.isEmpty())
    }

    @Test
    fun noCameraApp_showsAPlainMessageOnTheTile() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        vm.beginCamera(PaperSlot.Licence)
        vm.onPickerProblem(MSG_NO_CAMERA)
        assertEquals(MSG_NO_CAMERA, vm.state.value.problems[PaperSlot.Licence])
        assertNull(handle.get<String>("pending_camera"))
    }

    @Test
    fun aDraftSurvivesTheAppBeingKilled_whenTheFileIsStillThere() = runTest(dispatcher) {
        val first = vm()
        runCurrent()
        fill(first)
        val path = first.state.value.files.getValue(PaperSlot.Licence).path

        // A new ViewModel with the same saved state, as after the camera app killed ours.
        val second = vm()
        assertEquals("AB12345", second.state.value.field("number"))
        assertEquals("14", second.state.value.field("day"))
        assertEquals(path, second.state.value.files[PaperSlot.Licence]?.path)
        runCurrent()
        assertEquals(PapersPhase.Form, second.state.value.phase)
        assertEquals("AB12345", second.state.value.field("number"))
        assertTrue(second.canSend(second.state.value))
    }

    @Test
    fun aDraftFile_thatIsGone_isNotRestored() = runTest(dispatcher) {
        val first = vm()
        runCurrent()
        fill(first)
        File(first.state.value.files.getValue(PaperSlot.Licence).path).delete()
        val second = vm()
        assertTrue(second.state.value.files.isEmpty())
        assertEquals("AB12345", second.state.value.field("number"))
    }

    @Test
    fun theCameraResult_afterTheAppWasKilled_stillLandsOnTheRightTile() = runTest(dispatcher) {
        val first = vm()
        runCurrent()
        first.beginCamera(PaperSlot.Licence)
        val second = vm()
        runCurrent()
        second.onCameraResult(true)
        runCurrent()
        assertTrue(second.state.value.files.containsKey(PaperSlot.Licence))
    }

    @Test
    fun comingBack_whileBeingChecked_asksAgain_andShowsTheAnswer() = runTest(dispatcher) {
        api.onVerification = { VerificationStatus(listOf(checkOf("licence", "submitted")), "hosted") }
        val vm = vm()
        runCurrent()
        assertEquals(PapersPhase.Checking, vm.state.value.phase)
        api.onVerification = { VerificationStatus(listOf(checkOf("licence", "approved")), "hosted") }
        vm.onResume()
        runCurrent()
        assertEquals(PapersPhase.Approved, vm.state.value.phase)
    }

    @Test
    fun comingBack_toAFormInProgress_doesNotTouchIt() = runTest(dispatcher) {
        var loads = 0
        api.onVerification = { loads++; VerificationStatus(emptyList(), "hosted") }
        val vm = vm()
        runCurrent()
        fill(vm)
        vm.onResume()
        runCurrent()
        assertEquals(1, loads)
        assertEquals("AB12345", vm.state.value.field("number"))
        assertTrue(vm.state.value.files.containsKey(PaperSlot.Licence))
    }
}
