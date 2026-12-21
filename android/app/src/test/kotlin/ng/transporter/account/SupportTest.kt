package ng.transporter.account

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.SavedStateHandle
import ng.transporter.model.PassengerBooking
import ng.transporter.model.PlannedStop
import ng.transporter.network.OpenCaseBody
import ng.transporter.onboarding.Routes
import ng.transporter.testing.FakeRealtime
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

    private class MemoryContacts : TrustedContacts {
        val saved = mutableMapOf<String, List<TrustedContact>>()
        override fun load(userId: String) = saved[userId].orEmpty()
        override fun save(userId: String, contacts: List<TrustedContact>) { saved[userId] = contacts }
    }

    private fun waitForText(text: String) =
        compose.waitUntil(4_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun support_startsFromARecentTrip() {
        compose.setContent { TransporterTheme { SupportScreen(listOf(ride), emptyList(), {}, { opened += it }, SupportViewModel(api)) } }
        compose.onNodeWithText("${ride.board.place} to ${ride.alight.place}").performScrollTo().performClick()
        compose.onNodeWithText("Message us").performScrollTo().performClick()
        assertEquals(listOf(Routes.newCase(bookingId = "b1"), Routes.newCase()), opened)
    }

    @Test
    fun aNewMessage_carriesTheTrip_andStaysOnScreen() {
        val vm = CaseViewModel(api, FakeRealtime(sessions), SavedStateHandle(mapOf("booking" to "b1", "trip" to "")))
        compose.setContent { TransporterTheme { CaseScreen("Zuba to Ganaja", {}, vm) } }
        compose.runOnIdle { vm.setText("I left my bag") }
        compose.onNodeWithText("Send").performClick()
        waitForText("We have your message. We'll notify you when we answer.")
        compose.onNodeWithText("I left my bag").assertExists()
        assertEquals(listOf(OpenCaseBody("I left my bag", "b1", "")), api.opened)
        assertEquals("", vm.state.value.text)
    }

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
    fun safety_offersContactsAndTheBoardingCode() {
        compose.setContent { TransporterTheme { SafetyScreen(ride, listOf(TrustedContact("Mum", "08031234567")), {}, { opened += it }) } }
        compose.onNodeWithText("Text my trusted contacts").assertExists()
        compose.onNodeWithText("Trusted contacts").performScrollTo().performClick()
        compose.onNodeWithText("Boarding code").performScrollTo().performClick()
        assertEquals(listOf(Routes.TRUSTED_CONTACTS, Routes.booking("b1")), opened)
        assertTrue(helpMessage(ride).startsWith("I need help."))
    }
}
