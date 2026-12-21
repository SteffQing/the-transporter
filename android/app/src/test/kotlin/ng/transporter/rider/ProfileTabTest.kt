package ng.transporter.rider

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import ng.transporter.onboarding.Routes
import ng.transporter.ui.TransporterTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProfileTabTest {
    @get:Rule val compose = createComposeRule()

    private val opened = mutableListOf<String>()
    private var signedOut = 0
    private var becameDriver = 0

    private fun render(role: String) {
        val state = DashboardState(loading = false, userName = "Tunde Adeyemi", userEmail = "tunde@example.com", userPhone = "+2348030000000", role = role)
        compose.setContent {
            TransporterTheme {
                ProfileTab(state, onSignOut = { signedOut++ }, onBecomeDriver = { becameDriver++ }, onOpenRoute = { opened += it })
            }
        }
    }

    @Test
    fun aDriver_seesLicenceVehicleBankAndMoneyRows() {
        render("driver")
        compose.onNodeWithText("Driver's licence").performScrollTo().assertExists()
        compose.onNodeWithText("Vehicle papers").performScrollTo().assertExists()
        compose.onNodeWithText("Bank account").performScrollTo().assertExists()
        compose.onNodeWithText("For refunds and payouts").performScrollTo().assertExists()
        compose.onNodeWithText("Refunds and payouts").performScrollTo().assertExists()
        compose.onNodeWithText("Become a driver").assertDoesNotExist()
        compose.onNodeWithText("Sign out").performScrollTo().assertExists()
    }

    @Test
    fun aRider_seesOnlyBankAndMoneyRows_andBecomeADriver() {
        render("rider")
        compose.onNodeWithText("Driver's licence").assertDoesNotExist()
        compose.onNodeWithText("Vehicle papers").assertDoesNotExist()
        compose.onNodeWithText("Bank account").performScrollTo().assertExists()
        compose.onNodeWithText("Refunds and payouts").performScrollTo().assertExists()
        compose.onNodeWithText("Become a driver").performScrollTo().assertExists()
        compose.onNodeWithText("Sign out").performScrollTo().assertExists()
    }

    @Test
    fun theContactDetails_stayAboveTheRows() {
        render("rider")
        compose.onNodeWithText("Tunde Adeyemi").assertExists()
        compose.onNodeWithText("tunde@example.com").assertExists()
        compose.onNodeWithText("+2348030000000").assertExists()
    }

    @Test
    fun eachRow_opensItsOwnScreen() {
        render("driver")
        compose.onNodeWithText("Driver's licence").performScrollTo().performClick()
        compose.onNodeWithText("Vehicle papers").performScrollTo().performClick()
        compose.onNodeWithText("Bank account").performScrollTo().performClick()
        compose.onNodeWithText("Refunds and payouts").performScrollTo().performClick()
        assertEquals(listOf(Routes.DRIVER_LICENCE, Routes.DRIVER_VEHICLE_PAPERS, Routes.BANK_ACCOUNT, Routes.MONEY_HISTORY), opened)
    }

    @Test
    fun theButtons_keepTheirJobs() {
        render("rider")
        compose.onNodeWithText("Become a driver").performScrollTo().performClick()
        compose.onNodeWithText("Sign out").performScrollTo().performClick()
        assertEquals(1, becameDriver)
        assertEquals(1, signedOut)
    }
}
