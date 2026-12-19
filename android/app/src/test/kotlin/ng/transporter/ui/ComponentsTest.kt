package ng.transporter.ui

import androidx.compose.material3.Text
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNode
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** The shared UI kit in Theme.kt: every button and display piece. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ComponentsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun primaryButton_clickCallsOnClick() {
        var clicks = 0
        compose.setContent { TransporterTheme { PrimaryButton("Continue", { clicks++ }) } }

        compose.onNodeWithText("Continue").assertIsEnabled().performClick()

        assertEquals(1, clicks)
    }

    @Test
    fun primaryButton_disabled_isNotEnabled() {
        compose.setContent { TransporterTheme { PrimaryButton("Continue", {}, enabled = false) } }

        compose.onNodeWithText("Continue").assertIsNotEnabled()
    }

    @Test
    fun primaryButton_loading_hidesLabelAndShowsProgress() {
        compose.setContent { TransporterTheme { PrimaryButton("Continue", {}, loading = true) } }

        compose.onAllNodesWithText("Continue").assertCountEquals(0)
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).assertExists()
    }

    @Test
    fun secondaryButton_clickCallsOnClick() {
        var clicks = 0
        compose.setContent { TransporterTheme { SecondaryButton("Cancel", { clicks++ }) } }

        compose.onNodeWithText("Cancel").assertIsEnabled().performClick()

        assertEquals(1, clicks)
    }

    @Test
    fun secondaryButton_disabled_isNotEnabled() {
        compose.setContent { TransporterTheme { SecondaryButton("Cancel", {}, enabled = false) } }

        compose.onNodeWithText("Cancel").assertIsNotEnabled()
    }

    @Test
    fun destructiveButton_clickCallsOnClick() {
        var clicks = 0
        compose.setContent { TransporterTheme { DestructiveButton("Cancel trip", { clicks++ }) } }

        compose.onNodeWithText("Cancel trip").performClick()

        assertEquals(1, clicks)
    }

    @Test
    fun badge_showsItsText_forEveryTone() {
        compose.setContent {
            TransporterTheme {
                androidx.compose.foundation.layout.Column {
                    Badge("Primary", Tone.Primary)
                    Badge("Success", Tone.Success)
                    Badge("Danger", Tone.Danger)
                    Badge("Neutral", Tone.Neutral)
                }
            }
        }

        compose.onNodeWithText("Primary").assertExists()
        compose.onNodeWithText("Success").assertExists()
        compose.onNodeWithText("Danger").assertExists()
        compose.onNodeWithText("Neutral").assertExists()
    }

    @Test
    fun errorText_showsTheMessageWhenPresent() {
        compose.setContent { TransporterTheme { ErrorText("Something broke") } }

        compose.onNodeWithText("Something broke").assertExists()
    }

    @Test
    fun errorText_rendersNothingWhenNull() {
        compose.setContent { TransporterTheme { ErrorText(null) } }

        compose.onAllNodesWithText("Something broke").assertCountEquals(0)
    }

    @Test
    fun spreadRow_showsLabelAndValue() {
        compose.setContent { TransporterTheme { SpreadRow("Total", "₦850") } }

        compose.onNodeWithText("Total").assertExists()
        compose.onNodeWithText("₦850").assertExists()
    }

    @Test
    fun card_showsItsContent() {
        compose.setContent { TransporterTheme { Card { Text("Inside the card") } } }

        compose.onNodeWithText("Inside the card").assertExists()
    }

    @Test
    fun screenColumn_showsItsContent() {
        compose.setContent { TransporterTheme { ScreenColumn { Text("Screen body") } } }

        compose.onNodeWithText("Screen body").assertExists()
    }
}
