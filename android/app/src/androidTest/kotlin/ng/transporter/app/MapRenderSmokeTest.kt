package ng.transporter.app

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Launches a debug-only Activity containing the real MapLibre native view
 * and waits for the remote OpenFreeMap style callback.
 */
@RunWith(AndroidJUnit4::class)
class MapRenderSmokeTest {
    @get:Rule
    val compose = createAndroidComposeRule<MapRenderTestActivity>()

    @Test
    fun mapLibreLoadsItsStyleOnTheEmulator() {
        compose.waitUntil(timeoutMillis = 60_000) {
            compose.onAllNodesWithContentDescription("Map loaded")
                .fetchSemanticsNodes().isNotEmpty()
        }

        assertTrue(
            "MapLibre did not report a loaded OpenFreeMap style within 60 seconds",
            compose.onAllNodesWithContentDescription("Map loaded")
                .fetchSemanticsNodes().isNotEmpty(),
        )
    }
}
