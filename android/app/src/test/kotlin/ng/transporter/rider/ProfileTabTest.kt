package ng.transporter.rider

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import ng.transporter.network.Impact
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
    private var becameDriver = 0

    private fun render(role: String, papers: List<Paper>? = null, ready: Long = 0, riderId: PaperStatus? = null, impact: Impact? = null) {
        val state = DashboardState(
            loading = false, userName = "Tunde Adeyemi", userEmail = "tunde@example.com", userPhone = "+2348030000000",
            role = role, papers = papers, readyKobo = ready, riderId = riderId, impact = impact,
        )
        compose.setContent { TransporterTheme { ProfileTab(state, onBecomeDriver = { becameDriver++ }, onOpenRoute = { opened += it }) } }
    }

    @Test
    fun everyoneHasTheSameTop_andARiderCanBecomeADriver() {
        render("rider")
        compose.onNodeWithText("Tunde Adeyemi").assertExists()
        compose.onNodeWithText("tunde@example.com").assertExists()
        compose.onNodeWithText("+2348030000000").assertExists()
        compose.onNodeWithText("Your details").performScrollTo().performClick()
        compose.onNodeWithText("Payment").performScrollTo().performClick()
        compose.onNodeWithText("Settings").performScrollTo().performClick()
        assertEquals(listOf(Routes.ACCOUNT_DETAILS, Routes.ACCOUNT_PAYMENT, Routes.ACCOUNT_SETTINGS), opened)
        compose.onNodeWithText("Driver's licence").assertDoesNotExist()
        compose.onNodeWithText("Become a driver").performScrollTo().performClick()
        assertEquals(1, becameDriver)
    }

    @Test
    fun aDriver_seesWhereEachPaperStands() {
        render("driver", listOf(Paper(Paper.Kind.ID, PaperStatus.DONE), Paper(Paper.Kind.LICENCE, PaperStatus.CHECKING), Paper(Paper.Kind.VEHICLE, PaperStatus.DONE)))
        compose.onNodeWithContentDescription("ID verified").assertExists()
        compose.onNodeWithText("Verify your ID").assertDoesNotExist()
        compose.onNodeWithText("Being checked").performScrollTo().assertExists()
        compose.onNodeWithText("Approved").performScrollTo().assertExists()
        compose.onNodeWithText("Driver's licence").performScrollTo().performClick()
        compose.onNodeWithText("Vehicle papers").performScrollTo().performClick()
        assertEquals(listOf(Routes.DRIVER_LICENCE, Routes.DRIVER_VEHICLE_PAPERS), opened)
        compose.onNodeWithText("Become a driver").assertDoesNotExist()
    }

    @Test
    fun aRiderCanVerifyTheirIdToo() {
        render("rider", riderId = PaperStatus.ADD)
        compose.onNodeWithText("Verify your ID").performScrollTo().performClick()
        assertEquals(listOf(Routes.DRIVER_IDENTITY), opened)
    }

    @Test
    fun aRiderWithARefund_seesItCanBeWithdrawn() {
        render("rider", ready = 750_000)
        compose.onNodeWithText("₦7,500 ready to withdraw").performScrollTo().assertExists()
    }

    @Test
    fun co2Savings_areAnEstimateFromRealRides() {
        render("rider", impact = Impact(sharedRides = 3, co2SavedGrams = 91_600))
        compose.onNodeWithText("About 92 kg of CO₂ saved").assertExists()
        assertEquals("640 g", formatCo2(640))
    }
}
