package ng.transporter.driver

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.ui.ErrorText
import ng.transporter.ui.PrimaryButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.model.TripOffer
import ng.transporter.model.formatNaira

@Composable
fun DriverHomeScreen(onTripAccepted: (String) -> Unit, onRide: () -> Unit, vm: DriverHomeViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(Unit) { vm.openTrip.collect(onTripAccepted) }

    val permissions = buildList {
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()
    val askPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted[Manifest.permission.ACCESS_FINE_LOCATION] == true) vm.goOnline()
    }

    ScreenColumn {
        Text(if (s.online) "You're online" else "You're offline", style = MaterialTheme.typography.headlineMedium)
        Text(if (s.online) "Waiting for trip requests near you." else "Go online to start receiving trips.")

        if (s.online) {
            OutlinedButton(onClick = vm::goOffline, enabled = !s.loading, modifier = Modifier.fillMaxWidth()) { Text("Go offline") }
        } else {
            PrimaryButton("Go online", { askPermissions.launch(permissions) }, loading = s.loading)
        }
        ErrorText(s.error)

        s.offer?.let { OfferCard(it, s.secondsLeft, s.loading, vm::accept, vm::decline) }

        // Battery savers on many Android phones kill location in the background.
        TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }) {
            Text("Not getting trips with the screen off? Turn off battery optimisation")
        }
        // A driver account can still book a seat as a passenger.
        TextButton(onClick = onRide) { Text("Switch to riding") }
    }
}

@Composable
private fun OfferCard(offer: TripOffer, secondsLeft: Int, loading: Boolean, onAccept: () -> Unit, onDecline: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("New trip  -  ${secondsLeft}s", style = MaterialTheme.typography.titleLarge)
            Text("Pickup: ${offer.pickupName} (${offer.distanceToPickupM / 100 / 10.0} km away)")
            Text("Drop-off: ${offer.dropoffName}")
            Text("${offer.trip.seats} seat(s)  -  ${formatNaira(offer.trip.fareKobo)}  -  ${offer.trip.paymentMethod}")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDecline, enabled = !loading, modifier = Modifier.weight(1f)) { Text("Decline") }
                PrimaryButton("Accept", onAccept, modifier = Modifier.weight(1f), loading = loading)
            }
        }
    }
}
