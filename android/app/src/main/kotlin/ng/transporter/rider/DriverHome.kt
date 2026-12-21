package ng.transporter.rider

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.delay
import ng.transporter.model.DriverBookingRequest
import ng.transporter.onboarding.Routes
import ng.transporter.ui.AppIcon
import ng.transporter.ui.Art
import ng.transporter.ui.ArtImage
import ng.transporter.ui.SkeletonBlock
import ng.transporter.ui.TArt
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TTouch
import java.time.Instant

/**
 * The driver's half of Home: the same form to publish a ride, with the next
 * trip stuck over it as a note, then the riders waiting for an answer.
 */
@Composable
fun DriverHome(
    s: DashboardState,
    vm: DashboardViewModel,
    access: LocationAccess,
    onPickLocation: (LocationField, Boolean) -> Unit,
    onPublish: (TripSearch) -> Unit,
    onManage: (String) -> Unit,
    onOpenRoad: (String) -> Unit,
    onDrive: () -> Unit,
    onOpenRoute: (String) -> Unit,
) {
    val trip = s.upcomingTrip
    var stuck by rememberSaveable(trip?.id) { mutableStateOf(true) }
    // Where the note was when it was moved, so it can fly from there to its new place.
    var movedFrom by remember(trip?.id) { mutableStateOf<Offset?>(null) }
    val now by produceState(Instant.now()) {
        while (true) {
            delay(CLOCK_TICK_MS)
            value = Instant.now()
        }
    }
    val note: @Composable () -> Unit = {
        if (trip != null) {
            UpcomingNote(
                trip = trip,
                riders = s.requests.riders,
                now = now,
                stuck = stuck,
                movedFrom = movedFrom,
                starting = s.startingId == trip.id,
                error = s.startError,
                onMove = { from -> movedFrom = from; stuck = !stuck },
                onManage = { onManage(trip.id) },
                onStart = {
                    when {
                        access.isOff -> access.resolve()
                        else -> vm.startTrip(trip.id)
                    }
                },
                onContinue = { onOpenRoad(trip.id) },
            )
        }
    }

    if (s.isDriver && access.isOff) LocationOffCard(access)
    RideForm(
        s = s,
        toPlaceholder = "Where are you driving?",
        seatsTitle = "How many seats are free?",
        seatsLabel = "Seats to offer",
        seats = s.offer,
        maxSeats = s.maxOffer,
        submit = "Publish a ride",
        submitIcon = AppIcon.Megaphone,
        actions = RideFormActions(
            onPickLocation = { onPickLocation(it, true) },
            onHopped = vm::hopped,
            onSwap = vm::swap,
            onDate = { vm.selectDate(it) },
            onSeats = vm::offerSeats,
            onSubmit = { onPublish(s.searchQuery().copy(seats = s.offer)) },
        ),
        seatsHint = Art.Car to if (s.vehicleSeats > 0) "Your ${s.vehicleName} has ${passengerSeats(s.vehicleSeats)}." else "Count only the seats riders can use.",
        cover = if (trip != null && stuck) note else null,
        onUncover = { movedFrom = null; stuck = false },
    )
    if (trip != null && !stuck) note()
    if (s.isDriver && s.papersMissing) {
        Papers(s.papers.orEmpty(), s.vehicleName) { onOpenRoute(it) }
    }
    if (s.isDriver && s.papersMissing && s.driverTrips.isEmpty()) {
        // Nobody can ask to join yet, so an empty list of requests would only be in the way.
    } else if (s.isDriver) {
        Requests(s, onAccept = vm::accept, onDecline = vm::decline, onRetry = { vm.retryRequests() })
    } else if (!s.loading) {
        SoftPanel(
            Art.Wheel, "Going somewhere anyway?",
            "Share the ride and the cost. We check your ID and your car first, then you can publish.", "Become a driver", onDrive,
        )
    }
}

/** "Before your first trip": stays on Home until every line is done. */
@Composable
private fun Papers(papers: List<Paper>, vehicleName: String, onOpen: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
        SectionTitle("Before your first trip")
        papers.forEach { PaperRow(it, vehicleName, onOpen) }
    }
}

@Composable
private fun PaperRow(paper: Paper, vehicleName: String, onOpen: (String) -> Unit) {
    val (icon, title, route) = when (paper.kind) {
        Paper.Kind.EMAIL -> Triple(AppIcon.CheckCircle, "Email", null)
        Paper.Kind.ID -> Triple(AppIcon.Profile, "Your ID", Routes.DRIVER_IDENTITY)
        Paper.Kind.CAR -> Triple(AppIcon.Car, "Your car", null)
        Paper.Kind.LICENCE -> Triple(AppIcon.SteeringWheel, "Driver's licence", Routes.DRIVER_LICENCE)
        Paper.Kind.VEHICLE -> Triple(AppIcon.Verified, "Vehicle papers", Routes.DRIVER_VEHICLE_PAPERS)
    }
    val line = when (paper.status) {
        PaperStatus.CHECKING -> "Being checked"
        PaperStatus.FIX -> paper.note.ifBlank { "Needs fixing" }
        PaperStatus.DONE -> when (paper.kind) {
            Paper.Kind.EMAIL -> "Confirmed"
            Paper.Kind.CAR -> vehicleName.ifBlank { "Added" }
            else -> "Approved"
        }
        PaperStatus.ADD -> when (paper.kind) {
            Paper.Kind.ID -> "NIN and a selfie"
            Paper.Kind.LICENCE -> "A clear photo"
            else -> "Photos of your car and its papers"
        }
    }
    Row(
        Modifier.fillMaxWidth().background(if (paper.status == PaperStatus.FIX) TColor.coralTint else TColor.surface, RoundedCornerShape(TRadius.tile))
            .heightIn(min = TSize.fieldRow).padding(TSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        Box(
            Modifier.size(TSize.avatarLarge).background(TColor.background, RoundedCornerShape(TRadius.card)),
            contentAlignment = Alignment.Center,
        ) { AppIcon(icon, tint = TColor.primary, modifier = Modifier.size(TSize.navIcon)) }
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text(title, style = TText.bodyStrong)
            Text(line, style = TText.caption.copy(color = if (paper.status == PaperStatus.FIX) TColor.coralInk else TColor.textMuted))
        }
        when (paper.status) {
            PaperStatus.DONE -> PaperMark(AppIcon.Check, TColor.success, TColor.onPrimary)
            PaperStatus.CHECKING -> PaperMark(AppIcon.Clock, TColor.sunTint, TColor.noteTitle)
            else -> {
                val action = if (paper.status == PaperStatus.FIX) "Fix" else "Add"
                Box(
                    Modifier.clip(RoundedCornerShape(TRadius.button)).background(TColor.skyTint)
                        .clickable(role = Role.Button) { route?.let(onOpen) }
                        .heightIn(min = TTouch.min).padding(horizontal = TSpace.md)
                        .semantics { contentDescription = "$action $title" },
                    contentAlignment = Alignment.Center,
                ) { Text(action, style = TText.bodyStrong.copy(color = TColor.primaryDeep)) }
            }
        }
    }
}

@Composable
private fun PaperMark(icon: AppIcon, background: Color, tint: Color) {
    Box(
        Modifier.padding(end = TSpace.xs).size(TSize.avatar).background(background, CircleShape),
        contentAlignment = Alignment.Center,
    ) { AppIcon(icon, tint = tint, modifier = Modifier.size(TSize.iconMedium)) }
}

private const val CLOCK_TICK_MS = 30_000L

private fun passengerSeats(n: Int) = if (n == 1) "1 passenger seat" else "$n passenger seats"

@Composable
internal fun LocationOffCard(
    access: LocationAccess,
    title: String = "Your location is off",
    message: String = "Riders can't see you coming, and you can't start a trip.",
) {
    Row(
        Modifier.fillMaxWidth().background(TColor.coralTint, RoundedCornerShape(TRadius.panel)).padding(TSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.xs),
    ) {
        ArtImage(Art.Pin, Modifier.size(TSize.avatarLarge))
        Column(Modifier.weight(1f)) {
            Text(title, style = TText.bodyStrong.copy(color = TColor.coralInk))
            Text(
                message,
                style = TText.caption.copy(color = TColor.coralInk),
            )
        }
        Box(
            Modifier.clip(RoundedCornerShape(TRadius.button)).background(TColor.coralInk)
                .clickable(role = Role.Button, onClick = access.resolve)
                .heightIn(min = TTouch.min).padding(horizontal = TSpace.sm),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (access.status == LocationStatus.BLOCKED) "Open settings" else "Turn on",
                style = TText.bodyStrong.copy(color = TColor.onPrimary),
            )
        }
    }
}

/** "Waiting for your answer": riders the driver has to accept or decline. */
@Composable
private fun Requests(
    s: DashboardState,
    onAccept: (DriverBookingRequest) -> Unit,
    onDecline: (DriverBookingRequest) -> Unit,
    onRetry: () -> Unit,
) {
    val r = s.requests
    Column(verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
        SectionTitle(if (r.pending.isEmpty()) "Requests" else "Waiting for your answer")
        if (r.notice != null) {
            Text(r.notice, style = TText.body, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        when {
            r.pending.isNotEmpty() -> r.pending.forEachIndexed { i, request ->
                RequestRow(request, warm = i % 2 == 1, busy = request.id in r.busyIds, { onAccept(request) }, { onDecline(request) })
            }
            r.error != null -> SoftPanel(Art.Quiet, "We couldn't check your requests", r.error, "Try again", onRetry)
            r.loading || s.loading -> repeat(2) { RequestSkeleton() }
            s.upcomingTrip == null -> SoftPanel(
                Art.Wait, "Riders will show up here", "Publish a ride and people going your way can ask to join.",
            )
            else -> SoftPanel(Art.Wait, "All answered", "New requests to join show up here.")
        }
    }
}

@Composable
private fun RequestRow(request: DriverBookingRequest, warm: Boolean, busy: Boolean, onAccept: () -> Unit, onDecline: () -> Unit) {
    val name = request.passengerName.ifBlank { "A rider" }
    Row(
        Modifier.fillMaxWidth().background(TColor.surface, RoundedCornerShape(TRadius.panel)).padding(TSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        Initials(
            request.initials,
            if (warm) TColor.coralTint else TColor.skyTint,
            if (warm) TColor.coralInk else TColor.primaryDeep,
            Modifier.size(TSize.avatarLarge),
        )
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.xxs)) {
                Text(name, style = TText.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (request.passengerVerified) {
                    AppIcon(
                        AppIcon.Verified, tint = TColor.primary,
                        modifier = Modifier.size(TSize.iconMedium).semantics { contentDescription = "ID checked" },
                    )
                }
            }
            Text("${seatLabel(request.seats)} from ${request.board.place}", style = TText.caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.xxs)) {
                if (request.passengerRating != null) AppIcon(AppIcon.Star, tint = TColor.sun, modifier = Modifier.size(TSize.iconSmall))
                Text(request.passengerRating?.let { "%.1f".format(it) } ?: "New rider", style = TText.caption)
            }
        }
        AnswerButton(AppIcon.Close, "Decline $name", TColor.background, TColor.text, busy, onDecline)
        AnswerButton(AppIcon.Check, "Accept $name", TColor.primary, TColor.onPrimary, busy, onAccept)
    }
}

@Composable
private fun AnswerButton(icon: AppIcon, label: String, background: Color, tint: Color, busy: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(TTouch.min).clip(CircleShape).background(background.copy(alpha = if (busy) TArt.restingAlpha else 1f))
            .clickable(enabled = !busy, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { AppIcon(icon, tint = tint, modifier = Modifier.size(TSize.iconMedium)) }
}

@Composable
private fun RequestSkeleton() {
    Row(
        Modifier.fillMaxWidth().background(TColor.surface, RoundedCornerShape(TRadius.panel)).padding(TSpace.sm).testTag("request_skeleton"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        SkeletonBlock(Modifier.size(TSize.avatarLarge), CircleShape)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
            SkeletonBlock(Modifier.fillMaxWidth(0.6f).height(TSpace.md))
            SkeletonBlock(Modifier.fillMaxWidth(0.4f).height(TSpace.sm))
        }
    }
}
