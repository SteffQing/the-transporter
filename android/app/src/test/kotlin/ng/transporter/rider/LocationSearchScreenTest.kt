package ng.transporter.rider

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CompletableDeferred
import ng.transporter.model.LatLng
import ng.transporter.model.PlaceResult
import ng.transporter.model.PlaceSearchResponse
import ng.transporter.model.ReversePlaceResponse
import ng.transporter.model.RouteResponse
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemoryCurrentPlaceCache
import ng.transporter.ui.MapScene
import ng.transporter.ui.TransporterTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LocationSearchScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val api = FakeTransporterApi()
    private val here = LatLng(9.07, 7.46)
    private var scene: MapScene? = null
    private var tapPlace: (Int) -> Unit = {}
    private var settle: (LatLng) -> Unit = {}
    private var picked: PickedRoute? = null
    private var left = false

    private val jabi = PlaceResult("Jabi Park", area = "Abuja", kind = "Bus station", lat = 9.07, lng = 7.42)
    private val lokoja = PlaceResult("Lokoja", state = "Kogi", kind = "City", lat = 7.8, lng = 6.74)

    private fun open(vararg args: Pair<String, String>, access: LocationAccess = LocationAccess(LocationStatus.READY, here)): LocationSearchViewModel {
        val handle = SavedStateHandle(mapOf("field" to "TO", *args))
        val vm = LocationSearchViewModel(handle, api, InMemoryCurrentPlaceCache()).apply { debounceMs = 0 }
        compose.setContent {
            TransporterTheme {
                LocationSearchScreen(
                    onBack = { left = true },
                    onPicked = { picked = it },
                    vm = vm,
                    locationAccess = { access },
                    map = { s, modifier, onPlace, onSettled ->
                        scene = s
                        tapPlace = onPlace
                        settle = onSettled
                        Box(modifier)
                    },
                )
            }
        }
        return vm
    }

    private val fromAbuja = arrayOf("from" to "Abuja", "fromLat" to "9.06", "fromLng" to "7.49")

    private fun waitForText(text: String) = compose.waitUntil(3_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun start_showsBothEndsAndADot_withNothingAboutDatesSeatsOrVehicles() {
        open(*fromAbuja)
        compose.onNodeWithText("Abuja").assertExists()
        compose.onNodeWithText("Where to?").assertExists()
        assertEquals(here, scene?.overlay?.me)
        assertNull(scene?.driver)
        assertEquals(false, scene?.look?.vehicle)
        listOf("Date", "Seats", "Seats to offer").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
    }

    @Test
    fun typing_numbersTheMatchesOnTheMapAndInTheList_thenComesBackWithBothEnds() {
        api.onSearchPlaces = { _, _, _ -> PlaceSearchResponse(listOf(lokoja, jabi)) }
        api.onRoute = { _, _, _, _ -> RouteResponse(distanceM = 198_000, durationS = 9_000) }
        open(*fromAbuja)
        compose.onNodeWithTag("end_to").performClick()
        compose.onNodeWithTag("place_input").performTextInput("Lo")
        waitForText("Jabi Park")
        compose.onNodeWithText("1").assertExists()
        compose.onNodeWithText("2").assertExists()
        compose.onNodeWithText("Bus station · Abuja").assertExists()
        assertEquals(listOf(LatLng(7.8, 6.74), LatLng(9.07, 7.42)), scene?.overlay?.places)

        compose.onNodeWithText("Lokoja").performClick()
        waitForText("About 2h 30m by road, 198 km")
        assertEquals(LatLng(9.06, 7.49), scene?.pickup)
        assertEquals(LatLng(7.8, 6.74), scene?.dropoff)
        compose.onNodeWithText("Pick date and seats").performClick()
        compose.waitUntil(3_000) { picked != null }
        assertEquals("Lokoja", picked?.to?.name)
    }

    @Test
    fun tappingANumberOnTheMap_choosesThatPlace_andSearchKeyTakesTheFirst() {
        api.onSearchPlaces = { _, _, _ -> PlaceSearchResponse(listOf(lokoja, jabi)) }
        val vm = open("field" to "FROM")
        compose.onNodeWithTag("place_input").performTextInput("Ja")
        waitForText("Jabi Park")
        compose.runOnIdle { tapPlace(1) }
        compose.waitForIdle()
        assertEquals("Jabi Park", vm.state.value.from?.name)

        compose.onNodeWithTag("place_input").performTextInput("Lo")
        waitForText("Lokoja")
        compose.onNodeWithTag("place_input").performImeAction()
        waitForText("Pick date and seats")
        assertEquals("Lokoja", vm.state.value.to?.name)
    }

    @Test
    fun driver_isAskedForDateAndSeatsToSet_andCanChangeAnEnd() {
        open(*fromAbuja, "drive" to "true").let { vm -> compose.runOnIdle { vm.choose(lokoja) } }
        waitForText("Set date and seats")
        compose.onAllNodesWithText("Change")[0].performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Where from?").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("Set date and seats")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        assertTrue(left)
        assertNull(picked)
    }

    @Test
    fun loading_thenNoMatch_offersTheMap() {
        val answer = CompletableDeferred<PlaceSearchResponse>()
        api.onSearchPlaces = { _, _, _ -> answer.await() }
        open("field" to "FROM")
        compose.onNodeWithTag("place_input").performTextInput("Xyz")
        compose.waitUntil(3_000) { compose.onAllNodesWithTag("place_skeleton").fetchSemanticsNodes().isNotEmpty() }
        answer.complete(PlaceSearchResponse())
        waitForText("No place called \"Xyz\"")
        assertTrue(scene!!.overlay.places.isEmpty())
        compose.onNodeWithText("Choose on the map").performScrollTo().performClick()
        waitForText("Move the map to place the pin.")
    }

    @Test
    fun offline_saysSo_andTriesAgain() {
        var fail = true
        api.onSearchPlaces = { _, _, _ -> if (fail) throw IOException("offline") else PlaceSearchResponse(listOf(lokoja)) }
        open("field" to "FROM")
        compose.onNodeWithTag("place_input").performTextInput("Lok")
        waitForText("No connection. Check your internet and try again.")
        fail = false
        compose.onNodeWithText("Try again").performScrollTo().performClick()
        waitForText("Lokoja")
    }

    @Test
    fun chooseOnTheMap_namesTheSpotUnderThePin() {
        val name = CompletableDeferred<Unit>()
        api.onReversePlace = { lat, _ -> if (lat == 8.4) { name.await(); ReversePlaceResponse(PlaceResult("Abaji")) } else ReversePlaceResponse(jabi) }
        val vm = open("field" to "FROM")
        compose.onNodeWithContentDescription("Choose on the map").performClick()
        waitForText("Jabi Park")
        compose.onNodeWithText("Leaving from").assertExists()
        assertEquals(here, scene?.center)

        compose.runOnIdle { settle(LatLng(8.4, 6.9)) }
        waitForText("Finding this place")
        compose.onNodeWithText("Use this spot").assertIsNotEnabled()
        name.complete(Unit)
        waitForText("Abaji")
        compose.onNodeWithText("Use this spot").assertIsEnabled().performClick()
        compose.waitForIdle()
        assertEquals("Abaji", vm.state.value.from?.name)
    }

    @Test
    fun locationOff_offersToTurnItOn_andFromStillAsks() {
        var asked = false
        open(access = LocationAccess(LocationStatus.NEEDS_PERMISSION) { asked = true })
        compose.onNodeWithText("Where from?").assertExists()
        compose.onNodeWithText("Turn it on to start from where you are.").assertExists()
        compose.onNodeWithText("Turn on").performClick()
        assertTrue(asked)
        compose.onNodeWithTag("end_from").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Turn on").assertExists()
        compose.onNodeWithText("Current location").assertDoesNotExist()
    }

    @Test
    fun theSamePlaceForBothEnds_isRefused() {
        api.onSearchPlaces = { _, _, _ -> PlaceSearchResponse(listOf(PlaceResult("Abuja", kind = "City", lat = 9.06, lng = 7.49))) }
        open(*fromAbuja)
        compose.onNodeWithTag("end_to").performClick()
        compose.onNodeWithTag("place_input").performTextInput("Ab")
        waitForText("City")
        compose.onNodeWithText("City").performClick()
        waitForText("Pick two different places.")
    }
}
