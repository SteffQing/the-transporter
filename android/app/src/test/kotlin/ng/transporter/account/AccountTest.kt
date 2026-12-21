package ng.transporter.account

import android.net.Uri
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.activity.ComponentActivity
import ng.transporter.model.User
import ng.transporter.network.AppNotification
import ng.transporter.network.NotificationsResponse
import ng.transporter.network.PasskeyInfo
import ng.transporter.network.PasskeysResponse
import ng.transporter.network.SupportContacts
import ng.transporter.network.UpdateMeBody
import ng.transporter.network.VerificationStatus
import ng.transporter.onboarding.Routes
import ng.transporter.papers.FakePaperFiles
import ng.transporter.push.PushRegistrar
import ng.transporter.testing.FakePasskeys
import ng.transporter.testing.FakeRealtime
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testCheck
import ng.transporter.testing.testSession
import ng.transporter.ui.TransporterTheme
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import retrofit2.Response
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AccountTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val api = FakeTransporterApi().apply { onMe = { User("u1", "ada@example.com", "+2348031234567", "Ada Obi", "rider") } }

    private val files = FakePaperFiles(File(System.getProperty("java.io.tmpdir"), "faces").apply { mkdirs() })
    private val sessions = InMemorySessionStore(testSession())
    private val contacts = object : TrustedContacts {
        override fun load(userId: String) = emptyList<TrustedContact>()
        override fun save(userId: String, contacts: List<TrustedContact>) = Unit
    }

    private fun waitForText(text: String) =
        compose.waitUntil(4_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun details_sendOnlyWhatChanged() {
        var sent: UpdateMeBody? = null
        api.onUpdateMe = { sent = it; User("u1", "ada@example.com", it.phone, "Ada Obi", "rider") }
        val vm = AccountDetailsViewModel(api, files)
        compose.setContent { TransporterTheme { AccountDetailsScreen({}, vm) } }
        waitForText("Save")
        compose.onNodeWithText("Save").assertIsNotEnabled()
        // The same number written another way is not a change.
        compose.runOnIdle { vm.setPhone("08031234567"); assertFalse(vm.state.value.canSave) }
        compose.runOnIdle { vm.setPhone("08039999999"); assertTrue(vm.state.value.canSave) }
        compose.onNodeWithText("Save").performClick()
        waitForText("Saved.")
        assertEquals(UpdateMeBody(fullName = null, phone = "+2348039999999"), sent)
    }

    @Test
    fun aCheckedName_isLocked() {
        api.onVerification = { VerificationStatus(listOf(testCheck(kind = "nin", status = "approved"))) }
        val vm = AccountDetailsViewModel(api, files)
        compose.setContent { TransporterTheme { AccountDetailsScreen({}, vm) } }
        waitForText("This is the name on your ID, so it can't be changed here.")
        compose.runOnIdle { vm.setName("Someone Else"); assertFalse(vm.state.value.canSave) }
    }

    @Test
    fun settings_removeAPasskey_onlyAfterAsking_andSignOut() {
        var keys = listOf(PasskeyInfo(7, "Xiaomi 13"))
        var out = 0
        api.onPasskeys = { PasskeysResponse(keys) }
        api.onRemovePasskey = { id -> keys = keys.filter { it.id != id } }
        val vm = SettingsViewModel(api, FakePasskeys(api), PushRegistrar.None, sessions, contacts)
        compose.setContent { TransporterTheme { SettingsScreen({}, {}, {}, { out++ }, {}, vm) } }
        waitForText("Xiaomi 13")
        compose.onNodeWithText("Remove").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(1, keys.size)
        compose.onAllNodesWithText("Remove")[1].performClick()
        waitForText("Sign in with your fingerprint, face or screen lock instead of a code.")
        assertTrue(keys.isEmpty())
        compose.onNodeWithText("Sign out").performClick()
        assertEquals(1, out)
    }

    @Test
    fun notifications_openTheRightScreen_andAreMarkedRead() {
        api.onNotifications = {
            NotificationsResponse(listOf(AppNotification(2, "booking.approved", "Your seat is held", "Pay soon.", bookingId = "b1", createdAt = "2026-12-21T10:00:00Z")), unread = 1)
        }
        val opened = mutableListOf<String>()
        val vm = NotificationsViewModel(api, FakeRealtime(InMemorySessionStore(testSession())))
        compose.setContent { TransporterTheme { NotificationsScreen({}, { opened += it }, vm) } }
        waitForText("Your seat is held")
        compose.onNodeWithText("Your seat is held").performClick()
        assertEquals(listOf(Routes.booking("b1")), opened)
        assertEquals(1, api.readCalls)
    }

    @Test
    fun support_showsOnlyTheContactsWeHave() {
        api.onSupport = { SupportContacts(email = "help@example.com") }
        val vm = SupportViewModel(api)
        compose.setContent { TransporterTheme { SupportScreen(emptyList(), emptyList(), {}, {}, vm) } }
        waitForText("help@example.com")
        compose.onNodeWithText("WhatsApp").assertDoesNotExist()
    }

    @Test
    fun theTestNotification_saysWhatToDoNext() {
        val vm = SettingsViewModel(api, FakePasskeys(api), PushRegistrar.None, sessions, contacts)
        compose.setContent { TransporterTheme { SettingsScreen({}, {}, {}, {}, {}, vm) } }
        waitForText("Send a test notification")
        compose.waitUntil(4_000) { !vm.state.value.busy }
        compose.onNodeWithText("Send a test notification").performScrollTo().performClick()
        waitForText("On its way. Leave the app now: it should show in about 5 seconds.")
    }

    @Test
    fun emergencyNumbers_coverEveryState_andLookLikeNumbers() {
        assertEquals(37, STATE_LINES.map { it.state }.toSet().size) // 36 states and the FCT
        STATE_LINES.flatMap { it.numbers.toList() }.forEach {
            assertTrue(it, Regex("""\d{3,4}|0\d{10}""").matches(it))
        }
    }

    @Test
    fun aPhoto_canBeAddedAndRemoved_withoutLosingWhatTheyTyped() {
        val vm = AccountDetailsViewModel(api, files)
        compose.setContent { TransporterTheme { AccountDetailsScreen({}, vm) } }
        waitForText("Add a photo")
        compose.runOnIdle { vm.setPhone("08039999999"); vm.setPhoto(Uri.parse("content://photos/1")) }
        waitForText("Change photo")
        assertEquals("08039999999", vm.state.value.phone)
        compose.onNodeWithText("Remove photo").performClick()
        waitForText("Add a photo")
    }

    @Test
    fun deletingTheAccount_asksFirst_andSaysWhyItCant() {
        var gone = 0
        api.onDeleteAccount = { Response.error(409, """{"error":{"message":"withdraw it first"}}""".toResponseBody()) }
        val vm = SettingsViewModel(api, FakePasskeys(api), PushRegistrar.None, sessions, contacts)
        compose.setContent { TransporterTheme { SettingsScreen({}, {}, {}, {}, { gone++ }, vm) } }
        compose.waitUntil(4_000) { !vm.state.value.busy }
        compose.onNodeWithText("Delete my account").performScrollTo().performClick()
        compose.onNodeWithText("Delete it").performClick()
        waitForText("withdraw it first")
        assertEquals(0, gone)
        api.onDeleteAccount = { Response.success(Unit) }
        compose.runOnIdle { vm.deleteAccount() }
        compose.waitUntil(4_000) { gone == 1 }
    }
}
