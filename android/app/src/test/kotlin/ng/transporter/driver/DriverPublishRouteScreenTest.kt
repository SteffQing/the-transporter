package ng.transporter.driver

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CompletableDeferred
import ng.transporter.model.DriverPublishedTrip
import ng.transporter.model.RouteAlternativesResponse
import ng.transporter.model.RoutePoint
import ng.transporter.model.RouteResponse
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.apiError
import ng.transporter.testing.testDriverMe
import ng.transporter.ui.TransporterTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DriverPublishRouteScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val changed = "The map service changed. Pick your route again."
    private val line = listOf(RoutePoint(9.07, 7.42), RoutePoint(7.8, 6.74))

    private fun road(provider: String) = RouteAlternativesResponse(
        listOf(
            RouteResponse(id = "$provider-1", provider = provider, distanceM = 120_000, durationS = 6_000, geometry = line),
            RouteResponse(id = "$provider-2", provider = provider, distanceM = 140_000, durationS = 7_200, geometry = line),
        ),
    )

    private val api = FakeTransporterApi().apply {
        onRouteAlternatives = { _, _, _, _ -> road("google") }
    }
    private var scene: PublishMapScene? = null
    private var back = 0
    private var published = 0
    private lateinit var vm: DriverPublishViewModel

    private fun render() {
        vm = DriverPublishViewModel(
            SavedStateHandle(
                mapOf(
                    "from" to "Jabi Park", "fromLat" to "9.07", "fromLng" to "7.42",
                    "to" to "Lokoja", "toLat" to "7.8", "toLng" to "6.74",
                ),
            ),
            api,
        )
        compose.setContent {
            TransporterTheme {
                DriverPublishRouteScreen(
                    onBack = { back++ },
                    onPublished = { published++ },
                    vm = vm,
                    map = { s, modifier -> scene = s; Box(modifier) },
                )
            }
        }
    }

    private fun waitForText(text: String) = compose.waitUntil(timeoutMillis = 4_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()

    @Test
    fun loading_saysSo_thenListsTheRoutes_andTheMapShowsThem() {
        val gate = CompletableDeferred<RouteAlternativesResponse>()
        api.onRouteAlternatives = { _, _, _, _ -> gate.await() }
        render()
        waitForText("Finding driving routes…")
        compose.onNodeWithText("What is your route?").assertExists()
        compose.onNodeWithText("Jabi Park → Lokoja").assertExists()

        gate.complete(road("google"))
        waitForText("1h 40m · Route 1")
        compose.onNodeWithText("120 km").assertExists()
        compose.onNodeWithText("2h · Route 2").assertExists()
        assertEquals(2, scene?.alternatives?.size)
        assertEquals(0, scene?.selectedIndex)
        assertNotNull(scene?.origin)
        assertNotNull(scene?.destination)
    }

    @Test
    fun noRoute_saysSo() {
        api.onRouteAlternatives = { _, _, _, _ -> RouteAlternativesResponse() }
        render()
        waitForText("We couldn't find a driving route. Try choosing the places again.")
        assertNull(scene?.origin)
    }

    @Test
    fun tappingARoute_choosesIt_andMovesTheMapSelection() {
        render()
        waitForText("2h · Route 2")
        tap("2h · Route 2")
        compose.waitUntil(timeoutMillis = 4_000) { scene?.selectedIndex == 1 }
    }

    @Test
    fun backButton_leaves() {
        render()
        waitForText("1h 40m · Route 1")
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, back)
    }

    @Test
    fun withoutAnApprovedVehicle_itIsAPreview() {
        api.onDriverMe = { testDriverMe().let { it.copy(driver = it.driver.copy(seats = 0)) } }
        render()
        waitForText("1h 40m · Route 1")
        compose.onNodeWithText("Preview mode", substring = true).assertExists()
    }

    @Test
    fun publishing_finishes_withAMessageAndAWayHome() {
        api.onPublishTrip = { DriverPublishedTrip(id = "t9") }
        render()
        waitForText("1h 40m · Route 1")
        vm.updateContribution("5000")
        tap("Publish journey")
        waitForText("Journey published successfully.")
        tap("Back to driver home")
        assertEquals(1, published)
    }

    @Test
    fun routeProviderChanged_showsTheMessage_andLoadsTheRoutesToPickAgain() {
        var loads = 0
        api.onRouteAlternatives = { _, _, _, _ -> loads++; road(if (loads == 1) "google" else "ors") }
        api.onPublishTrip = { throw apiError(409, changed, "route_provider_changed") }
        render()
        waitForText("1h 40m · Route 1")
        vm.updateContribution("5000")
        tap("Publish journey")

        waitForText(changed)
        compose.waitUntil(timeoutMillis = 4_000) { loads == 2 && !vm.state.value.loadingRoutes }
        compose.onNodeWithText(changed).assertExists()
        compose.onNodeWithText("1h 40m · Route 1").assertExists()
        assertEquals("ors-1", vm.state.value.selectedRoute?.id)
        assertEquals(0, scene?.selectedIndex)
        // Nothing was published and the button is ready for the new pick.
        assertNull(vm.state.value.publishedTrip)
        compose.onNodeWithText("Publish journey").assertExists()
    }

    @Test
    fun otherRefusal_showsTheServersWords() {
        api.onPublishTrip = { throw apiError(400, "Pick a later time.", "departure_in_past") }
        render()
        waitForText("1h 40m · Route 1")
        vm.updateContribution("5000")
        tap("Publish journey")
        waitForText("Pick a later time.")
    }

    @Test
    fun theDayAndSeats_areShownButNotEditable_andTheTimeOpensAClock() {
        render()
        waitForText("1h 40m · Route 1")
        compose.onNodeWithText("Leaving").performScrollTo().assertExists()
        compose.onNodeWithText(dayLabel(vm.state.value.date)).assertExists()
        compose.onNodeWithText("Seats").assertExists()
        compose.onNodeWithText("Departure date").assertDoesNotExist()
        compose.onNodeWithText("8:00 AM").performScrollTo().assertExists()
        // No hint while the time is fine: only a problem is shown.
        compose.onNodeWithText("Night trips", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Trips leave between 6 AM and 6 PM.").assertDoesNotExist()

        tap("8:00 AM")
        waitForText("Set time")
        // Typing the time is there when the clock is awkward.
        compose.onNodeWithText("Type the time").performClick()
        waitForText("Use the clock")
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Set time").assertDoesNotExist()
    }

    @Test
    fun aTimeOutsideTheHours_isFlagged_andPublishIsOff() {
        render()
        waitForText("1h 40m · Route 1")
        compose.runOnIdle { vm.updateContribution("5000"); vm.setTime(19, 30) }
        waitForText("Trips leave between 6 AM and 6 PM.")
        compose.onNodeWithText("7:30 PM").performScrollTo().assertExists()
        compose.onNodeWithText("Publish journey").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { vm.setTime(7, 15) }
        compose.onNodeWithText("Publish journey").performScrollTo().assertIsEnabled()
    }

    @Test
    fun passengerRequests_areTwoChoices_eachSayingWhatItMeans() {
        render()
        waitForText("1h 40m · Route 1")
        tap("Auto-approve")
        assertEquals("auto", vm.state.value.approval)
        tap("Approve each request")
        assertEquals("manual", vm.state.value.approval)
        compose.onNodeWithText("You see who asked, then accept or decline.").performScrollTo().assertExists()
        compose.onNodeWithText("Anyone who books gets a seat straight away.").assertExists()
    }

    @Test
    fun theWordsForTheDayAndTime() {
        assertEquals("Monday 4 January", dayLabel("2027-01-04"))
        assertEquals("8:00 AM", timeLabel("08:00"))
        assertEquals("6:00 PM", timeLabel("18:00"))
    }
}
