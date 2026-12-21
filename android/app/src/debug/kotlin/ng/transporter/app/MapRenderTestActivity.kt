package ng.transporter.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import ng.transporter.model.LatLng
import ng.transporter.ui.TransporterMap
import ng.transporter.ui.TransporterTheme

/**
 * Debug-only host for the map-renderer instrumentation smoke test.
 * This class must live in the target APK, not the separate androidTest APK,
 * so Android launches it in the application process.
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
