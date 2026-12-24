package ng.transporter.rider

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import ng.transporter.account.PhotoActions
import ng.transporter.account.PhotoSheet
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
    private var removed = 0
    private var sheetClosed = 0

    private fun render(
        role: String,
        papers: List<Paper>? = null,
        ready: Long = 0,
        riderId: PaperStatus? = null,
        impact: Impact? = null,
        driverStatus: String? = null,
        vehicleLine: String = "",
        photo: String? = null,
    ) {
        val state = DashboardState(
            loading = false, userName = "Tunde Adeyemi", userEmail = "tunde@example.com", userPhone = "+2348030000000",
            role = role, papers = papers, readyKobo = ready, riderId = riderId, impact = impact,
            driverStatus = driverStatus, vehicleLine = vehicleLine, photo = photo,
        )
        compose.setContent {
            TransporterTheme { ProfileTab(state, onBecomeDriver = { becameDriver++ }, onOpenRoute = { opened += it }) }
        }
    }

    @Test
    fun theHeader_showsTheName_withoutTheEmailOrPhone() {
        render("rider")
        compose.onNodeWithText("Tunde Adeyemi").assertExists()
        compose.onNodeWithText("TA").assertExists()
        compose.onNodeWithContentDescription("Change profile photo").assertDoesNotExist()
        compose.onNodeWithText("tunde@example.com").assertDoesNotExist()
        compose.onNodeWithText("+2348030000000").assertDoesNotExist()
    }

    @Test
    fun everyoneHasTheSameMenu_andARiderCanBecomeADriver() {
        render("rider")
        compose.onNodeWithText("Your details").performScrollTo().performClick()
        compose.onNodeWithText("Payment").performScrollTo().performClick()
        compose.onNodeWithText("Support").performScrollTo().performClick()
        compose.onNodeWithText("Safety").performScrollTo().performClick()
        compose.onNodeWithText("Settings").performScrollTo().performClick()
        assertEquals(
            listOf(Routes.ACCOUNT_DETAILS, Routes.ACCOUNT_PAYMENT, Routes.ACCOUNT_SUPPORT, Routes.ACCOUNT_SAFETY, Routes.ACCOUNT_SETTINGS),
            opened,
        )
        compose.onNodeWithText("Driver's licence").assertDoesNotExist()
        compose.onNodeWithText("Your vehicle").assertDoesNotExist()
        compose.onNodeWithText("Become a driver").performScrollTo().performClick()
        assertEquals(1, becameDriver)
    }

    @Test
    fun thePaymentRow_saysWhatIsInsideUntilThereIsMoneyToWithdraw() {
        render("rider")
        compose.onNodeWithText("Payouts and bank account").performScrollTo().assertExists()
    }

    @Test
    fun aRiderWithARefund_seesItCanBeWithdrawn() {
        render("rider", ready = 750_000)
        compose.onNodeWithText("₦7,500 ready to withdraw").performScrollTo().assertExists()
    }

    @Test
    fun aDriver_seesWhereEachPaperStands_andTheirVerifiedBadge() {
        render(
            "driver",
            listOf(Paper(Paper.Kind.ID, PaperStatus.DONE), Paper(Paper.Kind.LICENCE, PaperStatus.CHECKING), Paper(Paper.Kind.VEHICLE, PaperStatus.FIX)),
            vehicleLine = "Toyota Corolla, ABC123AA, 4 seats",
        )
        compose.onNodeWithContentDescription("ID verified").assertExists()
        compose.onNodeWithText("Verify your ID").assertDoesNotExist()
        compose.onNodeWithText("Being checked").performScrollTo().assertExists()
        compose.onNodeWithText("Vehicle papers").assertDoesNotExist()
        // Only the car: the papers are on its own page, and Driving has no heading.
        compose.onNodeWithText("Toyota Corolla, ABC123AA, 4 seats").performScrollTo().assertExists()
        compose.onNodeWithText("Needs fixing").assertDoesNotExist()
        compose.onNodeWithText("Driving").assertDoesNotExist()
        compose.onNodeWithText("Driver's licence").performScrollTo().performClick()
        compose.onNodeWithText("Your vehicle").performScrollTo().performClick()
        assertEquals(listOf(Routes.DRIVER_LICENCE, Routes.ACCOUNT_VEHICLE), opened)
        compose.onNodeWithText("Become a driver").assertDoesNotExist()
    }

    @Test
    fun aDriver_seesTheirFirstVehicle_andNoEarningsRow() {
        render("driver", vehicleLine = "Toyota Corolla, ABC123AA, 4 seats", ready = 1_250_000)
        compose.onNodeWithText("Toyota Corolla, ABC123AA, 4 seats").performScrollTo().assertExists()
        compose.onNodeWithText("Your vehicle").performScrollTo().performClick()
        assertEquals(listOf(Routes.ACCOUNT_VEHICLE), opened)
        compose.onNodeWithText("Earnings and payouts").assertDoesNotExist()
        // The money is on the Payment row only.
        compose.onAllReady("₦12,500 ready to withdraw", 1)
    }

    @Test
    fun aDriverWithoutACarOnRecord_isAskedToAddOne() {
        render("driver")
        compose.onNodeWithText("Add the vehicle you drive").performScrollTo().assertExists()
    }

    @Test
    fun aDriverWaitingForApproval_isToldSo() {
        render("driver", driverStatus = "pending")
        compose.onNodeWithText("Driver pending").assertExists()
        compose.onNodeWithText("Waiting for approval").performScrollTo().assertExists()
    }

    @Test
    fun anApprovedDriver_hasTheBadge_butNoStatusRow() {
        render("driver", driverStatus = "approved")
        compose.onNodeWithText("Driver approved").assertExists()
        compose.onNodeWithText("Approved, you can publish trips").assertDoesNotExist()
    }

    @Test
    fun aSuspendedDriver_isSentToSupport() {
        render("driver", driverStatus = "suspended")
        compose.onNodeWithText("Driver suspended").assertExists()
        compose.onNodeWithText("Suspended, contact support").performScrollTo().performClick()
        assertEquals(listOf(Routes.ACCOUNT_SUPPORT), opened)
    }

    @Test
    fun aDriverWhoseStatusIsUnknown_showsNoStatus() {
        render("driver")
        compose.onNodeWithText("Driver pending").assertDoesNotExist()
        compose.onNodeWithText("Waiting for approval").assertDoesNotExist()
        compose.onNodeWithText("Your vehicle").performScrollTo().assertExists()
    }

    @Test
    fun aRiderHasNoDriverBadge_evenIfTheServerSendsAStatus() {
        render("rider", driverStatus = "approved")
        compose.onNodeWithText("Driver approved").assertDoesNotExist()
    }

    @Test
    fun aRiderCanVerifyTheirIdToo() {
        render("rider", riderId = PaperStatus.ADD)
        compose.onNodeWithText("Verify your ID").performScrollTo().performClick()
        assertEquals(listOf(Routes.DRIVER_IDENTITY), opened)
    }

    @Test
    fun theCo2Badge_showsZeroUntilTheFirstSharedRide() {
        render("rider", impact = Impact())
        compose.onNodeWithText("0 kg").assertExists()
    }

    @Test
    fun withoutImpactNumbers_thereIsNoCo2Badge() {
        render("rider")
        compose.onNodeWithText("0 kg").assertDoesNotExist()
    }

    @Test
    fun tappingTheCo2Badge_explainsItIsAnEstimate() {
        render("rider", impact = Impact(sharedRides = 3, co2SavedGrams = 91_600))
        compose.onNodeWithText("92 kg").performClick()
        compose.onNodeWithText("Your CO₂ savings").assertExists()
        compose.onNodeWithText("About 92 kg of CO₂ saved").assertExists()
        compose.onNodeWithText("From 3 shared rides, compared with taking separate cars.").assertExists()
        compose.onNodeWithText("This is an estimate, not a measurement.").assertExists()
        compose.onNodeWithText("Got it").performClick()
        compose.onNodeWithText("About 92 kg of CO₂ saved").assertDoesNotExist()
        assertEquals("640 g", formatCo2(640))
    }

    @Test
    fun theCo2Sheet_beforeAnyRide_saysHowToStart() {
        render("rider", impact = Impact())
        compose.onNodeWithText("0 kg").performClick()
        compose.onNodeWithText("Finish a shared ride and see what you saved.").assertExists()
    }

    @Test
    fun thePicture_isOnlyShown_itChangesOnYourDetails() {
        render("rider", photo = "p1")
        compose.onNodeWithContentDescription("Change profile photo").assertDoesNotExist()
        compose.onNodeWithText("TA").performClick()
        compose.onNodeWithText("Choose a photo").assertDoesNotExist()
        assertEquals(emptyList<String>(), opened)
    }

    // The photo sheet itself, as Your details uses it.

    private fun sheet(hasPhoto: Boolean, busy: Boolean = false, error: String? = null) {
        val actions = PhotoActions(busy = busy, error = error, onRemove = { removed++ })
        compose.setContent { TransporterTheme { PhotoSheet(hasPhoto = hasPhoto, photo = actions, onClose = { sheetClosed++ }) } }
    }

    @Test
    fun theSheet_hasNoRemoveUntilThereIsAPhoto() {
        sheet(hasPhoto = false)
        compose.onNodeWithText("Choose a photo").assertExists()
        compose.onNodeWithText("Remove photo").assertDoesNotExist()
    }

    @Test
    fun withAPhoto_theSheetCanRemoveIt_andCloses() {
        sheet(hasPhoto = true)
        compose.onNodeWithText("Remove photo").performClick()
        assertEquals(1, removed)
        assertEquals(1, sheetClosed)
    }

    @Test
    fun whileAPickedPhotoIsMadeReady_theSheetShowsProgress_andCantBeUsedTwice() {
        sheet(hasPhoto = true, busy = true)
        compose.onNodeWithText("Getting your photo ready").assertExists()
        compose.onNodeWithText("Choose a photo").assertIsNotEnabled()
        compose.onNodeWithText("Remove photo").assertIsNotEnabled()
    }

    @Test
    fun aPhotoProblem_staysInTheSheet() {
        sheet(hasPhoto = false, error = "That file is over 5 MB. Choose a smaller one.")
        compose.onNodeWithText("That file is over 5 MB. Choose a smaller one.").assertExists()
    }

    @Test
    fun aPhotoMadeReady_closesTheSheet_evenIfItWasNeverSeenBusy() {
        var ready by mutableStateOf<String?>(null)
        compose.setContent {
            TransporterTheme { PhotoSheet(hasPhoto = false, photo = PhotoActions(ready = ready), onClose = { sheetClosed++ }) }
        }
        compose.onNodeWithText("Choose a photo").assertExists()
        assertEquals(0, sheetClosed)
        compose.runOnIdle { ready = "/files/face-1.jpg" }
        compose.waitUntil(4_000) { sheetClosed == 1 }
    }


    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllReady(text: String, count: Int) {
        assertEquals(count, onAllNodesWithText(text).fetchSemanticsNodes().size)
    }
}
