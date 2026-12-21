package ng.transporter.papers

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CompletableDeferred
import ng.transporter.network.VerificationStatus
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.apiError
import ng.transporter.testing.testCheck
import ng.transporter.ui.TransporterTheme
import okhttp3.MultipartBody
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VehiclePapersScreenTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var api: FakeTransporterApi
    private lateinit var files: FakePaperFiles

    @Before
    fun setUp() {
        api = FakeTransporterApi()
        files = FakePaperFiles(tmp.newFolder())
    }

    private fun render(handle: SavedStateHandle = SavedStateHandle(), onBack: () -> Unit = {}) {
        val vm = VehiclePapersViewModel(api, files, handle)
        compose.setContent {
            TransporterTheme { VehiclePapersScreen(onBack = onBack, vm = vm, pickers = { fakePickers(it) }) }
        }
    }

    private fun waitForText(text: String) =
        compose.waitUntil(3_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForDescription(text: String) =
        compose.waitUntil(3_000) { compose.onAllNodesWithContentDescription(text).fetchSemanticsNodes().isNotEmpty() }

    /** Taps the tile and picks from the phone (or a PDF for the papers). */
    private fun addTo(label: String, source: String = "Choose from phone") {
        compose.onNodeWithContentDescription("$label, not added").performScrollTo().performClick()
        waitForText(source)
        compose.onNodeWithText(source).performClick()
        waitForDescription("$label, added")
    }

    private fun addAllSix() {
        listOf("Front", "Back", "Side", "Inside", "Proof of ownership").forEach { addTo(it) }
        addTo("Insurance certificate", "Choose a PDF")
    }

    @Test
    fun whileLoading_showsPlaceholders() {
        val never = CompletableDeferred<VerificationStatus>()
        api.onVerification = { never.await() }
        render()
        compose.onNodeWithTag("papers:loading").assertExists()
    }

    @Test
    fun aLoadFailure_offersTryAgain() {
        api.onVerification = { throw IOException("offline") }
        render()
        waitForText("No connection. Check your internet and try again.")
        compose.onNodeWithText("Vehicle papers").assertExists()
        api.onVerification = { VerificationStatus(emptyList(), "hosted") }
        compose.onNodeWithText("Try again").performClick()
        waitForText("Send for checking")
    }

    @Test
    fun theForm_hasThePlatePrefilled_theSections_andTheCountAtZeroOfSix() {
        render()
        waitForText("Send for checking")
        compose.onNodeWithTag("field:Plate number").assertTextContains("ABC123")
        compose.onNodeWithText("Photos of your car").assertExists()
        compose.onNodeWithText("Papers").assertExists()
        listOf("Front", "Back", "Side", "Inside", "Insurance certificate", "Proof of ownership").forEach {
            compose.onNodeWithContentDescription("$it, not added").performScrollTo().assertExists()
        }
        compose.onNodeWithText("Or a signed letter from the owner").performScrollTo().assertExists()
        compose.onNodeWithTag("field:Insurance policy number").performScrollTo().assertExists()
        compose.onNodeWithText("0 of 6 added").assertExists()
        compose.onNodeWithText("Send for checking").assertIsNotEnabled()
    }

    @Test
    fun theCountGrows_andTheButtonWaitsForAllSix() {
        render()
        waitForText("Send for checking")
        addTo("Front")
        addTo("Back")
        addTo("Side")
        addTo("Inside")
        compose.onNodeWithText("4 of 6 added").assertExists()
        compose.onNodeWithText("Send for checking").assertIsNotEnabled()
        addTo("Insurance certificate", "Choose a PDF")
        compose.onNodeWithText("Send for checking").assertIsNotEnabled()
        addTo("Proof of ownership")
        compose.onNodeWithText("6 of 6 added").assertExists()
        compose.onNodeWithText("Send for checking").assertIsEnabled()
    }

    @Test
    fun papers_offerAPdf_butCarPhotosDoNot() {
        render()
        waitForText("Send for checking")
        compose.onNodeWithContentDescription("Insurance certificate, not added").performScrollTo().performClick()
        waitForText("Choose a PDF")
        compose.onNodeWithText("Take a photo").assertExists()
        compose.onNodeWithText("Choose from phone").assertExists()
    }

    @Test
    fun aCarPhoto_offersNoPdf() {
        render()
        waitForText("Send for checking")
        compose.onNodeWithContentDescription("Front, not added").performScrollTo().performClick()
        waitForText("Take a photo")
        compose.onNodeWithText("Choose a PDF").assertDoesNotExist()
    }

    @Test
    fun aPdfTile_showsItsName_andChangeAndRemoveWork() {
        render()
        waitForText("Send for checking")
        addTo("Insurance certificate", "Choose a PDF")
        compose.onNodeWithText("policy.pdf").assertExists()
        compose.onNodeWithText("PDF").assertExists()
        compose.onNodeWithContentDescription("Remove Insurance certificate").performScrollTo().performClick()
        waitForDescription("Insurance certificate, not added")
    }

    @Test
    fun sending_goesThroughBeingChecked() {
        var sent: List<MultipartBody.Part> = emptyList()
        api.onSubmitVehiclePapers = { sent = it; testCheck(kind = "vehicle") }
        render()
        waitForText("Send for checking")
        addAllSix()
        compose.onNodeWithText("Send for checking").performClick()
        waitForText("We're checking your vehicle papers")
        compose.onNodeWithText("This usually doesn't need anything more from you. We'll show the answer here.").assertExists()
        assertEquals(7, partNames(sent).size)
    }

    @Test
    fun approved_saysVehicleApproved() {
        api.onVerification = { VerificationStatus(listOf(testCheck("vehicle", "approved")), "hosted") }
        render()
        waitForText("Vehicle approved")
        compose.onNodeWithText("Done").assertExists()
    }

    @Test
    fun beingChecked_doneGoesBack() {
        api.onVerification = { VerificationStatus(listOf(testCheck("vehicle", "submitted")), "hosted") }
        var backs = 0
        render(onBack = { backs++ })
        waitForText("We're checking your vehicle papers")
        compose.onNodeWithText("Done").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun needsFixing_showsTheNote() {
        api.onVerification = { VerificationStatus(listOf(testCheck("vehicle", "rejected", "Insurance has expired")), "hosted") }
        render()
        waitForText("This needs fixing")
        compose.onNodeWithText("Insurance has expired").assertExists()
    }

    @Test
    fun consentIsAsked_thenTheSendRepeats() {
        var calls = 0
        api.onSubmitVehiclePapers = {
            if (calls++ == 0) throw apiError(403, "agree first", "consent_required:privacy_notice") else testCheck(kind = "vehicle")
        }
        render()
        waitForText("Send for checking")
        addAllSix()
        compose.onNodeWithText("Send for checking").performClick()
        waitForText("Agree and continue")
        compose.onNodeWithText("Agree and continue").performClick()
        waitForText("We're checking your vehicle papers")
        assertEquals(2, calls)
    }

    @Test
    fun offline_keepsAllSixPhotos() {
        api.onSubmitVehiclePapers = { throw IOException("offline") }
        render()
        waitForText("Send for checking")
        addAllSix()
        compose.onNodeWithText("Send for checking").performClick()
        waitForText("No connection. Check your internet and try again.")
        compose.onNodeWithText("6 of 6 added").assertExists()
        compose.onNodeWithText("Send for checking").assertIsEnabled()
    }

    @Test
    fun aFileTooBig_isExplainedUnderItsTile() {
        files.next = PaperImport.Refused(MSG_OVER_SIZE)
        render()
        waitForText("Send for checking")
        compose.onNodeWithContentDescription("Side, not added").performScrollTo().performClick()
        waitForText("Choose from phone")
        compose.onNodeWithText("Choose from phone").performClick()
        waitForText("That file is over 5 MB. Choose a smaller one.")
        compose.onNodeWithText("0 of 6 added").assertExists()
    }

    @Test
    fun aRestoredDraft_showsItsFilesAndTheCount() {
        val a = java.io.File(files.dir, "vehicle-front-1.jpg").apply { writeBytes(ByteArray(8) { 2 }) }
        val b = java.io.File(files.dir, "vehicle-insurance-2.pdf").apply { writeBytes(ByteArray(8) { 2 }) }
        val handle = SavedStateHandle(
            mapOf(
                "field:plate" to "KJA999", "field:policy" to "P-1",
                "file:Front" to a.path, "name:Front" to "Photo",
                "file:Insurance" to b.path, "name:Insurance" to "policy.pdf",
            ),
        )
        render(handle)
        waitForText("Send for checking")
        compose.onNodeWithTag("field:Plate number").assertTextContains("KJA999")
        compose.onNodeWithTag("field:Insurance policy number").performScrollTo().assertTextContains("P-1")
        compose.onNodeWithText("2 of 6 added").assertExists()
        compose.onNodeWithContentDescription("Front, added").assertExists()
        compose.onNodeWithText("policy.pdf").performScrollTo().assertExists()
    }

    @Test
    fun typingThePlate_uppercasesIt() {
        api.onDriverMe = { throw IOException("offline") }
        render()
        waitForText("Send for checking")
        compose.onNodeWithTag("field:Plate number").performTextInput("kja 123")
        compose.onNodeWithTag("field:Plate number").assertTextContains("KJA 123")
    }
}
