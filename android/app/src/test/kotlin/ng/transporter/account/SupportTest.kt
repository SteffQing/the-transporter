package ng.transporter.account

import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import ng.transporter.model.PassengerBooking
import ng.transporter.model.PlannedStop
import ng.transporter.network.SupportContacts
import ng.transporter.onboarding.Routes
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testSession
import ng.transporter.ui.TransporterTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SupportTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val api = FakeTransporterApi()
    private val opened = mutableListOf<String>()
    private val sessions = InMemorySessionStore(testSession())
    private val ride = PassengerBooking(
        "b1", status = "confirmed", tripStatus = "published",
        board = PlannedStop(name = "Zuba", at = "2026-12-22T07:00:00Z"), alight = PlannedStop(name = "Ganaja"),
    )
    private val mum = TrustedContact("Mum", "08031234567")

    private class MemoryContacts : TrustedContacts {
        val saved = mutableMapOf<String, List<TrustedContact>>()
        override fun load(userId: String) = saved[userId].orEmpty()
        override fun save(userId: String, contacts: List<TrustedContact>) { saved[userId] = contacts }
    }

    private fun waitForText(text: String) =
        compose.waitUntil(4_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForNoText(text: String) =
        compose.waitUntil(4_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }

    private fun support(nextRide: PassengerBooking? = null) {
        compose.setContent { TransporterTheme { SupportScreen({}, SupportViewModel(api), nextRide) } }
    }

    private fun safety(next: PassengerBooking? = null, contacts: List<TrustedContact> = emptyList(), whatsapp: String = "") {
        compose.setContent { TransporterTheme { SafetyScreen(next, contacts, whatsapp, {}, { opened += it }) } }
    }

    private fun lastStarted(): Intent = shadowOf(compose.activity).nextStartedActivity

    // ---- Support ----

    @Test
    fun writingToUs_opensWhatsApp() {
        api.onSupport = { SupportContacts(whatsapp = "+234 800 000 0000") }
        support()
        waitForText("Chat with us on WhatsApp")
        compose.onNodeWithText("We reply on WhatsApp.").assertExists()
        compose.onNodeWithText("Chat with us on WhatsApp").performClick()
        assertEquals("https://wa.me/2348000000000", lastStarted().dataString)
        assertEquals("https://wa.me/2348000000000?text=My%20ride", whatsAppLink("+2348000000000", "My ride").toString())
    }

    @Test
    fun email_isTheSecondChoice() {
        api.onSupport = { SupportContacts(email = "help@example.com", whatsapp = "+2348000000000") }
        support()
        waitForText("Email us")
        compose.onNodeWithText("help@example.com").assertExists()
        compose.onNodeWithText("Email us").performClick()
        val sent = lastStarted()
        assertEquals(Intent.ACTION_SENDTO, sent.action)
        assertEquals("mailto:help@example.com", sent.dataString)
    }

    @Test
    fun withoutContacts_thereAreNoContactButtons_butTheAnswersStay() {
        support()
        compose.onNodeWithText("Support").assertExists()
        compose.onNodeWithText("Chat with us on WhatsApp").assertDoesNotExist()
        compose.onNodeWithText("Email us").assertDoesNotExist()
        compose.onNodeWithText("How do I cancel?").performScrollTo().assertExists()
    }

    @Test
    fun questions_areGroupedUnderShortHeadings() {
        support()
        listOf("Paying and seats", "Refunds and payouts", "Cancelling", "Driving with us").forEach {
            compose.onNodeWithText(it).performScrollTo().assertExists()
        }
        assertEquals(4, SUPPORT_FAQ.size)
    }

    @Test
    fun anAnswer_opensWhenTheQuestionIsTapped_andClosesWhenTappedAgain() {
        support()
        val answer = "Open the booking from Trips. It shows what you get back before you cancel."
        compose.onNodeWithText(answer).assertDoesNotExist()
        compose.onNodeWithText("How do I cancel?").performScrollTo().performClick()
        waitForText(answer)
        compose.onNodeWithText("How do I cancel?").performClick()
        waitForNoText(answer)
    }

    @Test
    fun theQuestions_coverPayingRefundsCancellingAndDriving() {
        support()
        listOf(
            "I paid but my seat isn't confirmed",
            "How do I get my money back?",
            "How do I cancel?",
            "How do I become a driver?",
            "When do payouts arrive?",
        ).forEach { compose.onNodeWithText(it).performScrollTo().assertExists() }
        compose.onNodeWithText("When do payouts arrive?").performClick()
        waitForText("After a rider has paid, your share shows under Refunds and payouts. Add your bank account, tap Withdraw, and we check it before it goes to your bank.")
    }

    @Test
    fun withARideComingUp_supportCanHelpWithIt_onWhatsApp() {
        api.onSupport = { SupportContacts(whatsapp = "+2348000000000") }
        support(ride)
        waitForText("Get help with your next ride")
        compose.onNodeWithText("Get help with your next ride").performClick()
        val sent = lastStarted()
        assertTrue(sent.dataString.orEmpty().startsWith("https://wa.me/2348000000000?text="))
        val text = Uri.parse(sent.dataString).getQueryParameter("text").orEmpty()
        assertTrue(text, text.startsWith("I need help with my ride. "))
        assertTrue(text, text.contains("Zuba"))
    }

    @Test
    fun withoutARide_thereIsNoRideHelp() {
        api.onSupport = { SupportContacts(whatsapp = "+2348000000000") }
        support()
        waitForText("Chat with us on WhatsApp")
        compose.onNodeWithText("Get help with your next ride").assertDoesNotExist()
    }

    // ---- Safety ----

    @Test
    fun trustedContacts_areKeptPerPerson_andNotTwice() {
        val store = MemoryContacts()
        val vm = TrustedContactsViewModel(sessions, store)
        compose.runOnIdle {
            vm.add("Mum", "0803 123 4567")
            vm.add("Mum again", "08031234567")
        }
        compose.waitUntil(4_000) { store.saved.isNotEmpty() }
        assertEquals(listOf(TrustedContact("Mum", "08031234567")), store.saved.values.single())
        assertEquals("You already added this number.", vm.state.value.error)
        assertNull(cleanPhone("Mum"))
        assertEquals("+2348031234567", cleanPhone("+234 803 123 4567"))
    }

    @Test
    fun safety_putsTheEmergencyCardFirst_andCallsOneOneTwo() {
        safety()
        compose.onNodeWithText("In danger right now?").assertExists()
        compose.onNodeWithText("Alert my trusted contacts").assertDoesNotExist()
        compose.onNodeWithText("Call 112").performClick()
        val sent = lastStarted()
        assertEquals(Intent.ACTION_DIAL, sent.action)
        assertEquals("tel:112", sent.dataString)
    }

    @Test
    fun safety_offersToAlertTrustedContacts() {
        safety(ride, listOf(mum))
        compose.onNodeWithText("Alert my trusted contacts").performScrollTo().performClick()
        val sent = lastStarted()
        assertEquals("smsto:08031234567", sent.dataString)
        assertTrue(sent.getStringExtra("sms_body").orEmpty().startsWith("I need help."))
        compose.onNodeWithText("Trusted contacts").performScrollTo().performClick()
        compose.onNodeWithText("Boarding code").assertDoesNotExist()
        assertEquals(listOf(Routes.TRUSTED_CONTACTS), opened)
        assertTrue(helpMessage(ride).startsWith("I need help."))
    }

    @Test
    fun safety_withNoRide_hasNoRideGroup() {
        safety(contacts = listOf(mum))
        compose.onNodeWithText("On a ride").assertDoesNotExist()
        compose.onNodeWithText("Share my ride").assertDoesNotExist()
        compose.onNodeWithText("Text my ride to trusted contacts").assertDoesNotExist()
    }

    @Test
    fun safety_withARide_canShareIt_andTextItToContacts() {
        safety(ride, listOf(mum))
        compose.onNodeWithText("On a ride").performScrollTo().assertExists()
        compose.onNodeWithText("Share my ride").performScrollTo().performClick()
        assertEquals(Intent.ACTION_CHOOSER, lastStarted().action)
        compose.onNodeWithText("Text my ride to trusted contacts").performScrollTo().performClick()
        val sms = lastStarted()
        assertEquals("smsto:08031234567", sms.dataString)
        assertTrue(sms.getStringExtra("sms_body").orEmpty().contains("Zuba"))
    }

    @Test
    fun safety_withARideButNoContacts_cantTextThem() {
        safety(ride)
        compose.onNodeWithText("Share my ride").performScrollTo().assertExists()
        compose.onNodeWithText("Text my ride to trusted contacts").assertDoesNotExist()
    }

    @Test
    fun safety_helpLines_dialFrscAndOpenTheStateNumbers() {
        safety()
        compose.onNodeWithText("Help lines").performScrollTo().assertExists()
        compose.onNodeWithText("Road Safety (FRSC)").performScrollTo().performClick()
        assertEquals("tel:122", lastStarted().dataString)
        compose.onNodeWithText("Numbers by state").performScrollTo().performClick()
        assertEquals(listOf(Routes.EMERGENCY_NUMBERS), opened)
    }

    @Test
    fun safety_reportAProblem_goesToWhatsApp_orToSupportWhenThereIsNone() {
        safety(whatsapp = "")
        compose.onNodeWithText("Report a problem").performScrollTo().performClick()
        assertEquals(listOf(Routes.ACCOUNT_SUPPORT), opened)
    }

    @Test
    fun safety_reportAProblem_withARide_sendsItsDetails() {
        safety(next = ride, whatsapp = "+2348000000000")
        compose.onNodeWithText("Report a problem").performScrollTo().performClick()
        val sent = lastStarted()
        assertTrue(sent.dataString.orEmpty().startsWith("https://wa.me/2348000000000?text="))
        val text = Uri.parse(sent.dataString).getQueryParameter("text").orEmpty()
        assertTrue(text, text.startsWith("I want to report a problem. "))
        assertTrue(text, text.contains("Zuba"))
        assertTrue(opened.isEmpty())
    }

    @Test
    fun safety_tipsOpenWhenTapped() {
        safety()
        val tip = "The plate number and driver should match your booking. If they don't, don't get in."
        compose.onNodeWithText(tip).assertDoesNotExist()
        compose.onNodeWithText("Check the car first").performScrollTo().performClick()
        waitForText(tip)
        compose.onNodeWithText("Check the car first").performClick()
        waitForNoText(tip)
    }

    @Test
    fun safety_trustedContactsRow_saysWhoIsThere() {
        safety(contacts = listOf(mum, TrustedContact("Dad", "08030000000")))
        compose.onNodeWithText("2 people").performScrollTo().assertExists()
    }
}
