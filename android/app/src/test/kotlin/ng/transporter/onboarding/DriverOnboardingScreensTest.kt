package ng.transporter.onboarding

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import ng.transporter.network.ApplyBody
import ng.transporter.network.NinLink
import ng.transporter.network.VerificationStatus
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testCheck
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
class DriverOnboardingScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private fun waitForText(text: String) {
        compose.waitUntil(timeoutMillis = 3_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    // ---- ID check (design 22) ----

    @Test
    fun driverId_intro_showsEverySection_andDoItLaterSkips() {
        var later = false
        val vm = DriverIdViewModel(FakeTransporterApi())
        compose.setContent {
            TransporterTheme {
                DriverIdScreen(onContinue = {}, onDoLater = { later = true }, onOpenUrl = {}, vm = vm)
            }
        }

        compose.onNodeWithText("3/4").assertExists()
        compose.onNodeWithText("One Step Before You Drive").assertExists()
        compose.onNodeWithText("We check every driver's ID before their first trip. Have your NIN ready. You'll also take a quick selfie.").assertExists()
        compose.onNodeWithText("Verify my ID").assertExists()
        compose.onNodeWithText("Do it later").performClick()
        assertTrue(later)
    }

    @Test
    fun driverId_verify_consentThenBrowserThenApproved() {
        val api = FakeTransporterApi()
        api.onStartNin = { NinLink("https://kyc.example/check") }
        api.onVerification = { VerificationStatus(listOf(testCheck(status = "approved"))) }
        var opened: String? = null
        var continued = false
        val vm = DriverIdViewModel(api)
        compose.setContent {
            TransporterTheme {
                DriverIdScreen(onContinue = { continued = true }, onDoLater = {}, onOpenUrl = { opened = it }, vm = vm)
            }
        }

        compose.onNodeWithText("Verify my ID").performClick()
        waitForText("Agree and continue")
        compose.onNodeWithText("Identity check").assertExists() // consent dialog title
        compose.onNodeWithText("Agree and continue").performClick()

        compose.waitUntil(timeoutMillis = 3_000) { opened != null }
        assertEquals("https://kyc.example/check", opened)
        waitForText("Check your ID in the browser")

        compose.onNodeWithText("Check status").performClick()
        waitForText("ID verified")
        compose.onNodeWithText("Continue").performClick()
        assertTrue(continued)
    }

    @Test
    fun driverId_consentCanBeCancelled() {
        val api = FakeTransporterApi()
        val vm = DriverIdViewModel(api)
        compose.setContent {
            TransporterTheme { DriverIdScreen(onContinue = {}, onDoLater = {}, onOpenUrl = {}, vm = vm) }
        }

        compose.onNodeWithText("Verify my ID").performClick()
        waitForText("Cancel")
        compose.onNodeWithText("Cancel").performClick()

        compose.onNodeWithText("One Step Before You Drive").assertExists()
        compose.onNodeWithText("Agree and continue").assertDoesNotExist()
    }

    @Test
    fun driverId_rejected_showsTheReviewerNote_andRetry() {
        val api = FakeTransporterApi()
        api.onVerification = { VerificationStatus(listOf(testCheck(status = "rejected", note = "The selfie was blurry"))) }
        val vm = DriverIdViewModel(api)
        compose.setContent {
            TransporterTheme { DriverIdScreen(onContinue = {}, onDoLater = {}, onOpenUrl = {}, vm = vm) }
        }

        compose.onNodeWithText("Verify my ID").performClick()
        waitForText("Agree and continue")
        compose.onNodeWithText("Agree and continue").performClick()
        waitForText("Check your ID in the browser")
        compose.onNodeWithText("Check status").performClick()

        waitForText("We couldn't verify your ID")
        compose.onNodeWithText("The selfie was blurry").assertExists()
        compose.onNodeWithText("Try again").assertExists()
    }

    @Test
    fun driverSetupFromDashboard_startsAtStep1Of2() {
        val vm = DriverIdViewModel(FakeTransporterApi())
        compose.setContent {
            TransporterTheme {
                DriverIdScreen(onContinue = {}, onDoLater = {}, onOpenUrl = {}, setup = true, vm = vm)
            }
        }

        compose.onNodeWithText("1/2").assertExists()
        compose.onNodeWithText("3/4").assertDoesNotExist()
        compose.onNodeWithText("One Step Before You Drive").assertExists()
    }

    // ---- Your car (new step 4/4) ----

    @Test
    fun yourCar_setupFromDashboard_showsStep2Of2() {
        val vm = YourCarViewModel(FakeTransporterApi(), InMemorySessionStore(testSession()))
        compose.setContent { TransporterTheme { YourCarScreen(onDone = {}, setup = true, vm = vm) } }

        compose.onNodeWithText("2/2").assertExists()
        compose.onNodeWithText("4/4").assertDoesNotExist()
        compose.onNodeWithText("Tell us about your car").assertExists()
    }

    @Test
    fun doneDriver_setupFromDashboard_showsStep2Of2() {
        compose.setContent { TransporterTheme { DoneDriverScreen(onContinue = {}, setup = true) } }

        compose.onNodeWithText("2/2").assertExists()
        compose.onNodeWithText("Done, Driver!").assertExists()
    }

    @Test
    fun yourCar_showsEverySection_andSubmitAppliesAsADriver() {
        val api = FakeTransporterApi()
        var applied: ApplyBody? = null
        api.onApplyAsDriver = { applied = it }
        api.onRefresh = { testSession(access = "driver-access", refresh = "refresh-2", role = "driver") }
        val sessions = InMemorySessionStore(testSession(refresh = "refresh-1"))
        var done = false
        val vm = YourCarViewModel(api, sessions)
        compose.setContent { TransporterTheme { YourCarScreen(onDone = { done = true }, vm = vm) } }

        compose.onNodeWithText("4/4").assertExists()
        compose.onNodeWithText("Tell us about your car").assertExists()
        compose.onNodeWithText("Vehicle make").assertExists()
        compose.onNodeWithText("Model").assertExists()
        compose.onNodeWithText("Colour").assertExists()
        compose.onNodeWithText("Plate number").assertExists()
        compose.onNodeWithText("Passenger seats").assertExists()
        compose.onNodeWithText("Continue").assertIsNotEnabled()

        compose.onNodeWithTag("field:Vehicle make").performTextInput("Toyota")
        compose.onNodeWithTag("field:Model").performTextInput("Corolla")
        compose.onNodeWithTag("field:Colour").performTextInput("Silver")
        compose.onNodeWithTag("field:Plate number").performTextInput("abc123")
        compose.onNodeWithText("Continue").assertIsEnabled().performClick()

        compose.waitUntil(timeoutMillis = 3_000) { done }
        assertEquals(ApplyBody("Toyota", "Corolla", "Silver", "ABC123", 4), applied)
        assertEquals("driver", kotlinx.coroutines.runBlocking { sessions.current()?.role })
    }

    @Test
    fun yourCar_failure_showsMessage() {
        val api = FakeTransporterApi()
        api.onApplyAsDriver = { throw IOException("offline") }
        val vm = YourCarViewModel(api, InMemorySessionStore(testSession()))
        compose.setContent { TransporterTheme { YourCarScreen(onDone = {}, vm = vm) } }

        compose.onNodeWithTag("field:Vehicle make").performTextInput("Toyota")
        compose.onNodeWithTag("field:Model").performTextInput("Corolla")
        compose.onNodeWithTag("field:Plate number").performTextInput("abc123")
        compose.onNodeWithText("Continue").performClick()

        waitForText("No connection. Check your internet and try again.")
    }
}
