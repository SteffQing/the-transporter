package ng.transporter.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import ng.transporter.booking.BookingActions
import ng.transporter.booking.BookingContent
import ng.transporter.booking.BookingState
import ng.transporter.booking.NOW
import ng.transporter.booking.RideDetailsScreen
import ng.transporter.booking.RideDetailsViewModel
import ng.transporter.booking.account
import ng.transporter.booking.booking
import ng.transporter.booking.trip
import ng.transporter.model.Bank
import ng.transporter.model.BankAccount
import ng.transporter.model.BankAccountResponse
import ng.transporter.model.BanksResponse
import ng.transporter.model.Transfer
import ng.transporter.model.TransfersResponse
import ng.transporter.money.BankAccountScreen
import ng.transporter.money.BankAccountViewModel
import ng.transporter.money.MoneyHistoryScreen
import ng.transporter.money.MoneyHistoryViewModel
import ng.transporter.papers.FakePaperFiles
import ng.transporter.papers.LicenceScreen
import ng.transporter.papers.LicenceViewModel
import ng.transporter.papers.VehiclePapersScreen
import ng.transporter.papers.VehiclePapersViewModel
import ng.transporter.model.DriverTripsResponse
import ng.transporter.model.LatLng
import ng.transporter.model.PlaceResult
import ng.transporter.model.PlaceSearchResponse
import ng.transporter.model.RouteResponse
import ng.transporter.network.VerificationStatus
import ng.transporter.onboarding.CodeScreen
import ng.transporter.onboarding.CodeViewModel
import ng.transporter.onboarding.CreateAccountScreen
import ng.transporter.onboarding.CreateAccountViewModel
import ng.transporter.onboarding.DriverIdScreen
import ng.transporter.onboarding.DriverIdViewModel
import ng.transporter.onboarding.IntroScreen
import ng.transporter.onboarding.IntroViewModel
import ng.transporter.onboarding.LoginScreen
import ng.transporter.onboarding.LoginViewModel
import ng.transporter.onboarding.OnboardingDraft
import ng.transporter.onboarding.PasskeyOfferScreen
import ng.transporter.onboarding.PasskeyOfferViewModel
import ng.transporter.onboarding.Routes
import ng.transporter.onboarding.YourCarScreen
import ng.transporter.onboarding.YourCarViewModel
import ng.transporter.rider.DashboardScreen
import ng.transporter.rider.DashboardViewModel
import ng.transporter.rider.LocationAccess
import ng.transporter.rider.LocationSearchScreen
import ng.transporter.rider.LocationSearchViewModel
import ng.transporter.rider.LocationStatus
import ng.transporter.testing.FakeIntroStore
import ng.transporter.testing.FakePasskeys
import ng.transporter.testing.FakeRealtime
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemoryCurrentPlaceCache
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testCheck
import ng.transporter.testing.testDriverMe
import ng.transporter.testing.testSession
import ng.transporter.testing.testUser
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Draws whole screens to build/reports/tests/screens, so a change can be looked
 * at without a phone. The pictures travel with CI's test reports; nothing is
 * compared, the other tests judge behaviour.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xhdpi")
class ScreenPicturesTest {
    @get:Rule
    val compose = createComposeRule()

    private val api = FakeTransporterApi()
    private val draft = OnboardingDraft().apply { fullName = "Tunde Bakare"; email = "tunde@example.com" }

    private fun show(content: @Composable () -> Unit) = compose.setContent { TransporterTheme(content) }

    private fun picture(name: String) {
        compose.waitForIdle()
        val view = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnIdle { view.draw(Canvas(bitmap)) }
        val file = File("build/reports/tests/screens/$name.jpg").apply { parentFile?.mkdirs() }
        val small = Bitmap.createScaledBitmap(bitmap, bitmap.width / 2, bitmap.height / 2, true)
        file.outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 80, it) }
    }

    private fun intro(page: Int) {
        val vm = IntroViewModel(SavedStateHandle(mapOf("page" to page)), FakeIntroStore(), draft).apply { selectRole("driver") }
        show { IntroScreen({}, {}, vm) }
        picture("intro-${page + 1}")
    }

    @Test fun intro1() = intro(0)
    @Test fun intro2() = intro(1)
    @Test fun intro3() = intro(2)

    @Test
    fun createAccount() {
        val vm = CreateAccountViewModel(api, draft)
        show { CreateAccountScreen({}, {}, {}, vm) }
        compose.onNodeWithText("Email me a code").performClick()
        picture("create-account")
    }

    @Test
    fun code() {
        val vm = CodeViewModel(SavedStateHandle(mapOf("mode" to Routes.MODE_SIGNUP)), api, InMemorySessionStore(), draft)
        show { CodeScreen(Routes.MODE_SIGNUP, {}, {}, vm) }
        compose.onNodeWithTag("otp_input").performTextInput("482")
        picture("code")
    }

    @Test
    fun passkey() {
        val vm = PasskeyOfferViewModel(SavedStateHandle(), FakePasskeys(api))
        show { PasskeyOfferScreen({}, vm) }
        picture("passkey")
    }

    @Test
    fun login() {
        val vm = LoginViewModel(api, InMemorySessionStore(), FakePasskeys(api), draft)
        show { LoginScreen({}, {}, vm) }
        picture("login")
    }

    @Test
    fun driverId() {
        val vm = DriverIdViewModel(api)
        show { DriverIdScreen({}, {}, {}, vm) }
        picture("driver-id")
    }

    @Test
    fun yourCar() {
        val vm = YourCarViewModel(api, InMemorySessionStore(testSession()))
        show { YourCarScreen({}, vm) }
        picture("your-car")
    }

    @Test
    fun newDriverHome() {
        api.onMe = { testUser(role = "driver") }
        api.onDriverMe = { testDriverMe(status = "pending", verified = false) }
        api.onDriverTrips = { DriverTripsResponse() }
        api.onVerification = { VerificationStatus(listOf(testCheck("nin", "submitted"), testCheck("licence", "rejected", "The photo is blurry"))) }
        val sessions = InMemorySessionStore(testSession(role = "driver"))
        val vm = DashboardViewModel(api, sessions, FakeRealtime(sessions))
        show { DashboardScreen({}, joined = true, hour = 9, locationAccess = { LocationAccess(LocationStatus.READY, HERE) }, vm = vm) }
        picture("new-driver-home")
    }

    @Test
    fun licence() {
        api.onVerification = { VerificationStatus(listOf(testCheck("licence", "rejected", "The photo is blurry"))) }
        val vm = LicenceViewModel(api, FakePaperFiles(File("build/tmp").apply { mkdirs() }), SavedStateHandle())
        show { LicenceScreen({}, vm) }
        compose.waitForIdle()
        picture("licence")
    }

    @Test
    fun vehiclePapers() {
        val vm = VehiclePapersViewModel(api, FakePaperFiles(File("build/tmp").apply { mkdirs() }), SavedStateHandle())
        show { VehiclePapersScreen({}, vm) }
        compose.waitForIdle()
        picture("vehicle-papers")
    }

    @Test
    fun bankAccount() {
        api.onBanks = { BanksResponse(listOf(Bank("1", "Kuda"))) }
        val vm = BankAccountViewModel(api)
        show { BankAccountScreen({}, vm) }
        picture("bank-account")
    }

    @Test
    fun moneyHistory() {
        api.onTransfers = {
            TransfersResponse(
                listOf(
                    Transfer(2, "payout", tripId = "t1", amountKobo = 1_425_000, status = "ready", createdAt = "2026-12-21T09:00:00Z"),
                    Transfer(1, "refund", bookingId = "b1", amountKobo = 750_000, status = "sent", createdAt = "2026-12-18T09:00:00Z"),
                ),
            )
        }
        api.onBankAccount = { BankAccountResponse(BankAccount("1", "Kuda", "4321", "ADA OBI")) }
        val vm = MoneyHistoryViewModel(api)
        show { MoneyHistoryScreen({}, {}, vm) }
        picture("money-history")
    }

    @Test fun profileDriver() = profile("driver")
    @Test fun profileRider() = profile("rider")

    private fun profile(role: String) {
        api.onMe = { testUser(role = role) }
        val sessions = InMemorySessionStore(testSession(role = role))
        val vm = DashboardViewModel(api, sessions, FakeRealtime(sessions))
        show { DashboardScreen({}, hour = 9, locationAccess = { LocationAccess(LocationStatus.READY, HERE) }, vm = vm) }
        compose.onNodeWithText("Profile").performClick()
        picture("profile-$role")
    }

    private fun search(vararg args: Pair<String, String>): LocationSearchViewModel {
        api.onSearchPlaces = { _, _, _ ->
            PlaceSearchResponse(
                listOf(
                    PlaceResult("Lokoja", state = "Kogi", kind = "City", lat = 7.8, lng = 6.74),
                    PlaceResult("Lokoja Market", area = "Lokoja", kind = "Market", lat = 7.81, lng = 6.75),
                    PlaceResult("Ganaja Junction", area = "Lokoja", kind = "Junction", lat = 7.74, lng = 6.73),
                ),
            )
        }
        api.onRoute = { _, _, _, _ -> RouteResponse(distanceM = 198_000, durationS = 9_000) }
        val handle = SavedStateHandle(mapOf("field" to "TO", "from" to "Abuja", "fromLat" to "9.06", "fromLng" to "7.49", *args))
        val vm = LocationSearchViewModel(handle, api, InMemoryCurrentPlaceCache()).apply { debounceMs = 0 }
        show {
            LocationSearchScreen(
                {}, {}, vm, { LocationAccess(LocationStatus.READY, HERE) },
                { _, modifier, _, _ -> Box(modifier.background(TColor.mapWater)) },
            )
        }
        return vm
    }

    @Test
    fun searchTyping() {
        search()
        compose.onNodeWithTag("end_to").performClick()
        compose.onNodeWithTag("place_input").performTextInput("Lok")
        picture("search-typing")
    }

    @Test
    fun searchPin() {
        val vm = search()
        compose.runOnIdle { vm.openPin() }
        picture("search-pin")
    }

    @Test
    fun searchRoute() {
        val vm = search()
        compose.runOnIdle { vm.choose(PlaceResult("Lokoja", lat = 7.8, lng = 6.74)) }
        picture("search-route")
    }

    private fun bookingPicture(name: String, s: BookingState) {
        show { BookingContent(s, NOW, BookingActions()) }
        picture("booking-$name")
    }

    private fun booked(status: String) = BookingState(loading = false, booking = booking(status))

    @Test fun bookingWaiting() = bookingPicture("waiting", booked("pending"))
    @Test fun bookingPay() = bookingPicture("pay", booked("approved").copy(payTo = account()))
    @Test fun bookingPart() = bookingPicture("part", booked("approved").copy(payTo = account(received = 1_000_000)))
    @Test fun bookingChecking() = bookingPicture("checking", booked("approved").copy(payTo = account(), saidSent = true))
    @Test fun bookingPaid() = bookingPicture("paid", booked("confirmed"))
    @Test fun bookingTimeUp() = bookingPicture("time-up", booked("released"))

    @Test
    fun rideDetails() {
        api.onTripDetail = { _, _, _ -> trip() }
        val handle = SavedStateHandle(mapOf("id" to "t1", "boardM" to 50_000, "alightM" to 200_000, "board" to "Jabi Park", "alight" to "Lokoja Market", "seats" to 2))
        val vm = RideDetailsViewModel(handle, api, InMemorySessionStore(testSession()))
        show { RideDetailsScreen({}, {}, vm) }
        picture("ride-details")
    }

    private companion object {
        val HERE = LatLng(9.07, 7.46)
    }
}
