package ng.transporter.money

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import ng.transporter.ui.BackButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.TText

@Composable
fun MoneyHistoryScreen(onBack: () -> Unit, onAddBank: () -> Unit) {
    ScreenColumn {
        BackButton(onBack)
        Text("Refunds and payouts", style = TText.heading)
    }
}
