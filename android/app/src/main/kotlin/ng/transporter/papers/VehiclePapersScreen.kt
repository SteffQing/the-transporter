package ng.transporter.papers

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import ng.transporter.ui.BackButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.TText

@Composable
fun VehiclePapersScreen(onBack: () -> Unit) {
    ScreenColumn {
        BackButton(onBack)
        Text("Vehicle papers", style = TText.heading)
    }
}
