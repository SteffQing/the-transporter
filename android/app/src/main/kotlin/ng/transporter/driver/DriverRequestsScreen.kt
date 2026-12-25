package ng.transporter.driver

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.booking.Stars
import ng.transporter.model.DriverBookingRequest
import ng.transporter.model.formatNaira
import ng.transporter.model.formatRideWhen
import ng.transporter.ui.BackButton
import ng.transporter.ui.Badge
import ng.transporter.ui.ErrorText
import ng.transporter.ui.PrimaryButton
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.Tone

@Composable
fun DriverRequestsScreen(
    onBack: () -> Unit,
    vm: DriverRequestsViewModel = hiltViewModel(),
) {
    val s by vm.state.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxSize().background(TColor.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = TSpace.screen),
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = TSpace.md), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onClick = onBack)
            Text("Passenger requests", style = TText.heading)
        }
        ErrorText(s.error)
        when {
            s.loading && s.bookings.isEmpty() -> CircularProgressIndicator()
            s.bookings.isEmpty() -> Text("No passenger requests yet.", style = TText.body.copy(color = TColor.textMuted))
            else -> Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(TSpace.sm),
            ) {
                s.bookings.forEach { booking ->
                    BookingRequestCard(
                        booking = booking,
                        busy = s.busyId == booking.id,
                        onApprove = { vm.approve(booking.id) },
                        onDecline = { vm.decline(booking.id) },
                        onRate = { stars -> vm.rate(booking.id, stars) },
                    )
                }
            }
        }
    }
}

@Composable
private fun BookingRequestCard(
    booking: DriverBookingRequest,
    busy: Boolean,
    onApprove: () -> Unit,
    onDecline: () -> Unit,
    onRate: (Int) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth()
            .background(TColor.surface, androidx.compose.foundation.shape.RoundedCornerShape(TRadius.card))
            .padding(TSpace.md),
        verticalArrangement = Arrangement.spacedBy(TSpace.xs),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(booking.passengerName.ifBlank { "Passenger" }, style = TText.bodyStrong, modifier = Modifier.weight(1f))
            Badge(requestLabel(booking.status), when (booking.status) {
                "confirmed", "approved" -> Tone.Success
                "pending" -> Tone.Primary
                else -> Tone.Neutral
            })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(TSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            Text("${booking.seats} seat(s) · ${formatNaira(booking.amountKobo)}", style = TText.body)
            if (booking.passengerVerified) Badge("ID checked", Tone.Success)
        }
        Text("${booking.board.name} → ${booking.alight.name}", style = TText.bodyStrong)
        Text(
            "Pickup ${formatRideWhen(booking.board.at)} · Drop-off ${formatRideWhen(booking.alight.at)}",
            style = TText.caption.copy(color = TColor.textMuted),
        )
        booking.passengerRating?.let { Text("Passenger rating · %.1f".format(it), style = TText.caption) }
        if (booking.status == "pending") {
            Row(horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                PrimaryButton("Approve", onApprove, modifier = Modifier.weight(1f), loading = busy)
                TextButton(onClick = onDecline, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Text("Decline", color = TColor.danger)
                }
            }
        }
        if (booking.status == "completed") {
            val given = booking.myRating
            Text(if (given == null) "How was ${booking.firstName}?" else "You rated ${booking.firstName}", style = TText.bodyStrong)
            Stars(given ?: 0, if (given == null && !busy) onRate else null)
        }
    }
}

/** A passenger's request in the driver's words, not the server's. */
internal fun requestLabel(status: String): String = when (status) {
    "pending" -> "Wants a seat"
    "approved" -> "Accepted, not paid yet"
    "confirmed" -> "Paid"
    "declined" -> "You said no"
    "cancelled" -> "Cancelled"
    "released" -> "Didn't pay in time"
    "expired" -> "You didn't answer"
    "completed" -> "Trip done"
    "no_show" -> "Didn't show up"
    else -> status.replace('_', ' ').replaceFirstChar { it.uppercase() }
}
