package ng.transporter.account

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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

    private fun waitForNoText(text: String) =
        compose.waitUntil(4_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }

    private fun settingsVm() = SettingsViewModel(api, sessions, contacts)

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
    fun theEmail_isShownAsText_andChangedInSettings() {
        val vm = AccountDetailsViewModel(api, files)
        compose.setContent { TransporterTheme { AccountDetailsScreen({}, vm) } }
        waitForText("ada@example.com")
        compose.onNodeWithText("Change it in Settings").assertExists()
        compose.onNodeWithTag("field:Email address").assertDoesNotExist()
        compose.onNodeWithText("You sign in with this email.").assertDoesNotExist()
    }

    @Test
    fun aPickedPhoto_waitsForSave_withWhatTheyTyped() {
        val vm = AccountDetailsViewModel(api, files)
        compose.setContent { TransporterTheme { AccountDetailsScreen({}, vm) } }
        waitForText("Save")
        compose.onNodeWithText("Add a photo").assertDoesNotExist()
        compose.onNodeWithContentDescription("Change profile photo").performClick()
        waitForText("Choose a photo")
        compose.onNodeWithText("Remove photo").assertDoesNotExist()
        compose.runOnIdle { vm.setPhone("08039999999"); vm.setPhoto(Uri.parse("content://photos/1")) }
        // The sheet closes once the photo is ready, and nothing is sent yet.
        waitForNoText("Choose a photo")
        compose.waitUntil(10_000) { vm.state.value.pendingPhoto != null } // the first picture decode loads native graphics
        compose.onNodeWithText("Tap Save to keep this photo.").assertDoesNotExist()
        assertEquals(0, api.photoUploads)
        assertEquals(null, vm.state.value.saved?.photo)
        assertTrue(vm.state.value.hasPhoto)
        assertEquals("08039999999", vm.state.value.phone)

        compose.onNodeWithText("Save").performClick()
        waitForText("Saved.")
        assertEquals(1, api.photoUploads)
        assertEquals("p1", vm.state.value.saved?.photo)
        assertEquals(null, vm.state.value.pendingPhoto)
        assertTrue(FACE_SCOPE in files.cleared)
    }

    @Test
    fun removingAPhoto_alsoWaitsForSave() {
        api.onMe = { User("u1", "ada@example.com", "+2348031234567", "Ada Obi", "rider", photo = "p1") }
        val vm = AccountDetailsViewModel(api, files)
        compose.setContent { TransporterTheme { AccountDetailsScreen({}, vm) } }
        waitForText("Save")
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Change profile photo").performClick()
        waitForText("Remove photo")
        compose.onNodeWithText("Remove photo").performClick()
        waitForNoText("Remove photo")
        assertEquals(PhotoChange.Remove, vm.state.value.pendingPhoto)
        assertFalse(vm.state.value.hasPhoto)
        assertEquals(0, api.photoRemovals)
        compose.onNodeWithText("Save").performClick()
        waitForText("Saved.")
        assertEquals(1, api.photoRemovals)
        assertEquals(null, vm.state.value.saved?.photo)
    }

    @Test
    fun removingAPhotoThatWasNeverSaved_justDropsIt() {
        val vm = AccountDetailsViewModel(api, files)
        compose.setContent { TransporterTheme { AccountDetailsScreen({}, vm) } }
        waitForText("Save")
        compose.onNodeWithContentDescription("Change profile photo").performClick()
        waitForText("Choose a photo")
        compose.runOnIdle { vm.setPhoto(Uri.parse("content://photos/1")) }
        waitForNoText("Choose a photo")
        compose.waitUntil(10_000) { vm.state.value.pendingPhoto != null }
        compose.runOnIdle { vm.removePhoto() }
        assertEquals(null, vm.state.value.pendingPhoto)
        assertFalse(vm.state.value.canSave)
    }

    @Test
    fun aPhotoProblem_staysInTheSheet() {
        files.next = ng.transporter.papers.PaperImport.Refused("That file is over 5 MB. Choose a smaller one.")
        val vm = AccountDetailsViewModel(api, files)
        compose.setContent { TransporterTheme { AccountDetailsScreen({}, vm) } }
        waitForText("Save")
        compose.onNodeWithContentDescription("Change profile photo").performClick()
        waitForText("Choose a photo")
        compose.runOnIdle { vm.setPhoto(Uri.parse("content://photos/1")) }
        waitForText("Choose a photo")
        compose.waitUntil(4_000) { compose.onAllNodesWithText("That file is over 5 MB. Choose a smaller one.").fetchSemanticsNodes().size >= 2 }
    }

    @Test
    fun payment_hasOnlyRefundsAndPayouts_andTheBankAccount() {
        val opened = mutableListOf<String>()
        compose.setContent { TransporterTheme { PaymentScreen(readyKobo = 0, onBack = {}, onOpenRoute = { opened += it }) } }
        compose.onNodeWithText("Payment").assertExists()
        compose.onNodeWithText("Paying for a ride").assertDoesNotExist()
        compose.onNodeWithText("Bank transfer").assertDoesNotExist()
        compose.onNodeWithText("Money you get back or earn").assertDoesNotExist()
        compose.onNodeWithText("See and withdraw your money").assertExists()
        compose.onNodeWithText("Refunds and payouts").performClick()
        compose.onNodeWithText("Bank account").performClick()
        assertEquals(listOf(Routes.MONEY_HISTORY, Routes.BANK_ACCOUNT), opened)
    }

    @Test
    fun payment_saysWhenThereIsMoneyToWithdraw() {
        compose.setContent { TransporterTheme { PaymentScreen(readyKobo = 750_000, onBack = {}, onOpenRoute = {}) } }
        compose.onNodeWithText("₦7,500 ready to withdraw").assertExists()
    }

    @Test
    fun settings_showsTheEmail_andOpensEachPage() {
        var email = 0
        var passkeys = 0
        var notifications = 0
        var privacy = 0
        var out = 0
        compose.setContent {
            TransporterTheme {
                SettingsScreen({}, { email++ }, { passkeys++ }, { notifications++ }, { privacy++ }, { out++ }, {}, settingsVm())
            }
        }
        waitForText("ada@example.com")
        compose.onNodeWithText("Email address").performClick()
        compose.onNodeWithText("Passkeys").performScrollTo().performClick()
        compose.onNodeWithText("Notifications").performScrollTo().performClick()
        compose.onNodeWithText("Privacy").performScrollTo().performClick()
        assertEquals(listOf(1, 1, 1, 1), listOf(email, passkeys, notifications, privacy))
        compose.onNodeWithText("Sign out").performClick()
        assertEquals(1, out)
    }

    @Test
    fun settings_noLongerHoldsThePasskeysThemselves() {
        api.onPasskeys = { PasskeysResponse(listOf(PasskeyInfo(7, "Xiaomi 13"))) }
        compose.setContent { TransporterTheme { SettingsScreen({}, {}, {}, {}, {}, {}, {}, settingsVm()) } }
        waitForText("ada@example.com")
        compose.onNodeWithText("Xiaomi 13").assertDoesNotExist()
        compose.onNodeWithText("Add a passkey").assertDoesNotExist()
    }

    @Test
    fun passkeys_removeOnlyAfterAsking() {
        var keys = listOf(PasskeyInfo(7, "Xiaomi 13"))
        api.onPasskeys = { PasskeysResponse(keys) }
        api.onRemovePasskey = { id -> keys = keys.filter { it.id != id } }
        val vm = PasskeysViewModel(api, FakePasskeys(api))
        compose.setContent { TransporterTheme { PasskeysScreen({}, vm) } }
        waitForText("Xiaomi 13")
        compose.onNodeWithText("Remove").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(1, keys.size)
        compose.onAllNodesWithText("Remove")[1].performClick()
        waitForText("Sign in with your fingerprint, face or screen lock instead of a code.")
        assertTrue(keys.isEmpty())
    }

    @Test
    fun passkeys_aNewOneCanBeAdded() {
        var added = 0
        val fake = FakePasskeys(api).apply { onCreate = { added++; true } }
        val vm = PasskeysViewModel(api, fake)
        compose.setContent { TransporterTheme { PasskeysScreen({}, vm) } }
        waitForText("Add a passkey")
        compose.waitUntil(4_000) { !vm.state.value.busy }
        compose.onNodeWithText("Add a passkey").performClick()
        compose.waitUntil(4_000) { added == 1 }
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
        compose.setContent { TransporterTheme { SupportScreen({}, vm) } }
        waitForText("help@example.com")
        compose.onNodeWithText("Chat with us on WhatsApp").assertDoesNotExist()
    }

    @Test
    fun settings_haveTheAccountRowsTogether_andYourDataLast() {
        compose.setContent { TransporterTheme { SettingsScreen({}, {}, {}, {}, {}, {}, {}, settingsVm()) } }
        waitForText("ada@example.com")
        listOf("Signing in", "On this phone", "Send a test notification").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        fun top(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top
        // One Account group holds email, passkeys and notifications; Your data comes after it.
        assertTrue(top("Account") < top("Email address"))
        assertTrue(top("Notifications") < top("Your data"))
        assertTrue(top("Your data") < top("Privacy"))
        assertTrue(top("Privacy") < top("Delete my account"))
    }

    @Test
    fun emergencyNumbers_coverEveryState_andLookLikeNumbers() {
        assertEquals(37, STATE_LINES.map { it.state }.toSet().size) // 36 states and the FCT
        STATE_LINES.flatMap { it.numbers.toList() }.forEach {
            assertTrue(it, Regex("""\d{3,4}|0\d{10}""").matches(it))
        }
    }

    @Test
    fun deletingTheAccount_asksFirst_andSaysWhyItCant() {
        var gone = 0
        api.onDeleteAccount = { Response.error(409, """{"error":{"message":"withdraw it first"}}""".toResponseBody()) }
        val vm = settingsVm()
        compose.setContent { TransporterTheme { SettingsScreen({}, {}, {}, {}, {}, {}, { gone++ }, vm) } }
        waitForText("Delete my account")
        compose.onNodeWithText("Delete my account").performScrollTo().performClick()
        compose.onNodeWithText("Delete it").performClick()
        waitForText("withdraw it first")
        assertEquals(0, gone)
        api.onDeleteAccount = { Response.success(Unit) }
        compose.runOnIdle { vm.deleteAccount() }
        compose.waitUntil(4_000) { gone == 1 }
    }
}
