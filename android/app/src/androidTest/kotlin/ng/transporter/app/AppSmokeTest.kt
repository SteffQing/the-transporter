package ng.transporter.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real-device smoke checks. These run only in the "Android emulator smoke"
 * workflow (add the `emulator` label to a PR, or run it by hand).
 */
@RunWith(AndroidJUnit4::class)
class AppSmokeTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun appLaunches_splashThenFirstRunIntro() {
        compose.waitUntil(timeoutMillis = 20_000) {
            compose.onAllNodesWithText("Share the journey").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Share the journey").assertIsDisplayed()
        compose.onNodeWithText("Continue").assertIsDisplayed()
        compose.onNodeWithText("I already have an account").assertIsDisplayed()
    }
}
