package ng.transporter.money

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import kotlinx.coroutines.CompletableDeferred
import ng.transporter.model.Bank
import ng.transporter.model.BankAccount
import ng.transporter.model.BankAccountResponse
import ng.transporter.model.BanksResponse
import ng.transporter.model.Transfer
import ng.transporter.model.TransfersResponse
import ng.transporter.network.BankAccountBody
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.apiError
import ng.transporter.ui.TransporterTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BankAccountScreenTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var api: FakeTransporterApi
    private val saved = BankAccount("057", "Zenith Bank", "4321", "TUNDE ADEYEMI")

    @Before
    fun setUp() {
        api = FakeTransporterApi()
        api.onBanks = { BanksResponse(listOf(Bank("044", "Access Bank"), Bank("057", "Zenith Bank"), Bank("058", "GTBank"))) }
    }

    private fun render(onBack: () -> Unit = {}) {
        val vm = BankAccountViewModel(api)
        compose.setContent { TransporterTheme { BankAccountScreen(onBack = onBack, vm = vm) } }
    }

    private fun waitForText(text: String) =
        compose.waitUntil(3_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun chooseZenith() {
        compose.onNodeWithTag("field:Bank").performClick()
        waitForText("Choose a bank")
        compose.onNodeWithText("Zenith Bank").performClick()
        compose.waitUntil(3_000) { compose.onAllNodesWithText("Choose a bank").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun whileLoading_showsTheHeadingAndNoForm() {
        val never = CompletableDeferred<BanksResponse>()
        api.onBanks = { never.await() }
        render()
        compose.onNodeWithText("Bank account").assertExists()
        compose.onNodeWithText("Save account").assertDoesNotExist()
    }

    @Test
    fun aLoadFailure_offersTryAgain() {
        api.onBanks = { throw IOException("offline") }
        render()
        waitForText("No connection. Check your internet and try again.")
        api.onBanks = { BanksResponse(listOf(Bank("044", "Access Bank"))) }
        compose.onNodeWithText("Try again").performClick()
        waitForText("Save account")
    }

    @Test
    fun theForm_hasItsWords_andAnInactiveButton() {
        render()
        waitForText("Save account")
        compose.onNodeWithText("Bank account").assertExists()
        compose.onNodeWithText("Refunds and payouts go here. It must be in your own name.").assertExists()
        compose.onNodeWithText("Choose your bank").assertExists()
        compose.onNodeWithText("Account number").assertExists()
        compose.onNodeWithText("Save account").assertIsNotEnabled()
    }

    @Test
    fun theBankSheet_listsBanks_filtersThem_andPicksOne() {
        render()
        waitForText("Save account")
        compose.onNodeWithTag("field:Bank").performClick()
        waitForText("Choose a bank")
        compose.onNodeWithText("Access Bank").assertExists()
        compose.onNodeWithText("GTBank").assertExists()
        compose.onNodeWithTag("field:Search banks").performTextInput("zen")
        compose.waitUntil(3_000) { compose.onAllNodesWithText("GTBank").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Zenith Bank").assertExists()
        compose.onNodeWithText("Zenith Bank").performClick()
        compose.waitUntil(3_000) { compose.onAllNodesWithText("Choose a bank").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("field:Bank").assertTextContains("Zenith Bank")
    }

    @Test
    fun aSearchWithNoMatch_saysSo() {
        render()
        waitForText("Save account")
        compose.onNodeWithTag("field:Bank").performClick()
        waitForText("Choose a bank")
        compose.onNodeWithTag("field:Search banks").performTextInput("zzz")
        waitForText("No bank matches that. Check the spelling.")
        compose.onNodeWithText("Access Bank").assertDoesNotExist()
    }

    @Test
    fun theNumber_takesOnlyDigits_andTheButtonWaitsForTen() {
        render()
        waitForText("Save account")
        chooseZenith()
        compose.onNodeWithTag("field:Account number").performTextInput("01a23-4567")
        compose.onNodeWithTag("field:Account number").assertTextContains("01234567")
        compose.onNodeWithText("Save account").assertIsNotEnabled()
        compose.onNodeWithTag("field:Account number").performTextInput("89012")
        compose.onNodeWithTag("field:Account number").assertTextContains("0123456789")
        compose.onNodeWithText("Save account").assertIsEnabled()
    }

    @Test
    fun saving_showsTheCheckingLine_thenTheSavedAccount() {
        val gate = CompletableDeferred<BankAccountResponse>()
        var sent: BankAccountBody? = null
        api.onSaveBankAccount = { sent = it; gate.await() }
        render()
        waitForText("Save account")
        chooseZenith()
        compose.onNodeWithTag("field:Account number").performTextInput("0123454321")
        compose.onNodeWithText("Save account").performClick()
        waitForText("Checking the name on this account")
        gate.complete(BankAccountResponse(saved))
        waitForText("Change account")
        assertEquals(BankAccountBody("057", "0123454321"), sent)
        compose.onNodeWithText("Zenith Bank").assertExists()
        compose.onNodeWithText("•••• 4321").assertExists()
        compose.onNodeWithText("TUNDE ADEYEMI").assertExists()
        compose.onNodeWithText("Saved.").assertExists()
        compose.onNodeWithText("0123454321").assertDoesNotExist()
        compose.onNodeWithText("Save account").assertDoesNotExist()
    }

    @Test
    fun whenMoneyWasWaiting_theSavedLineSaysItIsOnItsWay() {
        api.onTransfers = { TransfersResponse(listOf(Transfer(1, "refund", "b1", null, 250000, "ready", "2026-12-18T10:00:00Z"))) }
        api.onSaveBankAccount = { BankAccountResponse(saved) }
        render()
        waitForText("Save account")
        chooseZenith()
        compose.onNodeWithTag("field:Account number").performTextInput("0123454321")
        compose.onNodeWithText("Save account").performClick()
        waitForText("Saved. You can withdraw your money from Refunds and payouts.")
    }

    @Test
    fun aNameThatDoesNotMatch_showsUnderTheNumber() {
        api.onSaveBankAccount = { throw apiError(422, "this account is in the name AMAKA OBI. Use an account in your own name.", "name_mismatch") }
        render()
        waitForText("Save account")
        chooseZenith()
        compose.onNodeWithTag("field:Account number").performTextInput("0123454321")
        compose.onNodeWithText("Save account").performClick()
        waitForText("this account is in the name AMAKA OBI. Use an account in your own name.")
        compose.onNodeWithTag("field:Account number").assertTextContains("0123454321")
        compose.onNodeWithText("Save account").assertIsEnabled()
    }

    @Test
    fun aNumberTheBankDoesNotKnow_showsUnderTheNumber() {
        api.onSaveBankAccount = { throw apiError(400, "that account number wasn't found at Zenith Bank", "bad_request") }
        render()
        waitForText("Save account")
        chooseZenith()
        compose.onNodeWithTag("field:Account number").performTextInput("0123454321")
        compose.onNodeWithText("Save account").performClick()
        waitForText("that account number wasn't found at Zenith Bank")
    }

    @Test
    fun offline_showsAGeneralMessage() {
        api.onSaveBankAccount = { throw IOException("offline") }
        render()
        waitForText("Save account")
        chooseZenith()
        compose.onNodeWithTag("field:Account number").performTextInput("0123454321")
        compose.onNodeWithText("Save account").performClick()
        waitForText("No connection. Check your internet and try again.")
    }

    @Test
    fun aSavedAccount_showsFirst_andChangeOpensAnEmptyForm() {
        api.onBankAccount = { BankAccountResponse(saved) }
        render()
        waitForText("Change account")
        compose.onNodeWithText("Zenith Bank").assertExists()
        compose.onNodeWithText("•••• 4321").assertExists()
        compose.onNodeWithText("TUNDE ADEYEMI").assertExists()
        compose.onNodeWithText("Saved.").assertDoesNotExist()
        compose.onNodeWithText("Change account").performClick()
        waitForText("Save account")
        compose.onNodeWithText("Choose your bank").assertExists()
        compose.onNodeWithText("Change account").assertDoesNotExist()
    }

    @Test
    fun backButton_callsBack() {
        var backs = 0
        render(onBack = { backs++ })
        waitForText("Save account")
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, backs)
    }
}
