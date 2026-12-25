package ng.transporter.booking

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import ng.transporter.model.formatNaira
import ng.transporter.model.CancelRule
import ng.transporter.ui.TransporterTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BookingScreenTest {
    @get:Rule val compose = createComposeRule()
    private var cancelled = 0
    private var money = 0

    private fun show(s: BookingState, now: Instant = NOW) = compose.setContent {
        TransporterTheme { BookingContent(s, now, BookingActions(onCancel = { cancelled++ }, onOpenMoney = { money++ })) }
    }

    private fun state(status: String, seats: Int = 2) = BookingState(loading = false, booking = booking(status, seats))

    @Test
    fun waiting_showsWhereTheyAre_andThatNothingIsPaid() {
        show(state("pending"))
        compose.onNodeWithText("Adebayo has your request").assertExists()
        compose.onNodeWithText("You pay nothing until it's approved.").assertExists()
        compose.onNodeWithContentDescription("Step 1 of 3: Asked. Next: approved by the driver.").assertExists()
    }

    @Test
    fun paying_showsTheExactAmount_theAccount_andTheTimeLeft() {
        show(state("approved").copy(payTo = account()))
        compose.onNodeWithText("Your seats are approved").assertExists()
        compose.onNodeWithText("₦15,000", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("0123 456 789", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("28 minutes left").assertExists()
        compose.onNodeWithText("0123 456 789", useUnmergedTree = true).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Copied", useUnmergedTree = true).assertExists()
    }

    @Test
    fun oneSeat_isOneSeat() {
        show(state("approved", seats = 1).copy(payTo = account()))
        compose.onNodeWithText("Your seat is approved").assertExists()
        compose.onNodeWithText("Pay by bank transfer to keep it.").assertExists()
    }

    @Test
    fun tooLittle_asksForExactlyTheRest() {
        show(state("approved").copy(payTo = account(received = 1_000_000)))
        compose.onNodeWithText("We received ₦10,000. ₦5,000 is missing.", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("I've sent the ₦5,000").assertExists()
    }

    @Test
    fun checking_doesNotSayItIsPaid() {
        show(state("approved").copy(payTo = account(), saidSent = true))
        compose.onNodeWithText("Looking for your transfer", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("See the bank details again").assertExists()
        compose.onNodeWithText("Paid").assertDoesNotExist()
    }

    @Test
    fun afterTheDeadline_theAccountIsGone() {
        show(state("approved").copy(payTo = account()), now = Instant.parse(PAY_BY))
        compose.onNodeWithText("Time is up").assertExists()
        compose.onNodeWithText("0123 456 789", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("I've sent the money").assertDoesNotExist()
    }

    @Test
    fun paid_stampsTheTicket_andShowsTheCodeAndTheMeetingPoint() {
        show(state("confirmed"))
        compose.onNodeWithText("You're going to Lokoja").assertExists()
        compose.onNodeWithText("Paid").assertExists()
        compose.onNodeWithText("4 7 2 9", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Look for a Silver Corolla, ABC 123 XY", useUnmergedTree = true).assertExists()
    }

    @Test
    fun cancelling_saysWhatHappensToTheMoneyFirst() {
        show(state("confirmed"))
        compose.onNodeWithText("Cancel booking").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Give up your seats?").assertExists()
        compose.onNodeWithText("You get the full ₦15,000 back", substring = true).assertExists()
        assertEquals(0, cancelled)
        compose.onNodeWithText("Yes, cancel").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(1, cancelled)
    }

    @Test
    fun aRefund_saysWhereItReallyIs() {
        val b = booking("cancelled").copy(refundKobo = 1_500_000, refundStatus = "ready")
        show(BookingState(loading = false, booking = b))
        compose.onNodeWithText("₦15,000 is yours again. You can withdraw it.").assertExists()
        compose.onNodeWithText("Open Refunds and payouts").performScrollTo().performClick()
        assertEquals(1, money)
        assertEquals("₦15,000 was sent to your bank.", refundWords(b.copy(refundStatus = "sent")))
        assertNull(refundWords(booking("cancelled")))
    }

    @Test
    fun theEnds_offerAnotherRide_andNoCancel() {
        show(state("declined"))
        compose.onNodeWithText("Adebayo can't take you this time").assertExists()
        compose.onNodeWithText("Find another ride").assertExists()
        compose.onAllNodesWithText("Cancel booking").assertCountEquals(0)
    }

    @Test
    fun moneyIsWrittenToTheLastKobo_andTimeIsReadable() {
        assertEquals("₦15,000", nairaExact(1_500_000))
        assertEquals("₦15,000.50", nairaExact(1_500_050))
        assertEquals("15000.50", plainNaira(1_500_050))
        assertEquals("28:14", clockText(1694))
        assertEquals("1:02:03", clockText(3723))
        assertTrue("12345".chunkedAccount() == "12345")
    }

    @Test
    fun aLateCancellation_saysWhatIsLost_beforeAndWhenItHappens() {
        val rules = listOf(CancelRule(120, 50), CancelRule(1440, 75))
        assertEquals(
            "Cancel less than 24 hours before pickup and you get 75% back, or less than 2 hours before pickup and you get 50% back.",
            lateCancelWords(rules),
        )
        assertNull(lateCancelWords(emptyList()))
        show(BookingState(loading = false, booking = booking("confirmed").copy(cancelRefundKobo = 750_000, lateCancel = rules)))
        compose.onNodeWithText("Cancel booking").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Pickup is close, so you get ₦7,500 of your ₦15,000 back", substring = true).assertExists()
    }

    @Test
    fun afterTheTrip_theyRateTheDriver_once() {
        var stars = 0
        val done = booking("completed", trip = "completed")
        compose.setContent {
            TransporterTheme { BookingContent(BookingState(loading = false, booking = done), NOW, BookingActions(onRate = { stars = it })) }
        }
        compose.onNodeWithText("How was your trip with Adebayo?").assertExists()
        compose.onNodeWithText("Send rating").assertDoesNotExist()
        compose.onNodeWithContentDescription("4 stars").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Send rating").performScrollTo().performClick()
        assertEquals(4, stars)
    }

    @Test
    fun aGivenRating_isShown_notAskedAgain() {
        show(BookingState(loading = false, booking = booking("completed", trip = "completed").copy(myRating = 5)))
        compose.onNodeWithText("Thanks for rating Adebayo.").assertExists()
        compose.onNodeWithContentDescription("5 stars").assertExists()
    }

    @Test
    fun waiting_saysWhatHappensIfTheDriverNeverAnswers() {
        show(BookingState(loading = false, booking = booking("pending")))
        compose.onNodeWithText(answerWords("Adebayo")).performScrollTo().assertExists()
    }

    @Test
    fun aPaidSeat_saysWhatCancellingCostsNow() {
        val rules = listOf(CancelRule(120, 50))
        val full = booking("confirmed").copy(cancelRefundKobo = booking("confirmed").amountKobo, lateCancel = rules)
        assertEquals(
            "Plans change? Cancel now and you get the full ${formatNaira(full.amountKobo)} back. Cancel less than 2 hours before pickup and you get 50% back.",
            cancelNowWords(full),
        )
        assertEquals("It's now too close to pickup to get money back if you cancel.", cancelNowWords(full.copy(cancelRefundKobo = 0)))
        assertNull(cancelNowWords(full.copy(cancelRefundKobo = null)))
        show(BookingState(loading = false, booking = full.copy(tripStatus = "published")))
        compose.onNodeWithText("Plans change?", substring = true).performScrollTo().assertExists()
    }

    @Test
    fun aPaidSeat_offersToShareTheTrip_andToStop() {
        var shares = 0
        var stops = 0
        val paid = booking("confirmed").copy(tripStatus = "published")
        compose.setContent {
            TransporterTheme {
                BookingContent(
                    BookingState(loading = false, booking = paid), NOW,
                    BookingActions(onShare = { shares++ }, onStopSharing = { stops++ }),
                )
            }
        }
        compose.onNodeWithText("Share my trip").performScrollTo().performClick()
        assertEquals(1, shares)
        compose.onNodeWithText("Stop sharing").assertDoesNotExist()
        assertEquals(
            "I'm riding with Adebayo in a ${paid.driver.vehicle}, ABC 123 XY. Follow the car live until I get to Lokoja: https://x.test/share#t",
            shareText(paid, "https://x.test/share#t"),
        )
    }

    @Test
    fun aSharedTrip_canBeStopped() {
        var stops = 0
        compose.setContent {
            TransporterTheme {
                BookingContent(
                    BookingState(loading = false, booking = booking("confirmed").copy(shareUrl = "https://x.test/share#t")), NOW,
                    BookingActions(onStopSharing = { stops++ }),
                )
            }
        }
        compose.onNodeWithText("Your trip is shared").performScrollTo().assertExists()
        compose.onNodeWithText("Stop sharing").performScrollTo().performClick()
        assertEquals(1, stops)
    }
}
