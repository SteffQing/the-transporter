package ng.transporter.driver

import android.content.Intent
import android.net.Uri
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
import androidx.compose.ui.platform.LocalContext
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
fun DriverTripScreen(onDone: () -> Unit, vm: DriverTripViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val trip = s.trip

    Column(
        Modifier.fillMaxSize().background(TColor.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        TransporterMap(points = listOfNotNull(s.pickup, s.dropoff), modifier = Modifier.weight(1f).fillMaxWidth())
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (trip == null) {
                Text("Loading trip...")
                ErrorText(s.error)
                return@Column
            }
            val heading = if (trip.status == TripStatus.IN_PROGRESS) s.dropoff else s.pickup
            Text(
                when (trip.status) {
                    TripStatus.MATCHED -> "Head to ${s.pickup?.name}"
                    TripStatus.DRIVER_ARRIVED -> "Waiting for your rider"
                    TripStatus.IN_PROGRESS -> "Drop off at ${s.dropoff?.name}"
                    TripStatus.COMPLETED -> "Trip complete"
                    else -> "Trip cancelled"
                },
                style = MaterialTheme.typography.titleLarge,
            )
            Text("${trip.seats} seat(s)  -  ${formatNaira(trip.fareKobo)}  -  " +
                if (trip.paymentMethod == "cash") "collect cash" else "paid by wallet")
            trip.cancelReason?.let { Text("Reason: $it") }
            ErrorText(s.error)

            // Turn-by-turn is handed to whatever maps app the driver has, so we pay nothing for routing.
            if (heading != null && trip.status.isOpen) {
                TextButton(onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${heading.lat},${heading.lng}(${Uri.encode(heading.name)})")))
                }) { Text("Navigate") }
            }

            when (trip.status) {
                TripStatus.MATCHED -> PrimaryButton("I've arrived", vm::next, loading = s.loading)
                TripStatus.DRIVER_ARRIVED -> PrimaryButton("Start trip", vm::next, loading = s.loading)
                TripStatus.IN_PROGRESS -> PrimaryButton("Complete trip", vm::next, loading = s.loading)
                else -> PrimaryButton("Back to home", onDone)
            }
            if (trip.status == TripStatus.MATCHED || trip.status == TripStatus.DRIVER_ARRIVED) {
                TextButton(onClick = { vm.cancel(if (trip.status == TripStatus.DRIVER_ARRIVED) "rider no-show" else "") }) {
                    Text(if (trip.status == TripStatus.DRIVER_ARRIVED) "Rider didn't show up" else "Cancel trip")
                }
            }
        }
    }
}
