package ng.transporter.account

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

    private class MemoryContacts : TrustedContacts {
        val saved = mutableMapOf<String, List<TrustedContact>>()
        override fun load(userId: String) = saved[userId].orEmpty()
        override fun save(userId: String, contacts: List<TrustedContact>) { saved[userId] = contacts }
    }

    private fun waitForText(text: String) =
        compose.waitUntil(4_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun writingToUs_opensWhatsApp() {
        api.onSupport = { SupportContacts(whatsapp = "+234 800 000 0000") }
        compose.setContent { TransporterTheme { SupportScreen({}, SupportViewModel(api)) } }
        waitForText("Chat with us on WhatsApp")
        compose.onNodeWithText("Chat with us on WhatsApp").performClick()
        val sent = shadowOf(compose.activity).nextStartedActivity
        assertEquals("https://wa.me/2348000000000", sent.dataString)
        assertEquals("https://wa.me/2348000000000?text=My%20ride", whatsAppLink("+2348000000000", "My ride").toString())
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
    fun safety_offersTrustedContacts() {
        compose.setContent { TransporterTheme { SafetyScreen(ride, listOf(TrustedContact("Mum", "08031234567")), "", {}, { opened += it }) } }
        compose.onNodeWithText("Text my trusted contacts").assertExists()
        compose.onNodeWithText("Trusted contacts").performScrollTo().performClick()
        compose.onNodeWithText("Boarding code").assertDoesNotExist()
        assertEquals(listOf(Routes.TRUSTED_CONTACTS), opened)
        assertTrue(helpMessage(ride).startsWith("I need help."))
    }
}
