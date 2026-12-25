package ng.transporter.account

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import ng.transporter.model.DriverMe
import ng.transporter.onboarding.YourCarScreen
import ng.transporter.onboarding.YourCarViewModel
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.MemoryResponseCache
import ng.transporter.rider.Saved
import ng.transporter.network.VerificationStatus
import ng.transporter.rider.PaperStatus
import ng.transporter.testing.testCheck
import ng.transporter.testing.testDriverMe
import ng.transporter.testing.testSession
import ng.transporter.ui.TransporterTheme
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VehicleTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val api = FakeTransporterApi()
    private val corolla = testDriverMe().driver
    private var added = 0
    private var deletes = 0

    private fun waitForText(text: String) =
        compose.waitUntil(4_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun show(cache: MemoryResponseCache? = null): VehicleViewModel {
        val vm = if (cache == null) VehicleViewModel(api) else VehicleViewModel(api, cache)
        compose.setContent { TransporterTheme { VehicleScreen({}, { added++ }, vm = vm) } }
        return vm
    }

    @Test
    fun theVehicleIsShown_withDelete_andNoEdit() {
        show()
        waitForText("Silver Toyota Corolla")
        compose.onNodeWithText("ABC123, 4 seats").assertExists()
        compose.onNodeWithText("To change the vehicle, delete it and add the new one.").assertExists()
        compose.onNodeWithText("Edit").assertDoesNotExist()
        compose.onNodeWithText("Save").assertDoesNotExist()
        compose.onNodeWithText("Add your vehicle").assertDoesNotExist()
    }

    @Test
    fun deleting_asksFirst_thenOffersToAddTheNewOne() {
        api.onDeleteVehicle = { deletes++ }
        val vm = show()
        waitForText("Silver Toyota Corolla")
        compose.onNodeWithText("Delete").performClick()
        waitForText("Delete your vehicle?")
        compose.onNodeWithText("Keep it").performClick()
        assertEquals(0, deletes)

        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Delete it").performClick()
        compose.waitUntil(4_000) { vm.state.value.vehicle == null }
        assertEquals(1, deletes)
        waitForText("You have no vehicle. Add the one you drive before you publish a trip.")
        compose.onNodeWithText("Add your vehicle").performClick()
        assertEquals(1, added)
    }

    @Test
    fun aFailedDelete_saysWhy_andKeepsTheVehicle() {
        api.onDeleteVehicle = { throw HttpException(Response.error<Any>(404, """{"error":{"code":"not_found","message":"you have no vehicle to delete"}}""".toResponseBody())) }
        val vm = show()
        waitForText("Silver Toyota Corolla")
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Delete it").performClick()
        waitForText("you have no vehicle to delete")
        assertEquals(corolla, vm.state.value.vehicle)
    }

    @Test
    fun aDriverWithNoVehicle_isAskedToAddOne() {
        api.onDriverMe = { DriverMe(corolla.copy(vehicleMake = "", vehicleModel = "", vehicleColor = "", plateNumber = "")) }
        val vm = show()
        waitForText("Add your vehicle")
        assertNull(vm.state.value.vehicle)
        assertTrue(vm.state.value.loaded)
    }

    @Test
    fun aLoadFailure_canBeTriedAgain() {
        var fail = true
        api.onDriverMe = { if (fail) throw IOException("offline") else testDriverMe() }
        show()
        waitForText("We couldn't open your vehicle")
        compose.onNodeWithText("Add your vehicle").assertDoesNotExist()
        fail = false
        compose.onNodeWithText("Try again").performClick()
        waitForText("Silver Toyota Corolla")
    }

    @Test
    fun addingTheNewOne_usesTheFormWithASaveButton() {
        var done = false
        var plate: String? = null
        api.onApplyAsDriver = { plate = it.plateNumber }
        val vm = YourCarViewModel(api, InMemorySessionStore(testSession()))
        compose.setContent { TransporterTheme { YourCarScreen(onDone = { done = true }, vm = vm, adding = true, onBack = {}) } }
        compose.onNodeWithText("Add your vehicle").assertExists()
        compose.onNodeWithText("Save vehicle").assertIsNotEnabled()
        compose.runOnIdle { vm.onMake("Kia"); vm.onModel("Rio"); vm.onPlate("kja 1 aa") }
        compose.onNodeWithText("Save vehicle").performClick()
        compose.waitUntil(4_000) { done }
        assertEquals("KJA 1 AA", plate)
    }

    @Test
    fun theVehiclesPapers_areOnItsPage_andOpenFromThere() {
        var papersOpened = 0
        compose.setContent { TransporterTheme { VehicleScreen({}, {}, onPapers = { papersOpened++ }, vm = VehicleViewModel(api)) } }
        waitForText("Vehicle papers")
        assertTrue(compose.onAllNodesWithText("Approved").fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithText("Vehicle papers").performClick()
        assertEquals(1, papersOpened)
    }

    @Test
    fun papersOfADeletedVehicle_askForTheNewOnes() {
        // The server withdrew the old car's papers: the new car needs its own.
        api.onDriverMe = { testDriverMe(verified = false) }
        api.onVerification = { VerificationStatus(listOf(testCheck(kind = "vehicle", status = "withdrawn"))) }
        val vm = show()
        waitForText("Photos, insurance and ownership")
        assertEquals(PaperStatus.ADD, vm.state.value.papers?.status)
    }

    @Test
    fun papersBeingChecked_sayso() {
        api.onDriverMe = { testDriverMe(verified = false) }
        api.onVerification = { VerificationStatus(listOf(testCheck(kind = "vehicle", status = "submitted"))) }
        show()
        waitForText("Being checked")
    }

    @Test
    fun papersThatFailToLoad_leaveTheVehicleShowing() {
        api.onVerification = { throw IOException("offline") }
        show()
        waitForText("Silver Toyota Corolla")
    }

    @Test
    fun deletingTheVehicle_takesItsPapersWithIt() {
        val vm = show()
        waitForText("Vehicle papers")
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Delete it").performClick()
        compose.waitUntil(4_000) { vm.state.value.vehicle == null }
        assertNull(vm.state.value.papers)
        compose.onNodeWithText("Vehicle papers").assertDoesNotExist()
        // The licence is the driver's: it stays.
        compose.onNodeWithText("Driver's licence").assertExists()
    }

    @Test
    fun theWordsForAVehicle() {
        assertEquals("Silver Toyota Corolla", vehicleName(corolla))
        assertEquals("Toyota Corolla", vehicleName(corolla.copy(vehicleColor = "")))
        assertEquals("ABC123, 4 seats", vehicleFacts(corolla))
        assertEquals("ABC123, 1 seat", vehicleFacts(corolla.copy(seats = 1)))
        assertTrue(hasVehicle(corolla))
        assertFalse(hasVehicle(corolla.copy(plateNumber = "")))
    }

    @Test
    fun theSavedVehicle_showsAtOnce_whileItChecks() {
        val cache = MemoryResponseCache()
        kotlinx.coroutines.runBlocking { cache.put(Saved.DRIVER, DriverMe.serializer(), DriverMe(corolla)) }
        val answer = kotlinx.coroutines.CompletableDeferred<DriverMe>()
        api.onDriverMe = { answer.await() }
        val vm = VehicleViewModel(api, cache)
        compose.setContent { TransporterTheme { VehicleScreen({}, { added++ }, vm = vm) } }
        waitForText("Silver Toyota Corolla")
        answer.complete(DriverMe(corolla.copy(vehicleColor = "Black")))
        waitForText("Black Toyota Corolla")
    }

    @Test
    fun deleting_forgetsTheSavedVehicle() {
        val cache = MemoryResponseCache()
        val vm = show(cache)
        waitForText("Silver Toyota Corolla")
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Delete it").performClick()
        compose.waitUntil(4_000) { vm.state.value.vehicle == null }
        val saved = kotlinx.coroutines.runBlocking { cache.get(Saved.DRIVER, DriverMe.serializer()) }
        assertFalse(hasVehicle(saved!!.driver))
    }

    @Test
    fun theLicence_isOnTheSamePage_andOpensFromThere() {
        var licenceOpened = 0
        api.onDriverMe = { testDriverMe(verified = false) }
        api.onVerification = { VerificationStatus(listOf(testCheck(kind = "licence", status = "rejected"))) }
        compose.setContent { TransporterTheme { VehicleScreen({}, {}, onLicence = { licenceOpened++ }, vm = VehicleViewModel(api)) } }
        waitForText("Driver's licence")
        compose.onNodeWithText("Vehicle and licence").assertExists()
        compose.onNodeWithText("Needs fixing").assertExists()
        compose.onNodeWithText("Driver's licence").performClick()
        assertEquals(1, licenceOpened)
    }
}
