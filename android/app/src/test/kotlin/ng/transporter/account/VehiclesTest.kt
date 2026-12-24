package ng.transporter.account

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import ng.transporter.model.Vehicle
import ng.transporter.onboarding.YourCarScreen
import ng.transporter.onboarding.YourCarViewModel
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testSession
import ng.transporter.ui.TransporterTheme
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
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
class VehiclesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val api = FakeTransporterApi()
    private val corolla = Vehicle("v1", "Toyota", "Corolla", "Silver", "ABC 123 XY", 4, "car")
    private val pilot = Vehicle("v2", "Honda", "Pilot", "Black", "LAG 777 AA", 6, "suv")
    private var added = 0

    private fun waitForText(text: String) =
        compose.waitUntil(4_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun show(vm: VehiclesViewModel = VehiclesViewModel(api)): VehiclesViewModel {
        compose.setContent { TransporterTheme { VehiclesScreen({}, { added++ }, vm) } }
        return vm
    }

    @Test
    fun everyVehicleIsListed_andTheFirstIsTheOneTripsUse() {
        api.vehicles += listOf(corolla, pilot)
        show()
        waitForText("Silver Toyota Corolla")
        compose.onNodeWithText("ABC 123 XY, 4 seats").assertExists()
        compose.onNodeWithText("Black Honda Pilot").assertExists()
        compose.onNodeWithText("LAG 777 AA, 6 seats").assertExists()
        assertEquals(1, compose.onAllNodesWithText("Used for your trips").fetchSemanticsNodes().size)
        compose.onNodeWithText("Edit").assertDoesNotExist()
        compose.onNodeWithText("Save").assertDoesNotExist()
    }

    @Test
    fun deleting_asksFirst_thenTakesItOffTheList() {
        api.vehicles += listOf(corolla, pilot)
        val vm = show()
        waitForText("Silver Toyota Corolla")
        compose.onAllNodesWithText("Delete")[0].performClick()
        waitForText("Delete this vehicle?")
        compose.onNodeWithText("Keep it").performClick()
        assertEquals(2, api.vehicles.size)

        compose.onAllNodesWithText("Delete")[0].performClick()
        compose.onNodeWithText("Delete it").performClick()
        compose.waitUntil(4_000) { vm.state.value.vehicles?.size == 1 }
        assertEquals(listOf(pilot), api.vehicles)
        // The Honda moves up and is now the one trips use.
        waitForText("Used for your trips")
        compose.onNodeWithText("Silver Toyota Corolla").assertDoesNotExist()
    }

    @Test
    fun aFailedDelete_saysWhy_andKeepsTheVehicle() {
        api.vehicles += corolla
        api.onDeleteVehicle = { throw HttpException(Response.error<Any>(404, """{"error":{"code":"not_found","message":"vehicle not found"}}""".toResponseBody())) }
        val vm = show()
        waitForText("Silver Toyota Corolla")
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Delete it").performClick()
        waitForText("vehicle not found")
        assertEquals(listOf(corolla), vm.state.value.vehicles)
    }

    @Test
    fun withNoVehicle_itSaysToAddOne_andTheButtonAdds() {
        show()
        waitForText("You have no vehicle. Add the one you drive before you publish a trip.")
        compose.onNodeWithText("Add a vehicle").performClick()
        assertEquals(1, added)
    }

    @Test
    fun aLoadFailure_canBeTriedAgain() {
        var fail = true
        api.onVehicles = { if (fail) throw IOException("offline") else listOf(corolla) }
        show()
        waitForText("We couldn't open your vehicles")
        compose.onNodeWithText("Add a vehicle").assertDoesNotExist()
        fail = false
        compose.onNodeWithText("Try again").performClick()
        waitForText("Silver Toyota Corolla")
    }

    @Test
    fun addingFromProfile_usesTheFormWithAnAddButton() {
        var done = false
        val vm = YourCarViewModel(api, InMemorySessionStore(testSession()))
        compose.setContent { TransporterTheme { YourCarScreen(onDone = { done = true }, vm = vm, adding = true, onBack = {}) } }
        compose.onNodeWithText("Add a vehicle").assertExists()
        compose.onNodeWithText("Add vehicle").assertIsNotEnabled()
        compose.runOnIdle { vm.onMake("Kia"); vm.onModel("Rio"); vm.onPlate("kja 1 aa") }
        compose.onNodeWithText("Add vehicle").performClick()
        compose.waitUntil(4_000) { done }
        assertEquals("KJA 1 AA", api.vehicles.single().plateNumber)
        assertTrue(api.vehicles.single().vehicleMake == "Kia")
    }

    @Test
    fun theWordsForAVehicle() {
        assertEquals("Silver Toyota Corolla", vehicleName(corolla))
        assertEquals("Toyota Corolla", vehicleName(corolla.copy(vehicleColor = "")))
        assertEquals("ABC 123 XY, 4 seats", vehicleFacts(corolla))
        assertEquals("ABC 123 XY, 1 seat", vehicleFacts(corolla.copy(seats = 1)))
    }
}
