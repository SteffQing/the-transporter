package ng.transporter.booking

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import ng.transporter.model.LatLng
import ng.transporter.model.LiveFix
import ng.transporter.model.PlannedStop
import ng.transporter.ui.MapScene
import ng.transporter.ui.TransporterTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** A paid booking while the car is on the road: where the driver is, and how sure that is. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BookingScreenLiveTest {
    @get:Rule val compose = createComposeRule()
    private var scene: MapScene? = null
    private val here = LatLng(9.0, 7.4)
    private val nowMs = NOW.toEpochMilli()

    private fun show(fix: LiveFix?, connected: Boolean = true, trip: String = "in_progress") {
        val b = booking("confirmed", trip = trip).let { it.copy(board = it.board.copy(lat = 9.07, lng = 7.42)) }
        val s = BookingState(loading = false, booking = b, driverFix = fix, connected = connected)
        compose.setContent {
            TransporterTheme { BookingContent(s, NOW, BookingActions(), map = { sc, modifier -> scene = sc; Box(modifier) }) }
        }
    }

    private fun hasPart(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun aFreshPosition_isALivePin_withItsAge() {
        show(LiveFix(here, nowMs - 20_000))
        compose.onNodeWithText("Where Adebayo is").assertExists()
        compose.onNodeWithText("Updated 20 s ago").assertExists()
        compose.onNodeWithContentDescription("Live location").assertExists()
        assertEquals(here, scene?.driver)
        assertEquals("the meeting point is on the map too", LatLng(9.07, 7.42), scene?.pickup)
        assertFalse(scene!!.look.driverDimmed)
    }

    @Test
    fun overAMinuteOld_isFaint_andSaysSinceWhen() {
        show(LiveFix(here, nowMs - 90_000))
        assertTrue(hasPart("Location hasn't updated since"))
        compose.onNodeWithContentDescription("Old location").assertExists()
        assertTrue(compose.onAllNodesWithContentDescription("Live location").fetchSemanticsNodes().isEmpty())
        assertTrue(scene!!.look.driverDimmed)
    }

    @Test
    fun overFiveMinutesOld_isLost() {
        show(LiveFix(here, nowMs - 6 * 60_000L))
        assertTrue(hasPart("Location lost. Last seen at"))
        assertTrue(scene!!.look.driverDimmed)
    }

    @Test
    fun noPosition_noPin_andSaysSo() {
        show(null)
        compose.onNodeWithText("No location yet").assertExists()
        compose.onNodeWithText("We can't see Adebayo's car yet. It shows here once their phone sends it.").assertExists()
        assertNull(scene?.driver)
        assertEquals("the map sits on the meeting point instead", LatLng(9.07, 7.42), scene?.center)
        assertTrue(compose.onAllNodesWithContentDescription("Live location").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithContentDescription("Old location").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aDroppedConnection_neverShowsAFreshPointAsLive() {
        show(LiveFix(here, nowMs - 5_000), connected = false)
        assertTrue(hasPart("Reconnecting. Location hasn't updated since"))
        compose.onNodeWithContentDescription("Old location").assertExists()
        assertTrue(scene!!.look.driverDimmed)
    }

    @Test
    fun beforeTheCarLeaves_thereIsNoMap() {
        show(null, trip = "published")
        assertTrue(compose.onAllNodesWithText("Where Adebayo is").fetchSemanticsNodes().isEmpty())
        assertNull(scene)
    }

    @Test
    fun aStopWithoutCoordinates_isLeftOffTheMap() {
        val s = BookingState(loading = false, booking = booking("confirmed", trip = "in_progress").copy(board = PlannedStop(name = "Jabi Park")), driverFix = null)
        compose.setContent { TransporterTheme { BookingContent(s, NOW, BookingActions(), map = { sc, modifier -> scene = sc; Box(modifier) }) } }
        compose.waitForIdle()
        assertNull(scene?.pickup)
        assertNull(scene?.center)
    }
}
