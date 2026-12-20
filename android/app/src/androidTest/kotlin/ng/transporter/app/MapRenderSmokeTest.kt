package ng.transporter.app

import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.waitUntil
import androidx.test.ext.junit.runners.AndroidJUnit4
import ng.transporter.model.LatLng
import ng.transporter.ui.TransporterMap
import ng.transporter.ui.TransporterTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs on the labelled GitHub emulator workflow. This mounts the real MapLibre
 * native view, fetches the OpenFreeMap style and waits for its style callback.
 * A blank/failed map therefore fails the PR check instead of passing on app launch.
 */
@RunWith(AndroidJUnit4::class)
class MapRenderSmokeTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun mapLibreLoadsItsStyleOnTheEmulator() {
        compose.setContent {
            TransporterTheme {
                TransporterMap(
                    points = emptyList(),
                    center = LatLng(7.8023, 6.7429),
                )
            }
        }

        compose.waitUntil(timeoutMillis = 45_000) {
            compose.onAllNodesWithContentDescription("Map loaded").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Map loaded").assertExists()
    }
}
