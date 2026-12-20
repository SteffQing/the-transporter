package ng.transporter.app

import android.graphics.Bitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs the production Google Maps WebView renderer on an API 30 emulator.
 * It waits for actual map tiles, not merely WebView page or JS initialisation,
 * then saves a screenshot for visual inspection in the workflow artifacts.
 */
@RunWith(AndroidJUnit4::class)
class MapRenderSmokeTest {
    @get:Rule
    val compose = createAndroidComposeRule<MapRenderTestActivity>()

    @Test
    fun googleMapsLoadsTilesAndCapturesEmulatorScreenshot() {
        // Compose waitUntil throws ComposeTimeoutException (not necessarily an
        // AssertionError). Capture diagnostics regardless of the failure type.
        val tilesLoaded = runCatching {
            compose.waitUntil(timeoutMillis = 90_000) {
                compose.onAllNodesWithContentDescription("Google Maps tiles loaded")
                    .fetchSemanticsNodes().isNotEmpty()
            }
        }.isSuccess

        // Capture both success and failure: a blank/error screenshot is useful
        // evidence when diagnosing API-key, billing, referrer, or network issues.
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val screenshot: Bitmap = instrumentation.uiAutomation.takeScreenshot()
        val output = File(
            instrumentation.targetContext.getExternalFilesDir(null),
            "google-maps-emulator.png",
        )
        FileOutputStream(output).use { stream ->
            screenshot.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        screenshot.recycle()
        assertTrue("Emulator screenshot was not written: ${output.absolutePath}", output.exists() && output.length() > 0)
        assertTrue(
            "Google Maps did not load map tiles within 90 seconds. Inspect the screenshot and TransporterMap logcat for API-key, billing, referrer, or network errors.",
            tilesLoaded,
        )
    }
}
