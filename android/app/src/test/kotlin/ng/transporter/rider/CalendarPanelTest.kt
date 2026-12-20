package ng.transporter.rider

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import ng.transporter.ui.TransporterTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CalendarPanelTest {
    @get:Rule
    val compose = createComposeRule()

    // 25 December 2026: window is 25 Dec 2026 .. 23 Jan 2027.
    private val today = LocalDate.of(2026, 12, 25)

    private fun render(onSelect: (LocalDate) -> Unit) {
        compose.setContent {
            TransporterTheme {
                CalendarPanel(selected = today, today = today, onSelect = onSelect)
            }
        }
    }

    @Test
    fun firstMonth_disablesDaysBeforeToday_andSelectsToday() {
        var picked: LocalDate? = null
        render { picked = it }
        compose.onNodeWithText("December 2026").assertExists()
        compose.onNodeWithContentDescription("Previous month").assertHasNoClickAction()
        compose.onNodeWithContentDescription("Next month").assertHasClickAction()
        compose.onNodeWithText("24").assertHasNoClickAction()
        compose.onNodeWithText("25").assertHasClickAction().performClick()
        assertEquals(today, picked)
    }

    @Test
    fun nextMonth_showsJanuary_andOnlyAllowsDaysUpTo23() {
        var picked: LocalDate? = null
        render { picked = it }
        compose.onNodeWithContentDescription("Next month").performClick()
        compose.onNodeWithText("January 2027").assertExists()
        compose.onNodeWithContentDescription("Previous month").assertHasClickAction()
        compose.onNodeWithContentDescription("Next month").assertHasNoClickAction()
        compose.onNodeWithText("24").assertHasNoClickAction()
        compose.onNodeWithText("23").assertHasClickAction().performClick()
        assertEquals(LocalDate.of(2027, 1, 23), picked)
    }

    @Test
    fun goingBackToTheFirstMonth_keepsDay23Alone() {
        var picked: LocalDate? = null
        render { picked = it }
        compose.onNodeWithContentDescription("Next month").performClick()
        compose.onNodeWithContentDescription("Previous month").performClick()
        compose.onNodeWithText("December 2026").assertExists()
        // The 31st is the last selectable day of the first month.
        compose.onNodeWithText("31").performClick()
        assertEquals(LocalDate.of(2026, 12, 31), picked)
    }

    @Test
    fun nothingPickedBeforeATap() {
        var picked: LocalDate? = null
        render { picked = it }
        assertNull(picked)
    }
}
