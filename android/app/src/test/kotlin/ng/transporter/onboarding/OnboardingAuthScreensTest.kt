package ng.transporter.onboarding

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import ng.transporter.network.PasskeyInfo
import ng.transporter.network.PasskeysResponse
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testSession
import ng.transporter.ui.TransporterTheme
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import retrofit2.HttpException

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OnboardingAuthScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var api: FakeTransporterApi
    private lateinit var sessions: InMemorySessionStore
    private lateinit var draft: OnboardingDraft

    @Before
    fun setUp() {
        api = FakeTransporterApi()
        sessions = InMemorySessionStore()
        draft = OnboardingDraft().apply {
            email = "tunde@example.com"
            role = "rider"
            fullName = "Tunde Masoyinbo"
            phone = "+2348031234567"
            privacyVersion = "2026-11-14"
        }
    }

    private fun vm(mode: String) = CodeViewModel(SavedStateHandle(mapOf("mode" to mode)), api, sessions, draft)

    private fun waitForText(text: String) {
        compose.waitUntil(timeoutMillis = 3_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun codeScreen_showsEverySection_andTheSixthDigitGoesOn() {
        var route: String? = null
        api.onVerifyOtp = { testSession(role = "rider") }
        api.onPasskeys = { PasskeysResponse(listOf(PasskeyInfo(1, "Pixel"))) }
        val vm = vm(Routes.MODE_SIGNUP)
        compose.setContent {
            TransporterTheme {
                CodeScreen(mode = Routes.MODE_SIGNUP, onNavigate = { route = it }, onBack = {}, vm = vm)
            }
        }

        compose.onNodeWithText("Check your email").assertExists()
        compose.onNodeWithText("Enter the 6 digits we sent to tunde@example.com").assertExists()
        compose.onNodeWithText("Send again in 1:00").assertExists()
        compose.onNodeWithText("Can't see it? Look in your spam folder.").assertExists()
        compose.onNodeWithText("Change email").assertExists()

        compose.onNodeWithTag("otp_input").performTextInput("123456")

        compose.waitUntil(timeoutMillis = 3_000) { route != null }
        assertEquals(Routes.WELCOME, route)
        assertEquals("rider", kotlinx.coroutines.runBlocking { sessions.current()?.role })
    }

    @Test
    fun codeScreen_driverSignup_afterOfferGoesToIdCheck() {
        var route: String? = null
        draft.role = "driver"
        api.onVerifyOtp = { testSession(role = "driver") }
        api.onPasskeys = { PasskeysResponse(listOf(PasskeyInfo(1, "Pixel"))) }
        val vm = vm(Routes.MODE_SIGNUP)
        compose.setContent {
            TransporterTheme {
                CodeScreen(mode = Routes.MODE_SIGNUP, onNavigate = { route = it }, onBack = {}, vm = vm)
            }
        }

        compose.onNodeWithTag("otp_input").performTextInput("123456")

        compose.waitUntil(timeoutMillis = 3_000) { route != null }
        assertEquals(Routes.DRIVER_ID, route)
    }

    @Test
    fun codeScreen_wrongCode_showsTheError_andStays() {
        api.onVerifyOtp = { throw HttpException(retrofit2.Response.error<Any>(401, "{}".toResponseBody())) }
        var route: String? = null
        val vm = vm(Routes.MODE_SIGNUP)
        compose.setContent {
            TransporterTheme {
                CodeScreen(mode = Routes.MODE_SIGNUP, onNavigate = { route = it }, onBack = {}, vm = vm)
            }
        }

        compose.onNodeWithTag("otp_input").performTextInput("000000")

        waitForText("That code didn't work. Check it and try again.")
        assertNull(route)
        assertNull(kotlinx.coroutines.runBlocking { sessions.current() })
    }

    @Test
    fun codeScreen_backAndChangeEmail_goBack() {
        var back = false
        val vm = vm(Routes.MODE_LOGIN)
        compose.setContent {
            TransporterTheme {
                CodeScreen(mode = Routes.MODE_LOGIN, onNavigate = {}, onBack = { back = true }, vm = vm)
            }
        }

        compose.onNodeWithText("Change email").performScrollTo().performClick()
        assertTrue(back)

        back = false
        compose.onNodeWithContentDescription("Back").performClick()
        assertTrue(back)
    }

    @Test
    fun codeScreen_offline_keepsTheCode_andTriesAgain() {
        var fail = true
        api.onVerifyOtp = { if (fail) throw java.io.IOException("offline") else testSession(role = "rider") }
        var route: String? = null
        val vm = vm(Routes.MODE_LOGIN)
        compose.setContent {
            TransporterTheme { CodeScreen(mode = Routes.MODE_LOGIN, onNavigate = { route = it }, onBack = {}, vm = vm) }
        }
        compose.onNodeWithTag("otp_input").performTextInput("123456")
        waitForText("Try again")
        fail = false
        compose.onNodeWithText("Try again").performClick()
        compose.waitUntil(timeoutMillis = 3_000) { route != null }
        assertEquals(Routes.passkeyOffer(Routes.NEXT_RIDER_HOME), route)
    }
}
