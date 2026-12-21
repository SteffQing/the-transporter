package ng.transporter.rider

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import ng.transporter.model.LatLng
import ng.transporter.model.NearbyTrip
import ng.transporter.model.TripPlace
import ng.transporter.ui.TransporterTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NearbySectionTest {
    @get:Rule
    val compose = createComposeRule()

    private var resolved = 0
    private var retried = 0
    private var further = 0
    private var chosen: NearbyTrip? = null

    private fun render(nearby: NearbyState = NearbyState(), status: LocationStatus = LocationStatus.READY) {
        val access = LocationAccess(status, LatLng(7.8, 6.7).takeIf { status == LocationStatus.READY }) { resolved++ }
        compose.setContent {
            TransporterTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    NearbySection(nearby, access, { retried++ }, { further++ }, { chosen = it })
                }
            }
        }
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()

    @Test
    fun permissionNotGiven_offersToTurnLocationOn() {
        render(status = LocationStatus.NEEDS_PERMISSION)
        compose.onNodeWithText("Who's driving past you?").assertExists()
        tap("Turn on location")
        assertEquals(1, resolved)
    }

    @Test
    fun permissionBlocked_leadsToSettings() {
        render(status = LocationStatus.BLOCKED)
        tap("Open settings")
        assertEquals(1, resolved)
    }

    @Test
    fun phoneLocationOff_saysSo() {
        render(status = LocationStatus.DEVICE_OFF)
        compose.onNodeWithText("Location is switched off on your phone.", substring = true).assertExists()
        tap("Turn on location")
        assertEquals(1, resolved)
    }

    @Test
    fun positionNotFound_offersAnotherTry() {
        render(status = LocationStatus.NOT_FOUND)
        compose.onNodeWithText("We can't find you yet").assertExists()
        tap("Try again")
        assertEquals(1, resolved)
    }

    @Test
    fun loading_showsSkeletons() {
        render(NearbyState(NearbyStatus.LOADING))
        compose.onAllNodesWithTag("nearby_skeleton").assertCountEquals(2)
    }

    @Test
    fun found_showsTheRouteDistancePriceAndSeats_andTappingChoosesIt() {
        val trip = NearbyTrip(
            tripId = "n1", from = TripPlace(city = "Abuja"), to = TripPlace(city = "Lokoja"),
            departureAt = "2026-12-24T07:30:00+01:00", distanceFromUserM = 3200, seatsLeft = 3, contributionKobo = 750000,
        )
        render(NearbyState(NearbyStatus.FOUND, trips = listOf(trip)))
        compose.onNodeWithText("Passes 3.2 km from you").assertExists()
        compose.onNodeWithText("₦7,500").assertExists()
        compose.onNodeWithText("3 left").assertExists()
        tap("Abuja to Lokoja")
        assertEquals(trip, chosen)
    }

    @Test
    fun nothingNearby_offersABiggerArea_untilTheWidest() {
        render(NearbyState(NearbyStatus.NONE, radiusKm = 25))
        compose.onNodeWithText("Quiet around here").assertExists()
        tap("Look further away")
        assertEquals(1, further)
    }

    @Test
    fun nothingInTheWidestArea_hasNoButton() {
        render(NearbyState(NearbyStatus.NONE, radiusKm = 100))
        compose.onNodeWithText("Quiet around here").assertExists()
        compose.onNodeWithText("Look further away").assertDoesNotExist()
    }

    @Test
    fun error_showsTheMessage_andRetries() {
        render(NearbyState(NearbyStatus.ERROR, error = "No connection. Check your internet and try again."))
        compose.onNodeWithText("No connection. Check your internet and try again.").assertExists()
        tap("Try again")
        assertEquals(1, retried)
    }
}
