package ng.transporter.papers

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import ng.transporter.ui.BackButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.TText

@Composable
fun LicenceScreen(onBack: () -> Unit) {
    ScreenColumn {
        BackButton(onBack)
        Text("Driver's licence", style = TText.heading)
    }
}
