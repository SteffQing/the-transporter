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
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CompletableDeferred
import ng.transporter.network.VerificationStatus
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.apiError
import ng.transporter.ui.TransporterTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LicenceScreenTest {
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
        val vm = LicenceViewModel(api, files, handle)
        compose.setContent {
            TransporterTheme { LicenceScreen(onBack = onBack, vm = vm, pickers = { fakePickers(it) }) }
        }
    }

    private fun waitForText(text: String) =
        compose.waitUntil(3_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForDescription(text: String) =
        compose.waitUntil(3_000) { compose.onAllNodesWithContentDescription(text).fetchSemanticsNodes().isNotEmpty() }

    private fun fillTheForm() {
        compose.onNodeWithTag("field:Licence number").performTextInput("ab12345")
        compose.onNodeWithTag("field:Day").performTextInput("14")
        compose.onNodeWithTag("field:Month").performTextInput("03")
        compose.onNodeWithTag("field:Year").performTextInput("1992")
        compose.onNodeWithContentDescription("Front of your licence, not added").performClick()
        waitForText("Choose from phone")
        compose.onNodeWithText("Choose from phone").performClick()
        waitForDescription("Front of your licence, added")
    }

    @Test
    fun whileLoading_showsPlaceholders() {
        val never = CompletableDeferred<VerificationStatus>()
        api.onVerification = { never.await() }
        render()
        compose.onNodeWithTag("papers:loading").assertExists()
        compose.onNodeWithText("Send for checking").assertDoesNotExist()
    }

    @Test
    fun aLoadFailure_showsTheMessage_andTryAgainShowsTheForm() {
        api.onVerification = { throw IOException("offline") }
        render()
        waitForText("No connection. Check your internet and try again.")
        api.onVerification = { VerificationStatus(emptyList(), "hosted") }
        compose.onNodeWithText("Try again").performClick()
        waitForText("Send for checking")
    }

    @Test
    fun theForm_showsItsWordsAndAnInactiveButton() {
        render()
        waitForText("Send for checking")
        compose.onNodeWithText("Driver's licence").assertExists()
        compose.onNodeWithText("Riders only see that it was checked. Your photo is deleted after the review.").assertExists()
        compose.onNodeWithText("Licence number").assertExists()
        compose.onNodeWithText("Date of birth").assertExists()
        compose.onNodeWithText("All four corners in view, no glare.").assertExists()
        compose.onNodeWithContentDescription("Front of your licence, not added").assertExists()
        compose.onNodeWithText("Send for checking").assertIsNotEnabled()
    }

    @Test
    fun aCompleteForm_enablesTheButton_andSendingShowsBeingChecked() {
        render()
        waitForText("Send for checking")
        fillTheForm()
        compose.onNodeWithTag("field:Licence number").assertTextContains("AB12345")
        compose.onNodeWithText("Send for checking").assertIsEnabled().performClick()
        waitForText("We're checking your licence")
        compose.onNodeWithText("This usually doesn't need anything more from you. We'll show the answer here.").assertExists()
        compose.onNodeWithText("Send for checking").assertDoesNotExist()
    }

    @Test
    fun beingChecked_doneGoesBack() {
        api.onVerification = { VerificationStatus(listOf(checkOf("licence", "submitted")), "hosted") }
        var backs = 0
        render(onBack = { backs++ })
        waitForText("We're checking your licence")
        compose.onNodeWithText("Done").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun approved_saysSo() {
        api.onVerification = { VerificationStatus(listOf(checkOf("licence", "approved")), "hosted") }
        var backs = 0
        render(onBack = { backs++ })
        waitForText("Licence approved")
        compose.onNodeWithText("Done").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun needsFixing_showsTheReviewersNoteAboveTheForm() {
        api.onVerification = { VerificationStatus(listOf(checkOf("licence", "rejected", "The photo is blurry")), "hosted") }
        render()
        waitForText("This needs fixing")
        compose.onNodeWithText("The photo is blurry").assertExists()
        compose.onNodeWithText("Send for checking").assertExists()
    }

    @Test
    fun needsFixing_withoutANote_asksForAClearerPhoto() {
        api.onVerification = { VerificationStatus(listOf(checkOf("licence", "rejected", "")), "hosted") }
        render()
        waitForText("This needs fixing")
        compose.onNodeWithText("Send a clearer photo.").assertExists()
    }

    @Test
    fun aDateThatIsNotRealOrNotAnAdult_showsHowToWriteIt() {
        render()
        waitForText("Send for checking")
        compose.onNodeWithTag("field:Day").performTextInput("31")
        compose.onNodeWithTag("field:Month").performTextInput("02")
        compose.onNodeWithTag("field:Year").performTextInput("1992")
        waitForText("Enter your date of birth like 14 03 1992.")
    }

    @Test
    fun aGoodDate_showsNoDateError() {
        render()
        waitForText("Send for checking")
        compose.onNodeWithTag("field:Day").performTextInput("14")
        compose.onNodeWithTag("field:Month").performTextInput("03")
        compose.onNodeWithTag("field:Year").performTextInput("1992")
        compose.waitForIdle()
        compose.onNodeWithText("Enter your date of birth like 14 03 1992.").assertDoesNotExist()
    }

    @Test
    fun theSheet_offersAPhotoOrTheGallery_butNoPdfForALicence() {
        render()
        waitForText("Send for checking")
        compose.onNodeWithContentDescription("Front of your licence, not added").performClick()
        waitForText("Take a photo")
        compose.onNodeWithText("Choose from phone").assertExists()
        compose.onNodeWithText("Choose a PDF").assertDoesNotExist()
    }

    @Test
    fun takingAPhoto_fillsTheTile() {
        render()
        waitForText("Send for checking")
        compose.onNodeWithContentDescription("Front of your licence, not added").performClick()
        waitForText("Take a photo")
        compose.onNodeWithText("Take a photo").performClick()
        waitForDescription("Front of your licence, added")
        compose.onNodeWithText("Change").assertExists()
        compose.onNodeWithText("Remove").assertExists()
    }

    @Test
    fun removingThePhoto_emptiesTheTile_andDisablesTheButton() {
        render()
        waitForText("Send for checking")
        fillTheForm()
        compose.onNodeWithContentDescription("Remove Front of your licence").performClick()
        waitForDescription("Front of your licence, not added")
        compose.onNodeWithText("Send for checking").assertIsNotEnabled()
    }

    @Test
    fun aPhotoThatIsTooBig_saysSoUnderTheTile() {
        files.next = PaperImport.Refused(MSG_OVER_SIZE)
        render()
        waitForText("Send for checking")
        compose.onNodeWithContentDescription("Front of your licence, not added").performClick()
        waitForText("Choose from phone")
        compose.onNodeWithText("Choose from phone").performClick()
        waitForText("That file is over 5 MB. Choose a smaller one.")
        compose.onNodeWithContentDescription("Front of your licence, not added").assertExists()
    }

    @Test
    fun bothConsents_areShownOneAfterTheOther_thenTheLicenceGoes() {
        var calls = 0
        api.onSubmitLicence = {
            when (calls++) {
                0 -> throw apiError(403, "agree first", "consent_required:identity_check")
                1 -> throw apiError(403, "agree first", "consent_required:privacy_notice")
                else -> checkOf("licence", "submitted")
            }
        }
        render()
        waitForText("Send for checking")
        fillTheForm()
        compose.onNodeWithText("Send for checking").performClick()
        waitForText("Identity check")
        compose.onNodeWithText("We keep your data safe.").assertExists()
        compose.onNodeWithText("Cancel").assertExists()
        compose.onNodeWithText("Agree and continue").performClick()
        waitForText("Privacy notice")
        compose.onNodeWithText("Agree and continue").performClick()
        waitForText("We're checking your licence")
        assertEquals(3, calls)
    }

    @Test
    fun cancellingAConsent_closesIt_andKeepsTheForm() {
        api.onSubmitLicence = { throw apiError(403, "agree first", "consent_required:identity_check") }
        render()
        waitForText("Send for checking")
        fillTheForm()
        compose.onNodeWithText("Send for checking").performClick()
        waitForText("Agree and continue")
        compose.onNodeWithText("Cancel").performClick()
        compose.waitUntil(3_000) { compose.onAllNodesWithText("Agree and continue").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("field:Licence number").assertTextContains("AB12345")
        compose.onNodeWithText("Send for checking").assertIsEnabled()
    }

    @Test
    fun alreadyBeingReviewed_409_showsBeingChecked() {
        var loads = 0
        api.onVerification = {
            if (loads++ == 0) VerificationStatus(emptyList(), "hosted") else VerificationStatus(listOf(checkOf("licence", "submitted")), "hosted")
        }
        api.onSubmitLicence = { throw apiError(409, "this check is already being reviewed", "conflict") }
        render()
        waitForText("Send for checking")
        fillTheForm()
        compose.onNodeWithText("Send for checking").performClick()
        waitForText("We're checking your licence")
    }

    @Test
    fun offline_showsAPlainMessage_andKeepsTheForm() {
        api.onSubmitLicence = { throw IOException("offline") }
        render()
        waitForText("Send for checking")
        fillTheForm()
        compose.onNodeWithText("Send for checking").performClick()
        waitForText("No connection. Check your internet and try again.")
        compose.onNodeWithTag("field:Licence number").assertTextContains("AB12345")
        compose.onNodeWithContentDescription("Front of your licence, added").assertExists()
        compose.onNodeWithText("Send for checking").assertIsEnabled()
    }

    @Test
    fun aRestoredDraft_showsTheTypedFieldsAndThePhoto() {
        val kept = File(files.dir, "licence-licence-9.jpg").apply { writeBytes(ByteArray(8) { 2 }) }
        val handle = SavedStateHandle(
            mapOf(
                "field:number" to "AB12345", "field:day" to "14", "field:month" to "03", "field:year" to "1992",
                "file:Licence" to kept.path, "name:Licence" to "Photo",
            ),
        )
        render(handle)
        waitForText("Send for checking")
        compose.onNodeWithTag("field:Licence number").assertTextContains("AB12345")
        compose.onNodeWithTag("field:Year").assertTextContains("1992")
        compose.onNodeWithContentDescription("Front of your licence, added").assertExists()
        compose.onNodeWithText("Send for checking").assertIsEnabled()
    }

    @Test
    fun backButton_callsBack() {
        var backs = 0
        render(onBack = { backs++ })
        waitForText("Send for checking")
        compose.onNodeWithContentDescription("Back").performClick()
        assertTrue(backs == 1)
    }
}
