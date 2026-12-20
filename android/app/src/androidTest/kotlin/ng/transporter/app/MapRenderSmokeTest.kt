package ng.transporter.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import ng.transporter.model.LatLng
import ng.transporter.ui.TransporterMap
import ng.transporter.ui.TransporterTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A dedicated host prevents the test from calling setContent a second time on
 * MainActivity, which owns the real app navigation content.
 */
class MapRenderTestActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            TransporterTheme {
                TransporterMap(
                    points = emptyList(),
                    center = LatLng(7.8023, 6.7429),
                )
            }
        }
    }
}

/**
 * Runs on the labelled GitHub emulator workflow. It launches a dedicated
 * Activity containing the real MapLibre native view and waits for the remote
 * OpenFreeMap style callback. It deliberately does not replace app content.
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
