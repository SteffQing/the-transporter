package ng.transporter.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ListGroupTest {
    @get:Rule val compose = createComposeRule()

    private fun stateOf(title: String): String? =
        compose.onNodeWithText(title).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)

    @Test
    fun aRowWithAnAction_isOneTarget_andCallsIt() {
        var clicks = 0
        compose.setContent {
            TransporterTheme { ListGroup { GroupRow(AppIcon.Settings, "Settings", line = "All of it", onClick = { clicks++ }) } }
        }
        compose.onNodeWithText("All of it").assertExists()
        compose.onNodeWithText("Settings").assertHasClickAction().performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun aRowWithoutAnAction_isOnlyInformation() {
        compose.setContent {
            TransporterTheme { ListGroup { GroupRow(AppIcon.Clock, "Waiting for approval") } }
        }
        val node = compose.onNodeWithText("Waiting for approval").fetchSemanticsNode()
        assertEquals(false, node.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick))
    }

    @Test
    fun anExpandableRow_showsItsAnswerOnlyWhenOpen() {
        compose.setContent {
            TransporterTheme { ListGroup { FaqRow("How do I cancel?", "Open the booking from Trips.") } }
        }
        compose.onNodeWithText("Open the booking from Trips.").assertDoesNotExist()
        assertEquals("Collapsed", stateOf("How do I cancel?"))
        compose.onNodeWithText("How do I cancel?").performClick()
        compose.onNodeWithText("Open the booking from Trips.").assertExists()
        assertEquals("Expanded", stateOf("How do I cancel?"))
        compose.onNodeWithText("How do I cancel?").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Open the booking from Trips.").assertDoesNotExist()
    }

    @Test
    fun withReducedMotion_theAnswerStillOpens() {
        compose.setContent {
            TransporterTheme {
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    ListGroup { ExpandableRow("A tip") { Text("Do this.") } }
                }
            }
        }
        compose.onNodeWithText("A tip").performClick()
        compose.onNodeWithText("Do this.").assertExists()
    }

    @Test
    fun groupTitle_isAHeading() {
        compose.setContent { TransporterTheme { GroupTitle("Help lines") } }
        val node = compose.onNodeWithText("Help lines").fetchSemanticsNode()
        assertEquals(true, node.config.contains(SemanticsProperties.Heading))
    }
}
