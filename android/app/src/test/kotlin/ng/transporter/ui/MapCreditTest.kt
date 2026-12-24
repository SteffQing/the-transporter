package ng.transporter.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MapCreditTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun theCredit_isASmallButton_thatShowsTheWordsWhenTapped() {
        compose.setContent { TransporterTheme { MapCredit() } }
        compose.onNodeWithText(MAP_CREDIT).assertDoesNotExist()
        compose.onNodeWithContentDescription("Map credit").performClick()
        compose.onNodeWithText(MAP_CREDIT, useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription(MAP_CREDIT).performClick()
        compose.onNodeWithText(MAP_CREDIT, useUnmergedTree = true).assertDoesNotExist()
    }
}
