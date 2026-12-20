package ng.transporter.rider

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.ui.ErrorText
import ng.transporter.ui.PrimaryButton
import ng.transporter.ui.TColor
import ng.transporter.ui.TransporterMap
import ng.transporter.model.PickupPoint
import ng.transporter.model.formatNaira

// Unstyled on purpose: layout and logic only, until the designs arrive.
@Composable
fun HomeScreen(onTripStarted: (String) -> Unit, onDrive: () -> Unit, vm: HomeViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.openTrip.collect(onTripStarted) }

    Column(
        Modifier.fillMaxSize().background(TColor.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        TransporterMap(
            points = s.points,
            selectedIds = setOfNotNull(s.pickup?.id, s.dropoff?.id),
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PointPicker("Pickup", s.points, s.pickup, vm::selectPickup)
            PointPicker("Drop-off", s.points, s.dropoff, vm::selectDropoff)

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Seats")
                (1..4).forEach { n -> FilterChip(selected = s.seats == n, onClick = { vm.setSeats(n) }, label = { Text("$n") }) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = s.payWithWallet, onClick = { vm.setPayWithWallet(true) },
                    label = { Text("Wallet " + (s.balanceKobo?.let(::formatNaira) ?: "")) })
                FilterChip(selected = !s.payWithWallet, onClick = { vm.setPayWithWallet(false) }, label = { Text("Cash") })
            }

            s.quote?.let { q ->
                Text("${formatNaira(q.fareKobo)}  -  about ${q.durationS / 60} min", style = MaterialTheme.typography.titleMedium)
            }
            ErrorText(s.error)
            PrimaryButton("Request ride", vm::requestTrip, loading = s.loading, enabled = s.quote != null)
            TopUpSection(s, vm)
            // Driver onboarding lives in the same app now.
            TextButton(onClick = onDrive) { Text("Drive with us") }
        }
    }
}

@Composable
private fun PointPicker(label: String, points: List<PickupPoint>, selected: PickupPoint?, onPick: (PickupPoint) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(selected?.name ?: "Choose $label")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            points.forEach { p ->
                DropdownMenuItem(text = { Text("${p.name} (${p.area})") }, onClick = { onPick(p); open = false })
            }
        }
    }
}

@Composable
private fun TopUpSection(s: HomeState, vm: HomeViewModel) {
    val va = s.topUpAccount
    if (va == null) {
        if (s.fullName.isBlank()) {
            OutlinedTextField(value = s.fullName, onValueChange = vm::onName, label = { Text("Your full name (for top-ups)") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        TextButton(onClick = vm::showTopUp) { Text("Top up wallet") }
    } else {
        Text("Transfer any amount to:\n${va.accountNumber}  ${va.bankName}\n${va.accountName}\nYour balance updates automatically.")
    }
}
