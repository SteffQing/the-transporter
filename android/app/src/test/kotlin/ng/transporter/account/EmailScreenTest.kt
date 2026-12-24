package ng.transporter.account

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import ng.transporter.model.User
import ng.transporter.network.EmailChanged
import ng.transporter.network.VerifyBody
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.apiError
import ng.transporter.ui.TransporterTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmailScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val api = FakeTransporterApi().apply { onMe = { User("u1", "ada@example.com", null, "Ada Obi", "rider") } }
    private val requested = mutableListOf<String>()
    private var back = 0

    private fun waitForText(text: String) =
        compose.waitUntil(4_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun show() {
        api.onRequestEmailChange = { requested += it.email }
        val vm = EmailViewModel(api)
        compose.setContent { TransporterTheme { EmailScreen({ back++ }, vm) } }
        waitForText("Your email now is ada@example.com")
    }

    private fun typeNewEmail(value: String) {
        compose.onNodeWithTag("field:New email address").performTextInput(value)
    }

    private fun toTheCodeStep() {
        show()
        typeNewEmail("new@example.com")
        compose.onNodeWithText("Send code").performClick()
        waitForText("We sent a code to new@example.com")
    }

    @Test
    fun theFirstStep_showsTheCurrentEmail_andNeedsAProperAddress() {
        show()
        compose.onNodeWithText("Email address").assertExists()
        compose.onNodeWithText("Send code").assertIsNotEnabled()
        typeNewEmail("not an email")
        compose.onNodeWithText("Send code").assertIsNotEnabled()
    }

    @Test
    fun sendingTheCode_opensTheCodeStep() {
        show()
        typeNewEmail("new@example.com")
        compose.onNodeWithText("Send code").assertIsEnabled().performClick()
        waitForText("We sent a code to new@example.com")
        assertEquals(listOf("new@example.com"), requested)
        compose.onNodeWithText("Confirm").assertIsNotEnabled()
        compose.onNodeWithText("Use a different email").assertExists()
        compose.onNodeWithText("Send again in", substring = true).assertIsNotEnabled()
    }

    @Test
    fun theSameEmail_isRefused_withoutSendingAnything() {
        show()
        typeNewEmail("ada@example.com")
        compose.onNodeWithText("Send code").performClick()
        waitForText("That is the email you already use.")
        assertTrue(requested.isEmpty())
    }

    @Test
    fun anEmailThatIsTaken_isSaidSo_underTheField() {
        show()
        api.onRequestEmailChange = { throw apiError(409, "That email is already used by another account.") }
        typeNewEmail("taken@example.com")
        compose.onNodeWithText("Send code").performClick()
        waitForText("That email is already used by another account.")
        compose.onNodeWithText("Send code").assertExists()
    }

    @Test
    fun aRightCode_changesTheEmail_andDoneGoesBack() {
        var body: VerifyBody? = null
        api.onConfirmEmailChange = { body = it; EmailChanged(it.email) }
        toTheCodeStep()
        compose.onNodeWithTag("otp_input").performTextInput("482913")
        compose.onNodeWithText("Confirm").assertIsEnabled().performClick()
        waitForText("Your email is now new@example.com")
        assertEquals(VerifyBody("new@example.com", "482913"), body)
        compose.onNodeWithText("Done").performClick()
        assertEquals(1, back)
    }

    @Test
    fun aWrongCode_isSaidSo_andTheyCanTryAgain() {
        api.onConfirmEmailChange = { throw apiError(400, "wrong or expired code") }
        toTheCodeStep()
        compose.onNodeWithTag("otp_input").performTextInput("000000")
        compose.onNodeWithText("Confirm").performClick()
        waitForText("That code didn't work. Check it, or send a new one.")
        compose.onNodeWithText("Done").assertDoesNotExist()
        compose.onNodeWithText("Confirm").assertIsNotEnabled() // the code was cleared
    }

    @Test
    fun aDifferentEmail_goesBackToTheFirstStep() {
        toTheCodeStep()
        compose.onNodeWithText("Use a different email").performClick()
        waitForText("Send code")
        compose.onNodeWithText("We sent a code to new@example.com").assertDoesNotExist()
        compose.onNodeWithText("Send code").assertIsNotEnabled()
    }
}
