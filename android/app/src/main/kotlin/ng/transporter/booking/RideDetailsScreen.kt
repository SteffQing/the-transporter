package ng.transporter.booking

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.model.walkWords
import ng.transporter.model.PlannedDriverCard
import ng.transporter.model.TripDetail
import ng.transporter.model.formatNaira
import ng.transporter.model.formatStopTime
import ng.transporter.model.formatTripWhen
import ng.transporter.rider.SoftPanel
import ng.transporter.rider.routeText
import ng.transporter.rider.seatLabel
import ng.transporter.ui.AppIcon
import ng.transporter.ui.Art
import ng.transporter.ui.ArtImage
import ng.transporter.ui.Avatar
import ng.transporter.ui.BackButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.SkeletonBlock
import ng.transporter.ui.SoftButton
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TType

/** One ride, before asking for it: where it goes, when, and who drives. */
@Composable
fun RideDetailsScreen(onBack: () -> Unit, onBooked: (String) -> Unit, vm: RideDetailsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.booked.collect(onBooked) }
    val trip = s.trip

    ScreenColumn {
        BackButton(onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            when {
                trip != null -> Ride(s, trip)
                s.loading -> repeat(3) { SkeletonBlock(Modifier.fillMaxWidth().height(TSize.rowMinHeight), RoundedCornerShape(TRadius.tile)) }
                else -> SoftPanel(Art.Quiet, "We couldn't open this ride", s.loadError.orEmpty(), "Try again", vm::load)
            }
        }
        if (trip != null) {
            ErrorText(s.askError)
            val closed = s.closed
            if (closed != null) {
                Text(closed, style = TText.bodyStrong, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                SoftButton("Find another ride", onBack)
            } else {
                Text(
                    if (s.instant) "You're in straight away. Pay by bank transfer to keep ${if (s.seats == 1) "your seat" else "your seats"}."
                    else "You pay only after the driver approves.",
                    style = TText.caption, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                )
                RaisedButton(askLabel(s), vm::ask, loading = s.asking)
            }
        }
    }
}

internal fun askLabel(s: RideDetailsState): String = when {
    s.instant -> "Book ${seatLabel(s.seats)}"
    s.seats == 1 -> "Ask for a seat"
    else -> "Ask for ${s.seats} seats"
}

@Composable
private fun Ride(s: RideDetailsState, trip: TripDetail) {
    ArtImage(
        Art.place(s.alight), Modifier.fillMaxWidth().height(TSize.emptyArtHeight),
    )
    Text(
        routeText(s.board, s.alight), style = TText.heading, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().semantics { heading() },
    )
    Text(
        formatTripWhen(trip.timeAt(s.boardM)), style = TText.body.copy(color = TColor.textMuted), textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
    Driver(trip.driver)
    Column(
        Modifier.fillMaxWidth().background(TColor.surface, RoundedCornerShape(TRadius.tile)).padding(TSpace.md),
        verticalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        val from = trip.origin?.place.orEmpty()
        val to = trip.destination?.place.orEmpty()
        if (s.boardM > 0 && from.isNotBlank()) Stop(from, trip.timeAt(0), "The car leaves from here")
        Stop(s.board, trip.timeAt(s.boardM), "Get in", mine = true, walk = s.walk.toPickupM?.let { walkWords(it, "your start") })
        Stop(s.alight, trip.timeAt(s.alightM), "Get out", mine = true, walk = s.walk.fromDropoffM?.let { walkWords(it, "where you're going") })
        if (s.alightM < trip.totalDistanceM && to.isNotBlank()) Stop(to, trip.timeAt(trip.totalDistanceM), "The car goes on to here")
    }
    if (trip.notes.isNotBlank()) {
        // Where exactly to stand, what to look for: the driver's own words.
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TSpace.xxs)) {
            Text("Note from ${trip.driver.name.substringBefore(' ').ifBlank { "the driver" }}", style = TText.caption)
            Text("\u201C${trip.notes}\u201D", style = TText.body)
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(seatLabel(s.seats), style = TText.bodyStrong)
            Text("${s.seatsLeft} left on this ride", style = TText.caption)
        }
        Text(formatNaira(s.totalKobo), style = TText.price)
    }
}

@Composable
private fun Driver(d: PlannedDriverCard) {
    Row(
        Modifier.fillMaxWidth().background(TColor.skyTint, RoundedCornerShape(TRadius.tile)).padding(TSpace.sm)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        ArtImage(Art.vehicle(d.vehicleType), Modifier.width(TSize.rideArtWidth).height(TSize.rideArtHeight))
        if (d.photo != null) Avatar(d.photo, d.initials, TColor.primary, TColor.onPrimary)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.xxs)) {
                Text(d.name, style = TText.bodyStrong, modifier = Modifier.weight(1f, fill = false))
                if (d.rating != null) AppIcon(AppIcon.Star, tint = TColor.sun, modifier = Modifier.size(TSize.iconSmall))
                Text(d.rating?.let { "%.1f".format(it) } ?: "New driver", style = TText.caption.copy(color = TColor.text))
            }
            Text(listOf(d.vehicle, d.plateNumber).filter { it.isNotBlank() }.joinToString(", "), style = TText.caption)
            val checked = listOfNotNull("ID".takeIf { d.idVerified }, "vehicle".takeIf { d.vehicleChecked })
            if (checked.isNotEmpty()) {
                Text(
                    checked.joinToString(" and ").replaceFirstChar { it.uppercase() } + " checked",
                    style = TText.caption.copy(color = TColor.primaryDeep, fontWeight = TType.bodyStrong.weight),
                )
            }
        }
    }
}

@Composable
private fun Stop(place: String, at: String, note: String, mine: Boolean = false, walk: String? = null) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        Box(Modifier.size(TSpace.sm).background(if (mine) TColor.primary else TColor.border, CircleShape))
        Column(Modifier.weight(1f)) {
            Text(place, style = if (mine) TText.bodyStrong else TText.body)
            Text(if (mine) "Your stop: ${note.lowercase()} here" else note, style = TText.caption)
            if (walk != null) Text(walk, style = TText.caption)
        }
        Text(formatStopTime(at), style = TText.bodyStrong)
    }
}
