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
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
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

    private fun showIntro(vm: IntroViewModel, onLogin: () -> Unit = {}, onSignup: () -> Unit = {}) =
        compose.setContent { TransporterTheme { IntroScreen(onLogin = onLogin, onSignup = onSignup, vm = vm) } }

    @Test
    fun intro_drivesAlongThreePages_andAsksRideOrDriveLast() {
        var signedUp = false
        val draft = OnboardingDraft()
        val intro = FakeIntroStore()
        val vm = introVm(intro = intro, draft = draft)
        showIntro(vm, onSignup = { signedUp = true })

        compose.onNodeWithText("Share the journey").assertExists()
        compose.onNodeWithText("Continue").performClick()
        waitForText("Travel with people you can trust")
        compose.onNodeWithText("Checked drivers").assertExists()
        compose.onNodeWithText("Rated after every trip").assertExists()
        compose.onNodeWithText("You get your money back").assertExists()
        // Live trip sharing isn't built, so nothing may promise it.
        compose.onNodeWithText("Share your trip live").assertDoesNotExist()
        compose.onNodeWithText("Continue").performClick()

        waitForText("How will you travel?")
        compose.onNodeWithText("Get started").assertIsNotEnabled()
        compose.onNodeWithText("I'm driving").performScrollTo().performClick()
        compose.onNodeWithText("Get started").assertIsEnabled().performClick()

        compose.waitUntil(timeoutMillis = 3_000) { signedUp }
        assertEquals("driver", draft.role)
        assertTrue(intro.wasSeen)
    }

    @Test
    fun intro_skipGoesToTheQuestion_backReturns_andSignInWorks() {
        var loggedIn = false
        showIntro(introVm(), onLogin = { loggedIn = true })
        compose.onNodeWithText("Skip").performClick()
        waitForText("How will you travel?")
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Page 3 of 3").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("Travel with people you can trust")
        compose.onNodeWithText("I already have an account").performClick()
        compose.waitUntil(timeoutMillis = 3_000) { loggedIn }
    }

    @Test
    fun intro_reducedMotion_stillWalksThrough() {
        val resolver = ApplicationProvider.getApplicationContext<Context>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        try {
            var signedUp = false
            showIntro(introVm(), onSignup = { signedUp = true })
            compose.onNodeWithText("Continue").performClick()
            waitForText("Travel with people you can trust")
            compose.onNodeWithText("Continue").performClick()
            waitForText("I need a ride")
            compose.onNodeWithText("I need a ride").performScrollTo().performClick()
            compose.onNodeWithText("Get started").performClick()
            compose.waitUntil(timeoutMillis = 3_000) { signedUp }
        } finally {
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }
    }

    // ---- Create account ----

    private fun showCreate(vm: CreateAccountViewModel, onBack: () -> Unit = {}, onPrivacy: () -> Unit = {}, onSent: () -> Unit = {}) =
        compose.setContent { TransporterTheme { CreateAccountScreen(onBack = onBack, onPrivacy = onPrivacy, onSent = onSent, vm = vm) } }

    @Test
    fun createAccount_saysWhatIsWrong_onlyAfterTryingToGoOn() {
        var back = false
        var privacy = false
        showCreate(CreateAccountViewModel(FakeTransporterApi(), OnboardingDraft()), { back = true }, { privacy = true })

        compose.onNodeWithText("Create your account").assertExists()
        compose.onNodeWithText("As it is on your ID").assertExists()
        compose.onNodeWithText("Enter your full name.").assertDoesNotExist()
        compose.onNodeWithText("Email me a code").performClick()
        waitForText("Enter your full name.")
        compose.onNodeWithText("Enter an email like tunde@example.com.").assertExists()
        compose.onNodeWithText("Enter a Nigerian number like 0803 123 4567.").assertExists()
        compose.onNodeWithTag("field:Full name").performTextInput("Tunde Bakare")
        compose.onNodeWithText("Enter your full name.").assertDoesNotExist()

        compose.onNodeWithText("Privacy Policy").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        assertTrue(privacy)
        assertTrue(back)
    }

    @Test
    fun createAccount_validDetails_sendTheCode() {
        val api = FakeTransporterApi()
        var sentTo: EmailBody? = null
        api.onRequestOtp = { sentTo = it }
        val draft = OnboardingDraft()
        var advanced = false
        showCreate(CreateAccountViewModel(api, draft), onSent = { advanced = true })

        compose.onNodeWithTag("field:Full name").performTextInput("Tunde Masoyinbo")
        compose.onNodeWithTag("field:Email address").performTextInput("tunde@example.com")
        compose.onNodeWithTag("field:Phone number").performTextInput("0803 123 4567")
        compose.onNodeWithText("Email me a code").performClick()

        compose.waitUntil(timeoutMillis = 3_000) { advanced }
        assertEquals(EmailBody("tunde@example.com"), sentTo)
        assertEquals("Tunde Masoyinbo", draft.fullName)
        assertEquals("+2348031234567", draft.phone)
    }

    @Test
    fun createAccount_apiFailure_showsMessage() {
        val api = FakeTransporterApi()
        api.onRequestOtp = { throw IOException("offline") }
        showCreate(CreateAccountViewModel(api, OnboardingDraft()))
        compose.onNodeWithTag("field:Full name").performTextInput("Tunde Masoyinbo")
        compose.onNodeWithTag("field:Email address").performTextInput("tunde@example.com")
        compose.onNodeWithTag("field:Phone number").performTextInput("0803 123 4567")
        compose.onNodeWithText("Email me a code").performClick()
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

        compose.onNodeWithText("Welcome back").assertExists()
        compose.onNodeWithText("Email me a code").assertIsNotEnabled()
        compose.onNodeWithText("Sign in with a passkey").performScrollTo().performClick()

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
        compose.onNodeWithText("Email me a code").performScrollTo().assertIsEnabled().performClick()

        compose.waitUntil(timeoutMillis = 3_000) { route != null }
        assertEquals(Routes.code(Routes.MODE_LOGIN), route)
        assertEquals(EmailBody("tunde@example.com"), sentTo)
        assertEquals("tunde@example.com", draft.email)

        compose.waitForIdle()
        compose.onNodeWithText("New here? Create an account").performClick()
        assertTrue(created)
    }

    @Test
    fun login_whileThePasskeySheetIsOpen_nothingElseCanBeTapped() {
        val api = FakeTransporterApi()
        val answer = CompletableDeferred<Unit>()
        val passkeys = FakePasskeys(api)
        passkeys.onSignIn = { answer.await(); null }
        val vm = LoginViewModel(api, InMemorySessionStore(), passkeys, OnboardingDraft())
        compose.setContent { TransporterTheme { LoginScreen(onNavigate = {}, onCreateAccount = {}, vm = vm) } }
        compose.onNodeWithTag("field:Email address").performTextInput("tunde@example.com")

        compose.onNodeWithText("Sign in with a passkey").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("New here? Create an account").assertIsNotEnabled()
        compose.onNodeWithText("Email me a code").assertIsNotEnabled()

        answer.complete(Unit)
        compose.waitForIdle()
        compose.onNodeWithText("New here? Create an account").assertIsEnabled()
    }

    @Test
    fun login_passkeyFailure_showsTheMessage() {
        val api = FakeTransporterApi()
        val passkeys = FakePasskeys(api)
        passkeys.onSignIn = { throw PasskeyException("No passkey on this phone yet.") }
        val vm = LoginViewModel(api, InMemorySessionStore(), passkeys, OnboardingDraft())
        compose.setContent { TransporterTheme { LoginScreen(onNavigate = {}, onCreateAccount = {}, vm = vm) } }

        compose.onNodeWithText("Sign in with a passkey").performScrollTo().performClick()

        waitForText("No passkey on this phone yet.")
    }

    // ---- Passkey offer ----

    private lateinit var passkeys: FakePasskeys

    @Test
    fun passkeyOffer_addPasskey_success_continues() {
        passkeys = FakePasskeys(FakeTransporterApi())
        passkeys.onCreate = { true }
        var route: String? = null
        val vm = PasskeyOfferViewModel(SavedStateHandle(mapOf("next" to Routes.NEXT_WELCOME)), passkeys)
        compose.setContent { TransporterTheme { PasskeyOfferScreen(onNavigate = { route = it }, vm = vm) } }

        compose.onNodeWithText("Sign in faster next time").assertExists()
        compose.onNodeWithText("Use your fingerprint, face or screen lock instead of waiting for a code.").assertExists()
        compose.onNodeWithText("Create a passkey").performClick()

        compose.waitUntil(timeoutMillis = 3_000) { route != null }
        assertEquals(Routes.WELCOME, route)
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
        val vm = PasskeyOfferViewModel(SavedStateHandle(mapOf("next" to Routes.NEXT_WELCOME)), passkeys)
        compose.setContent { TransporterTheme { PasskeyOfferScreen(onNavigate = { route = it }, vm = vm) } }

        compose.onNodeWithText("Create a passkey").performClick()
        waitForText("Passkey not supported here")
        compose.onNodeWithText("Not now").performClick()

        compose.waitUntil(timeoutMillis = 3_000) { route != null }
        assertEquals(Routes.WELCOME, route)
    }

    // ---- into Home ----

    @Test
    fun theCarDrivesOff_andHomeFollowsByItself() {
        var home = false
        compose.setContent { TransporterTheme { WelcomeScreen(onHome = { home = true }) } }
        compose.waitUntil(timeoutMillis = 4_000) { home }
        compose.onNodeWithText("Done, Rider!").assertDoesNotExist()
    }
}
