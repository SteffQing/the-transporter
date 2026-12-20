package ng.transporter.rider

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.ui.ErrorText
import ng.transporter.ui.PrimaryButton
import ng.transporter.ui.TColor
import ng.transporter.ui.TransporterMap
import ng.transporter.model.TripStatus
import ng.transporter.model.formatNaira

@Composable
fun TripScreen(tripId: String, onDone: () -> Unit, vm: TripViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val trip = s.trip

    Column(
        Modifier.fillMaxSize().background(TColor.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        TransporterMap(
            points = listOfNotNull(s.pickup, s.dropoff),
            driver = s.driverLocation,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (trip == null) {
                Text("Loading trip...")
                ErrorText(s.error)
                return@Column
            }
            Text(statusLine(trip.status), style = MaterialTheme.typography.titleLarge)
            Text("${s.pickup?.name} to ${s.dropoff?.name}")
            Text("${formatNaira(trip.fareKobo)} - ${if (trip.paymentMethod == "wallet") "paid from wallet" else "pay driver in cash"}")
            trip.driver?.let { d ->
                Text("${d.fullName} - ${d.vehicleColor} ${d.vehicleMake} ${d.vehicleModel}")
                Text("Plate: ${d.plateNumber}", style = MaterialTheme.typography.titleMedium)
            }
            trip.cancelReason?.let { Text("Cancelled: $it") }
            ErrorText(s.error)

            if (trip.status.isOpen && trip.status != TripStatus.IN_PROGRESS) {
                TextButton(onClick = vm::cancel) { Text("Cancel trip") }
            }
            if (!trip.status.isOpen) PrimaryButton("Done", onDone)
        }
    }
}

private fun statusLine(s: TripStatus) = when (s) {
    TripStatus.REQUESTED -> "Finding you a driver..."
    TripStatus.MATCHED -> "Driver is on the way"
    TripStatus.DRIVER_ARRIVED -> "Your driver is at the pickup point"
    TripStatus.IN_PROGRESS -> "On the way"
    TripStatus.COMPLETED -> "You've arrived"
    TripStatus.CANCELLED -> "Trip cancelled"
}
