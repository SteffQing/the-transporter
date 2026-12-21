package ng.transporter.papers

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.network.VerificationStatus
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.apiError
import ng.transporter.testing.testCheck
import ng.transporter.testing.testDriverMe
import ng.transporter.testing.testLegalDocument
import okhttp3.MultipartBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class VehiclePapersViewModelTest {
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

    private fun vm() = VehiclePapersViewModel(api, files, handle)

    private fun TestScope.add(vm: VehiclePapersViewModel, slot: PaperSlot) {
        vm.beginPick(slot)
        vm.onPicked(Uri.parse(if (slot.allowsPdf && slot == PaperSlot.Insurance) "content://test/policy.pdf" else "content://test/photo"))
        runCurrent()
    }

    private fun TestScope.addAll(vm: VehiclePapersViewModel, except: PaperSlot? = null) {
        VehicleRules.all.filter { it != except }.forEach { add(vm, it) }
    }

    @Test
    fun thePlateIsFilledInFromTheCarWeKnow() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        assertEquals(PapersPhase.Form, vm.state.value.phase)
        assertEquals("ABC123", vm.state.value.field("plate"))
    }

    @Test
    fun aPlateTheDriverAlreadyTyped_isNotReplaced() = runTest(dispatcher) {
        handle["field:plate"] = "KJA999"
        val vm = vm()
        runCurrent()
        assertEquals("KJA999", vm.state.value.field("plate"))
    }

    @Test
    fun withoutAKnownCar_thePlateStartsBlank() = runTest(dispatcher) {
        api.onDriverMe = { throw IOException("offline") }
        val vm = vm()
        runCurrent()
        assertEquals(PapersPhase.Form, vm.state.value.phase)
        assertEquals("", vm.state.value.field("plate"))
    }

    @Test
    fun thePlateIsUppercased_andKeepsOnlyLettersDigitsSpacesAndDashes() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        vm.setField("plate", "abc-12 3*!")
        assertEquals("ABC-12 3", vm.state.value.field("plate"))
    }

    @Test
    fun countsHowManyOfTheSixAreAdded() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        assertEquals(0, VehicleRules.added(vm.state.value))
        add(vm, PaperSlot.Front); add(vm, PaperSlot.Back); add(vm, PaperSlot.Side); add(vm, PaperSlot.Inside)
        assertEquals(4, VehicleRules.added(vm.state.value))
        assertFalse(vm.canSend(vm.state.value))
        add(vm, PaperSlot.Insurance)
        assertFalse(vm.canSend(vm.state.value))
        add(vm, PaperSlot.Ownership)
        assertEquals(6, VehicleRules.added(vm.state.value))
        assertTrue(vm.canSend(vm.state.value))
    }

    @Test
    fun aMissingPlate_blocksSending() = runTest(dispatcher) {
        api.onDriverMe = { throw IOException("offline") }
        val vm = vm()
        runCurrent()
        addAll(vm)
        assertFalse(vm.canSend(vm.state.value))
        vm.setField("plate", "ABC123")
        assertTrue(vm.canSend(vm.state.value))
    }

    @Test
    fun sendsAllTheExactParts_andLeavesOutABlankPolicy() = runTest(dispatcher) {
        var sent: List<MultipartBody.Part> = emptyList()
        api.onSubmitVehiclePapers = { sent = it; testCheck(kind = "vehicle") }
        val vm = vm()
        runCurrent()
        addAll(vm)
        vm.send(); runCurrent()
        assertEquals(
            listOf("plate_number", "photo_front", "photo_back", "photo_side", "photo_interior", "insurance_certificate", "ownership_proof"),
            partNames(sent),
        )
        assertEquals("ABC123", partText(sent, "plate_number"))
        assertNull(partText(sent, "insurance_policy"))
        assertEquals("image/jpeg", partType(sent, "photo_front"))
        assertEquals("application/pdf", partType(sent, "insurance_certificate"))
        assertEquals("insurance.pdf", partFileName(sent, "insurance_certificate"))
        assertEquals("ownership.jpg", partFileName(sent, "ownership_proof"))
        assertEquals(PapersPhase.Checking, vm.state.value.phase)
        assertTrue(files.filesLeft().isEmpty())
    }

    @Test
    fun aPolicyNumber_isSentWhenGiven() = runTest(dispatcher) {
        var sent: List<MultipartBody.Part> = emptyList()
        api.onSubmitVehiclePapers = { sent = it; testCheck(kind = "vehicle") }
        val vm = vm()
        runCurrent()
        addAll(vm)
        vm.setField("policy", " P-778 ")
        vm.send(); runCurrent()
        assertEquals("insurance_policy", partNames(sent)[1])
        assertEquals("P-778", partText(sent, "insurance_policy"))
    }

    @Test
    fun consentIsAskedForTheVehicleToo_thenTheSendRepeats() = runTest(dispatcher) {
        var calls = 0
        api.onLegalDocument = { name -> testLegalDocument(document = name, title = name) }
        api.onSubmitVehiclePapers = {
            if (calls++ == 0) throw apiError(403, "agree first", "consent_required:privacy_notice") else testCheck(kind = "vehicle")
        }
        val vm = vm()
        runCurrent()
        addAll(vm)
        vm.send(); runCurrent()
        assertEquals("privacy_notice", vm.state.value.consent?.document)
        vm.agree(); runCurrent()
        assertEquals(2, calls)
        assertEquals(PapersPhase.Checking, vm.state.value.phase)
    }

    @Test
    fun aRejectedCheck_showsTheNote_andTheDraftStays() = runTest(dispatcher) {
        api.onVerification = { VerificationStatus(listOf(testCheck("vehicle", "rejected", "Insurance has expired")), "hosted") }
        val vm = vm()
        runCurrent()
        assertEquals(PapersPhase.Form, vm.state.value.phase)
        assertEquals("Insurance has expired", vm.state.value.note)
    }

    @Test
    fun approvedAndSubmitted_showTheirStates_andClearTheCopies() = runTest(dispatcher) {
        api.onVerification = { VerificationStatus(listOf(testCheck("vehicle", "approved")), "hosted") }
        assertEquals(PapersPhase.Approved, vm().also { runCurrent() }.state.value.phase)
        api.onVerification = { VerificationStatus(listOf(testCheck("vehicle", "submitted")), "hosted") }
        assertEquals(PapersPhase.Checking, vm().also { runCurrent() }.state.value.phase)
        assertTrue(files.cleared.all { it == "vehicle" })
        assertEquals(2, files.cleared.size)
    }

    @Test
    fun theTwoPapers_mayBeAPdf_butACarPhotoMayNot() {
        assertTrue(PaperSlot.Insurance.allowsPdf)
        assertTrue(PaperSlot.Ownership.allowsPdf)
        VehicleRules.carPhotos.forEach { assertFalse(it.allowsPdf) }
    }

    @Test
    fun aDraftOfSixFiles_comesBackAfterTheAppWasKilled() = runTest(dispatcher) {
        val first = vm()
        runCurrent()
        addAll(first)
        val second = vm()
        assertEquals(6, VehicleRules.added(second.state.value))
        assertTrue(second.state.value.files.getValue(PaperSlot.Insurance).isPdf)
        runCurrent()
        assertTrue(second.canSend(second.state.value))
    }

    @Test
    fun removingAFile_deletesTheCopy_andFreesTheSlot() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        add(vm, PaperSlot.Front)
        val path = vm.state.value.files.getValue(PaperSlot.Front).path
        vm.removeFile(PaperSlot.Front)
        assertFalse(java.io.File(path).exists())
        assertTrue(vm.state.value.files.isEmpty())
        assertNull(handle.get<String>("file:Front"))
    }

    @Test
    fun aFileTooBig_staysOutOfTheCount() = runTest(dispatcher) {
        files.next = PaperImport.Refused(MSG_OVER_SIZE)
        val vm = vm()
        runCurrent()
        add(vm, PaperSlot.Ownership)
        assertEquals(0, VehicleRules.added(vm.state.value))
        assertEquals(MSG_OVER_SIZE, vm.state.value.problems[PaperSlot.Ownership])
    }

    @Test
    fun offline_keepsAllSixFiles() = runTest(dispatcher) {
        api.onSubmitVehiclePapers = { throw IOException("offline") }
        val vm = vm()
        runCurrent()
        addAll(vm)
        vm.send(); runCurrent()
        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertEquals(6, VehicleRules.added(vm.state.value))
        assertEquals(6, files.filesLeft().size)
        assertTrue(vm.canSend(vm.state.value))
    }

    @Test
    fun alreadyBeingReviewed_409_showsBeingChecked() = runTest(dispatcher) {
        var loads = 0
        api.onVerification = {
            if (loads++ == 0) VerificationStatus(emptyList(), "hosted") else VerificationStatus(listOf(testCheck("vehicle", "submitted")), "hosted")
        }
        api.onSubmitVehiclePapers = { throw apiError(409, "this check is already being reviewed", "conflict") }
        val vm = vm()
        runCurrent()
        addAll(vm)
        vm.send(); runCurrent()
        assertEquals(PapersPhase.Checking, vm.state.value.phase)
    }

    @Test
    fun theDriverMeCallIsNotRepeatedOnce_thePlateIsKnown() = runTest(dispatcher) {
        var calls = 0
        api.onDriverMe = { calls++; testDriverMe() }
        handle["field:plate"] = "KJA999"
        vm()
        runCurrent()
        assertEquals(0, calls)
    }
}
