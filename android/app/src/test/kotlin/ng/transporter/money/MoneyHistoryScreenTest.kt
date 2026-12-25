package ng.transporter.money

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.CompletableDeferred
import ng.transporter.model.BankAccount
import ng.transporter.model.BankAccountResponse
import ng.transporter.model.Transfer
import ng.transporter.model.TransfersResponse
import ng.transporter.model.WithdrawResponse
import ng.transporter.model.formatTripDay
import ng.transporter.testing.FakeTransporterApi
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
class MoneyHistoryScreenTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var api: FakeTransporterApi
    private val created = "2026-12-18T10:00:00Z"

    @Before
    fun setUp() {
        api = FakeTransporterApi()
    }

    private fun transfer(id: Long, status: String, kobo: Long, kind: String = "refund") =
        Transfer(id, kind, if (kind == "refund") "b$id" else null, if (kind == "payout") "t$id" else null, kobo, status, created)

    private fun render(onBack: () -> Unit = {}, onAddBank: () -> Unit = {}) {
        val vm = MoneyHistoryViewModel(api)
        compose.setContent { TransporterTheme { MoneyHistoryScreen(onBack = onBack, onAddBank = onAddBank, vm = vm) } }
    }

    private fun waitForText(text: String) =
        compose.waitUntil(3_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun whileLoading_showsPlaceholders() {
        val never = CompletableDeferred<TransfersResponse>()
        api.onTransfers = { never.await() }
        render()
        compose.onNodeWithText("Refunds and payouts").assertExists()
        compose.onNodeWithTag("money:loading").assertExists()
    }

    @Test
    fun nothingYet_showsTheQuietPanel() {
        render()
        waitForText("Nothing here yet")
        compose.onNodeWithText("Refunds and trip payouts show up here.").assertExists()
        compose.onNodeWithText("Refunds and payouts").assertExists()
    }

    @Test
    fun aFailure_showsTheMessage_andTryAgainLoads() {
        api.onTransfers = { throw IOException("offline") }
        render()
        waitForText("No connection. Check your internet and try again.")
        api.onTransfers = { TransfersResponse(listOf(transfer(1, "sent", 120000))) }
        compose.onNodeWithText("Try again").performClick()
        waitForText("Sent to your bank")
    }

    @Test
    fun everyRow_saysWhatItIsWhereItStandsAndHowMuch() {
        api.onTransfers = {
            TransfersResponse(
                listOf(
                    transfer(3, "sent", 750000, "payout"),
                    transfer(2, "queued", 120000),
                    transfer(1, "ready", 50000),
                ),
            )
        }
        api.onBankAccount = { BankAccountResponse(BankAccount("057", "Zenith Bank", "4321", "TUNDE ADEYEMI")) }
        render()
        waitForText("Trip payout")
        compose.onAllNodesWithText("Refund").assertCountEquals(2)
        compose.onAllNodesWithText("Trip payout").assertCountEquals(1)
        compose.onNodeWithText("Sent to your bank").assertExists()
        compose.onNodeWithText("On its way").assertExists()
        // On the row, and on the card with the button.
        compose.onAllNodesWithText("Ready to withdraw").assertCountEquals(2)
        compose.onNodeWithText("₦7,500").assertExists()
        compose.onNodeWithText("₦1,200").assertExists()
        compose.onAllNodesWithText("₦500").assertCountEquals(2)
        compose.onAllNodesWithText(formatTripDay(created)).assertCountEquals(3)
    }

    @Test
    fun waitingMoney_withNoBank_showsTheCard_andItsButtonAddsABank() {
        api.onTransfers = {
            TransfersResponse(listOf(transfer(1, "ready", 150000), transfer(2, "ready", 100000, "payout"), transfer(3, "sent", 900000)))
        }
        var added = 0
        render(onAddBank = { added++ })
        waitForText("Add your bank details")
        compose.onNodeWithText("₦2,500 is yours. We need an account to send it to.").assertExists()
        compose.onNodeWithText("Add bank account").performClick()
        assertEquals(1, added)
    }

    @Test
    fun waitingMoney_withABank_showsNoCard() {
        api.onTransfers = { TransfersResponse(listOf(transfer(1, "ready", 150000))) }
        api.onBankAccount = { BankAccountResponse(BankAccount("057", "Zenith Bank", "4321", "TUNDE ADEYEMI")) }
        render()
        waitForText("Withdraw")
        compose.onNodeWithText("Add your bank details").assertDoesNotExist()
    }

    @Test
    fun noWaitingMoney_showsNoCard() {
        api.onTransfers = { TransfersResponse(listOf(transfer(1, "queued", 150000))) }
        render()
        waitForText("On its way")
        compose.onNodeWithText("Add your bank details").assertDoesNotExist()
    }

    @Test
    fun backButton_callsBack() {
        var backs = 0
        render(onBack = { backs++ })
        waitForText("Nothing here yet")
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun withdrawalApprovedAtOnce_saysItIsOnItsWay() {
        api.onTransfers = { TransfersResponse(listOf(transfer(1, "ready", 750000))) }
        api.onBankAccount = { BankAccountResponse(BankAccount("057", "Zenith Bank", "4321", "TUNDE ADEYEMI")) }
        api.onWithdraw = { WithdrawResponse(750_000, listOf(transfer(1, "queued", 750000))) }
        render()
        waitForText("Withdraw")
        compose.onNodeWithText("Withdraw").performClick()
        waitForText("Your ₦7,500 is on its way to your bank.")
    }

    @Test
    fun readyMoney_isWithdrawnWithTheButton_andOnlyThen() {
        api.onTransfers = { TransfersResponse(listOf(transfer(1, "ready", 750000), transfer(2, "ready", 250000, "payout"))) }
        api.onBankAccount = { BankAccountResponse(BankAccount("057", "Zenith Bank", "4321", "TUNDE ADEYEMI")) }
        var asked = 0
        api.onWithdraw = { asked++; WithdrawResponse(1_000_000, listOf(transfer(1, "requested", 750000), transfer(2, "requested", 250000, "payout"))) }
        render()
        waitForText("₦10,000")
        compose.onNodeWithText("To Zenith Bank, •••• 4321").assertExists()
        assertEquals(0, asked)
        compose.onNodeWithText("Withdraw").performClick()
        waitForText("We're checking your ₦10,000 withdrawal. Once it's approved, we send it to your bank.")
        compose.onAllNodesWithText("Waiting for approval").assertCountEquals(2)
        compose.onNodeWithText("Withdraw").assertDoesNotExist()
        assertEquals(1, asked)
    }

    @Test
    fun readyMoney_withNoBank_asksForOneFirst() {
        api.onTransfers = { TransfersResponse(listOf(transfer(1, "ready", 750000))) }
        render()
        waitForText("Add your bank details")
        compose.onNodeWithText("Withdraw").assertDoesNotExist()
    }

    @Test
    fun aWithdrawalThatCameBack_saysWhy_andCanBeAskedForAgain() {
        api.onTransfers = { TransfersResponse(listOf(transfer(1, "ready", 750000).copy(note = "We're still checking this trip."))) }
        api.onBankAccount = { BankAccountResponse(BankAccount("057", "Zenith Bank", "4321", "TUNDE ADEYEMI")) }
        render()
        waitForText("We're still checking this trip.")
        compose.onNodeWithText("Withdraw").assertExists()
    }
}
