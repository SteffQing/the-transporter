package ng.transporter.onboarding

import android.content.Context
import android.provider.Settings
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import ng.transporter.auth.PasskeyException
import ng.transporter.network.EmailBody
import ng.transporter.testing.FakeIntroStore
import ng.transporter.testing.FakePasskeys
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testLegalDocument
import ng.transporter.testing.testSession
import ng.transporter.ui.TransporterTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OnboardingEntryScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private fun waitForText(text: String) {
        compose.waitUntil(timeoutMillis = 3_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    // ---- Splash (design 12) ----

    @Test
    fun splash_showsTheWordmark() {
        val vm = SplashViewModel(InMemorySessionStore(), FakeIntroStore())
        compose.setContent { TransporterTheme { SplashScreen(onFinished = {}, vm = vm) } }

        compose.onNodeWithText("THE TRANSPORTER").assertExists()
    }

    // ---- Intro carousel (designs 8, 9, 10) ----

    private fun introVm(page: Int? = null, intro: FakeIntroStore = FakeIntroStore(), draft: OnboardingDraft = OnboardingDraft()) =
        IntroViewModel(SavedStateHandle(page?.let { mapOf("page" to it) } ?: emptyMap()), intro, draft)

    @Test
    fun intro_walksThroughAllThreeSlides_andChoosesTheDriverRole() {
        var signedUp = false
        val draft = OnboardingDraft()
        val intro = FakeIntroStore()
        val vm = introVm(intro = intro, draft = draft)
        compose.setContent { TransporterTheme { IntroScreen(onLogin = {}, onSignup = { signedUp = true }, vm = vm) } }

        compose.onNodeWithText("Share the Journey").assertExists()
        compose.onNodeWithText("Find a ride going your way across Nigeria, or fill your empty seats and split the cost").assertExists()
        compose.onNodeWithText("Continue").assertIsEnabled().performClick()

        waitForText("How do you want to use the app?")
        compose.onNodeWithText("How do you want to use the app?").assertExists()
        compose.onNodeWithText("Pick one for now. You can change this later.").assertExists()
        compose.onNodeWithText("I need a ride").assertExists()
        compose.onNodeWithText("I'm driving").assertExists()
        compose.onNodeWithText("ID Check").assertExists()
        compose.onNodeWithText("Continue").assertIsNotEnabled()

        compose.onNodeWithText("I'm driving").performClick()
        compose.onNodeWithText("Continue").assertIsEnabled().performClick()

        waitForText("Travel with people you can Trust")
        compose.onNodeWithText("Travel with people you can Trust").assertExists()
        compose.onNodeWithText("Verified ID").assertExists()
        compose.onNodeWithText("Drivers confirm their NIN with a selfie").assertExists()
        compose.onNodeWithText("Share your trip live").assertExists()
        compose.onNodeWithText("Loved ones can follow along").assertExists()
        compose.onNodeWithText("Rated after every trip").assertExists()
        compose.onNodeWithText("Get started").performClick()

        compose.waitUntil(timeoutMillis = 3_000) { signedUp }
        assertEquals("driver", draft.role)
        assertTrue(intro.wasSeen)
    }

    @Test
    fun intro_backArrowReturnsToThePreviousSlide_andLoginLinkWorks() {
        var loggedIn = false
        val vm = introVm(page = 2)
        compose.setContent { TransporterTheme { IntroScreen(onLogin = { loggedIn = true }, onSignup = {}, vm = vm) } }

        compose.onNodeWithText("Travel with people you can Trust").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()

        waitForText("How do you want to use the app?")
        compose.onNodeWithText("How do you want to use the app?").assertExists()
        compose.onNodeWithText("Login").performClick()

        compose.waitUntil(timeoutMillis = 3_000) { loggedIn }
    }

    @Test
    fun intro_skipSkipsRemainingSlides_andSignsUpAsRider() {
        var signedUp = false
        val draft = OnboardingDraft()
        val intro = FakeIntroStore()
        val vm = introVm(intro = intro, draft = draft)
        compose.setContent { TransporterTheme { IntroScreen(onLogin = {}, onSignup = { signedUp = true }, vm = vm) } }

        compose.onNodeWithText("Skip").performClick()

        compose.waitUntil(timeoutMillis = 3_000) { signedUp }
        assertTrue(intro.wasSeen)
        assertEquals("rider", draft.role)
    }

    @Test
    fun intro_reducedMotion_stillWalksThroughSlidesAndSignsUp() {
        val resolver = ApplicationProvider.getApplicationContext<Context>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        try {
            var signedUp = false
            val draft = OnboardingDraft()
            val vm = introVm(draft = draft)
            compose.setContent { TransporterTheme { IntroScreen(onLogin = {}, onSignup = { signedUp = true }, vm = vm) } }

            compose.onNodeWithText("Share the Journey").assertExists()
            compose.onNodeWithText("Continue").performClick()

            waitForText("How do you want to use the app?")
            compose.onNodeWithText("How do you want to use the app?").assertExists()
            compose.onNodeWithText("I'm driving").performClick()
            compose.onNodeWithText("Continue").performClick()

            waitForText("Travel with people you can Trust")
            compose.onNodeWithText("Travel with people you can Trust").assertExists()
            compose.onNodeWithText("Get started").performClick()

            compose.waitUntil(timeoutMillis = 3_000) { signedUp }
            assertEquals("driver", draft.role)
        } finally {
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }
    }

    // ---- Create account (design 18 without password) ----

    @Test
    fun createAccount_showsEverySection_andLinksWork() {
        var back = false
        var privacy = false
        var login = false
        val vm = CreateAccountViewModel(FakeTransporterApi(), OnboardingDraft())
        compose.setContent {
            TransporterTheme {
                CreateAccountScreen(
                    totalSteps = 3,
                    onBack = { back = true },
                    onPrivacy = { privacy = true },
                    onLogin = { login = true },
                    onSent = {},
                    vm = vm,
                )
            }
        }

        compose.onNodeWithText("Create Your Account").assertExists()
        compose.onNodeWithText("It takes a minute. We'll email you a code to confirm it's you.").assertExists()
        compose.onNodeWithText("Full name").assertExists()
        compose.onNodeWithText("Email address").assertExists()
        compose.onNodeWithText("We'll send your code here").assertExists()
        compose.onNodeWithText("Phone number (+234)").assertExists()
        compose.onNodeWithText("Privacy Policy").assertExists()
        compose.onNodeWithText("1/3").assertExists()
        compose.onNodeWithText("Continue").assertIsNotEnabled()

        compose.onNodeWithText("Privacy Policy").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Login").performClick()

        assertTrue(privacy)
        assertTrue(back)
        assertTrue(login)
    }

    @Test
    fun createAccount_forDrivers_showsFourSteps() {
        val draft = OnboardingDraft().apply { role = "driver" }
        val vm = CreateAccountViewModel(FakeTransporterApi(), draft)
        compose.setContent {
            TransporterTheme {
                CreateAccountScreen(totalSteps = 4, onBack = {}, onPrivacy = {}, onLogin = {}, onSent = {}, vm = vm)
            }
        }
        compose.onNodeWithText("1/4").assertExists()
    }

    @Test
    fun createAccount_validDetails_enableContinue_andSendTheCode() {
        val api = FakeTransporterApi()
        var sentTo: EmailBody? = null
        api.onRequestOtp = { sentTo = it }
        val draft = OnboardingDraft()
        var advanced = false
        val vm = CreateAccountViewModel(api, draft)
        compose.setContent {
            TransporterTheme {
                CreateAccountScreen(totalSteps = 3, onBack = {}, onPrivacy = {}, onLogin = {}, onSent = { advanced = true }, vm = vm)
            }
        }

        compose.onNodeWithTag("field:Full name").performTextInput("Tunde Masoyinbo")
        compose.onNodeWithTag("field:Email address").performTextInput("tunde@example.com")
        compose.onNodeWithText("Continue").assertIsNotEnabled() // phone still missing
        compose.onNodeWithTag("field:Phone number (+234)").performTextInput("0803 123 4567")
        compose.onNodeWithText("Continue").assertIsEnabled().performClick()

        compose.waitUntil(timeoutMillis = 3_000) { advanced }
        assertEquals(EmailBody("tunde@example.com"), sentTo)
        assertEquals("Tunde Masoyinbo", draft.fullName)
        assertEquals("+2348031234567", draft.phone)
    }

    @Test
    fun createAccount_apiFailure_showsMessage() {
        val api = FakeTransporterApi()
        api.onRequestOtp = { throw IOException("offline") }
        val vm = CreateAccountViewModel(api, OnboardingDraft())
        compose.setContent {
            TransporterTheme {
                CreateAccountScreen(totalSteps = 3, onBack = {}, onPrivacy = {}, onLogin = {}, onSent = {}, vm = vm)
            }
        }
        compose.onNodeWithTag("field:Full name").performTextInput("Tunde Masoyinbo")
        compose.onNodeWithTag("field:Email address").performTextInput("tunde@example.com")
        compose.onNodeWithTag("field:Phone number (+234)").performTextInput("0803 123 4567")
        compose.onNodeWithText("Continue").performClick()

        waitForText("No connection. Check your internet and try again.")
    }

    // ---- Privacy notice ----

    @Test
    fun privacy_showsTheDocument_andBackWorks() {
        val api = FakeTransporterApi()
        api.onLegalDocument = { testLegalDocument(title = "Privacy notice", text = "Your data, explained.") }
        var back = false
        val vm = PrivacyViewModel(api)
        compose.setContent { TransporterTheme { PrivacyScreen(onBack = { back = true }, vm = vm) } }

        waitForText("Your data, explained.")
        compose.onNodeWithText("Privacy notice").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        assertTrue(back)
    }

    // ---- Login ----

    @Test
    fun login_passkeyButton_signsIn_andOpensHome() {
        val api = FakeTransporterApi()
        val sessions = InMemorySessionStore()
        val passkeys = FakePasskeys(api)
        passkeys.onSignIn = { testSession(role = "rider") }
        val vm = LoginViewModel(api, sessions, passkeys, OnboardingDraft())
        var route: String? = null
        compose.setContent { TransporterTheme { LoginScreen(onNavigate = { route = it }, onCreateAccount = {}, vm = vm) } }

        compose.onNodeWithText("Welcome Back").assertExists()
        compose.onNodeWithText("Sign in to continue").assertExists()
        compose.onNodeWithText("Email me a code").assertIsNotEnabled()
        compose.onNodeWithText("Sign in with passkey").performClick()

        compose.waitUntil(timeoutMillis = 3_000) { route != null }
        assertEquals(Routes.RIDER_HOME, route)
        assertEquals("rider", kotlinx.coroutines.runBlocking { sessions.current()?.role })
    }

    @Test
    fun login_emailCode_requiresValidEmail_andOpensTheCodeScreen() {
        val api = FakeTransporterApi()
        var sentTo: EmailBody? = null
        api.onRequestOtp = { sentTo = it }
        val draft = OnboardingDraft()
        val vm = LoginViewModel(api, InMemorySessionStore(), FakePasskeys(api), draft)
        var route: String? = null
        var created = false
        compose.setContent {
            TransporterTheme { LoginScreen(onNavigate = { route = it }, onCreateAccount = { created = true }, vm = vm) }
        }

        compose.onNodeWithTag("field:Email address").performTextInput("tunde@example.com")
        compose.onNodeWithText("Email me a code").assertIsEnabled().performClick()

        compose.waitUntil(timeoutMillis = 3_000) { route != null }
        assertEquals(Routes.code(Routes.MODE_LOGIN), route)
        assertEquals(EmailBody("tunde@example.com"), sentTo)
        assertEquals("tunde@example.com", draft.email)

        compose.onNodeWithText("Create an account").performClick()
        assertTrue(created)
    }

    @Test
    fun login_passkeyFailure_showsTheMessage() {
        val api = FakeTransporterApi()
        val passkeys = FakePasskeys(api)
        passkeys.onSignIn = { throw PasskeyException("No passkey on this phone yet.") }
        val vm = LoginViewModel(api, InMemorySessionStore(), passkeys, OnboardingDraft())
        compose.setContent { TransporterTheme { LoginScreen(onNavigate = {}, onCreateAccount = {}, vm = vm) } }

        compose.onNodeWithText("Sign in with passkey").performClick()

        waitForText("No passkey on this phone yet.")
    }

    // ---- Passkey offer ----

    private lateinit var passkeys: FakePasskeys

    @Test
    fun passkeyOffer_addPasskey_success_continues() {
        passkeys = FakePasskeys(FakeTransporterApi())
        passkeys.onCreate = { true }
        var route: String? = null
        val vm = PasskeyOfferViewModel(SavedStateHandle(mapOf("next" to Routes.NEXT_DONE_RIDER)), passkeys)
        compose.setContent { TransporterTheme { PasskeyOfferScreen(onNavigate = { route = it }, vm = vm) } }

        compose.onNodeWithText("Sign in faster next time").assertExists()
        compose.onNodeWithText("Use your fingerprint, face or screen lock with a passkey. No code to wait for.").assertExists()
        compose.onNodeWithText("Add passkey").performClick()

        compose.waitUntil(timeoutMillis = 3_000) { route != null }
        assertEquals(Routes.DONE_RIDER, route)
    }

    @Test
    fun passkeyOffer_notNow_continues() {
        passkeys = FakePasskeys(FakeTransporterApi())
        var route: String? = null
        val vm = PasskeyOfferViewModel(SavedStateHandle(mapOf("next" to Routes.NEXT_DRIVER_ID)), passkeys)
        compose.setContent { TransporterTheme { PasskeyOfferScreen(onNavigate = { route = it }, vm = vm) } }

        compose.onNodeWithText("Not now").performClick()

        compose.waitUntil(timeoutMillis = 3_000) { route != null }
        assertEquals(Routes.DRIVER_ID, route)
    }

    @Test
    fun passkeyOffer_failure_showsMessage_andNotNowStillWorks() {
        passkeys = FakePasskeys(FakeTransporterApi())
        passkeys.onCreate = { throw PasskeyException("Passkey not supported here") }
        var route: String? = null
        val vm = PasskeyOfferViewModel(SavedStateHandle(mapOf("next" to Routes.NEXT_DONE_RIDER)), passkeys)
        compose.setContent { TransporterTheme { PasskeyOfferScreen(onNavigate = { route = it }, vm = vm) } }

        compose.onNodeWithText("Add passkey").performClick()
        waitForText("Passkey not supported here")
        compose.onNodeWithText("Not now").performClick()

        compose.waitUntil(timeoutMillis = 3_000) { route != null }
        assertEquals(Routes.DONE_RIDER, route)
    }

    // ---- Done screens ----

    @Test
    fun doneRider_showsNameAndCopy_andFindTripClicks() {
        var clicked = false
        compose.setContent { TransporterTheme { DoneRiderScreen(firstName = "Tunde", onFindTrip = { clicked = true }) } }

        compose.onNodeWithText("Done, Rider!").assertExists()
        compose.onNodeWithText("You are all set, Tunde. Find a seat on a trip someone is already taking.").assertExists()
        compose.onNodeWithText("3/3").assertExists()
        compose.onNodeWithText("Find a trip").performClick()
        assertTrue(clicked)
    }

    @Test
    fun doneDriver_showsCopy_andContinueClicks() {
        var clicked = false
        compose.setContent { TransporterTheme { DoneDriverScreen(onContinue = { clicked = true }) } }

        compose.onNodeWithText("Done, Driver!").assertExists()
        compose.onNodeWithText("You're ready to post your first trip.").assertExists()
        compose.onNodeWithText("4/4").assertExists()
        compose.onNodeWithText("Continue").performClick()
        assertTrue(clicked)
    }
}
