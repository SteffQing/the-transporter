package ng.transporter.rider

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import ng.transporter.model.DriverPublishedTrip
import ng.transporter.booking.refundWords
import ng.transporter.model.PassengerBooking
import ng.transporter.model.PlannedStop
import ng.transporter.model.formatNaira
import ng.transporter.model.formatPayBy
import ng.transporter.model.formatRideMonth
import ng.transporter.model.formatRideWhen
import ng.transporter.model.formatStopTime
import ng.transporter.model.formatTripWhen
import ng.transporter.model.parseStopTime
import ng.transporter.ui.Art
import ng.transporter.ui.ArtImage
import ng.transporter.ui.ErrorText
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.SkeletonBlock
import ng.transporter.ui.TArt
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TType

/** The status words worth showing on a row, or null when there is nothing to say. */
data class TripTag(val text: String, val background: Color = TColor.textMutedTint, val ink: Color = TColor.textMuted)

/** One line of My rides or My drives. */
private data class TripLine(
    val id: String,
    val destination: String,
    val at: String,
    val amount: String,
    val tag: TripTag?,
    val upcoming: Boolean,
    /** Called off, missed or never happened: the picture fades. */
    val faded: Boolean,
)

fun rideTag(b: PassengerBooking): TripTag? = when (b.status) {
    "confirmed" -> TripTag("Confirmed", TColor.leafTint, TColor.leafInk)
    "approved" -> TripTag(b.payBy?.let { formatPayBy(it) }?.ifBlank { null } ?: "To pay", TColor.sunTint, TColor.noteTitle)
    "pending" -> TripTag("Waiting for driver", TColor.skyTint, TColor.primaryDeep)
    "completed" -> null
    "no_show" -> TripTag("Missed")
    "cancelled" -> TripTag("Cancelled")
    "released" -> TripTag("Not paid in time")
    "expired" -> TripTag("No answer")
    else -> TripTag(b.statusLabel)
}

fun driveTag(t: DriverPublishedTrip): TripTag? = when {
    t.status == "in_progress" -> TripTag("On the road", TColor.leafTint, TColor.leafInk)
    t.status == "published" && t.pendingRequests > 0 ->
        TripTag(if (t.pendingRequests == 1) "1 request" else "${t.pendingRequests} requests", TColor.sunTint, TColor.noteTitle)
    t.status == "published" -> TripTag("Upcoming", TColor.leafTint, TColor.leafInk)
    t.status == "cancelled" -> TripTag("Cancelled")
    else -> null
}

/** Every trip the rider has booked. */
@Composable
fun MyRides(
    s: DashboardState,
    onFindRide: () -> Unit,
    onBookAgain: (PassengerBooking) -> Unit,
    onOpenBooking: (String) -> Unit,
    onRetry: () -> Unit,
) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    TripList(
        title = "My rides",
        lines = s.bookings.map {
            TripLine(
                it.id, it.alight.place, it.board.at, formatNaira(it.amountKobo), rideTag(it),
                upcoming = it.isUpcoming, faded = !it.isUpcoming && it.status != "completed",
            )
        },
        loading = s.loading,
        error = s.error,
        onRetry = onRetry,
        onOpen = { open = it },
    ) {
        SoftPanel(
            Art.Suitcase, "Your first trip is waiting", "Trips you book will show up here, with your boarding code.",
            "Find my ride", onFindRide,
        )
    }
    s.bookings.firstOrNull { it.id == open }?.let { b ->
        RideDetails(
            b,
            onClose = { open = null },
            onBookAgain = { open = null; onBookAgain(b) },
            onOpenBooking = { open = null; onOpenBooking(b.id) },
        )
    }
}

/** Every trip the driver has published. */
@Composable
fun MyDrives(
    s: DashboardState,
    onPublish: () -> Unit,
    onBecomeDriver: () -> Unit,
    onManage: (String) -> Unit,
    onOpenRoad: (String) -> Unit,
    onPublishAgain: (DriverPublishedTrip) -> Unit,
    onRetry: () -> Unit,
) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    TripList(
        title = "My drives",
        lines = s.driverTrips.map {
            TripLine(
                // What riders pay per seat. The driver's share isn't in this response, so no total is shown.
                it.id, it.destination?.place.orEmpty(), it.departureAt, "${formatNaira(it.contributionKobo)} a seat", driveTag(it),
                upcoming = it.isAhead, faded = it.status == "cancelled",
            )
        },
        loading = s.loading || s.requests.loading,
        error = s.error ?: s.requests.error,
        onRetry = onRetry,
        onOpen = { open = it },
    ) {
        if (s.isDriver) {
            SoftPanel(Art.Suitcase, "Your first trip is waiting", "Trips you publish will show up here.", "Publish a ride", onPublish)
        } else {
            SoftPanel(Art.Wheel, "Your drives will show up here", "Share a trip you're making anyway.", "Become a driver", onBecomeDriver)
        }
    }
    s.driverTrips.firstOrNull { it.id == open }?.let { t ->
        DriveDetails(
            t,
            onClose = { open = null },
            onManage = { open = null; onManage(t.id) },
            onOpenRoad = { open = null; onOpenRoad(t.id) },
            onPublishAgain = { open = null; onPublishAgain(t) },
        )
    }
}

@Composable
private fun TripList(
    title: String,
    lines: List<TripLine>,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onOpen: (String) -> Unit,
    empty: @Composable () -> Unit,
) {
    fun time(l: TripLine) = parseStopTime(l.at)?.toInstant()?.toEpochMilli()
    val ahead = lines.filter { it.upcoming }.sortedBy { time(it) ?: Long.MAX_VALUE }
    val past = lines.filter { !it.upcoming }.sortedByDescending { time(it) ?: Long.MIN_VALUE }
        .groupBy { formatRideMonth(it.at).ifBlank { "Earlier" } }
    LazyColumn(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).testTag("trip_list"),
        contentPadding = PaddingValues(
            start = TSpace.screen, end = TSpace.screen, top = TSpace.md,
            bottom = TSize.bottomBarClearance + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
        ),
    ) {
        item(key = "title") { Text(title, style = TText.heading, modifier = Modifier.semantics { heading() }) }
        if (lines.isEmpty()) {
            item(key = "nothing") {
                Column(Modifier.padding(top = TSpace.lg)) {
                    when {
                        loading -> repeat(3) { TripSkeleton() }
                        error != null -> SoftPanel(Art.Quiet, "We couldn't get your trips", error, "Try again", onRetry)
                        else -> empty()
                    }
                }
            }
            return@LazyColumn
        }
        if (error != null) item(key = "error") { ErrorText(error) }
        if (ahead.isNotEmpty()) {
            item(key = "ahead") { ListHeading("Coming up") }
            itemsIndexed(ahead, key = { _, l -> l.id }) { i, l -> TripRow(l, i) { onOpen(l.id) } }
        }
        past.forEach { (month, trips) ->
            item(key = "month $month") { ListHeading(month) }
            itemsIndexed(trips, key = { _, l -> l.id }) { i, l -> TripRow(l, i) { onOpen(l.id) } }
        }
    }
}

@Composable
private fun ListHeading(text: String) {
    Text(
        text, style = TText.lead.copy(fontWeight = TType.price.weight),
        modifier = Modifier.padding(top = TSpace.lg, bottom = TSpace.xxs).semantics { heading() },
    )
}

@Composable
private fun TripRow(line: TripLine, index: Int, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Open trip details", role = Role.Button, onClick = onClick)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = TSize.tripRowMinHeight).padding(vertical = TSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
        ) {
            Box(
                Modifier.size(TSize.tripCircle).background(if (index % 2 == 0) TColor.leafTint else TColor.skyTint, CircleShape),
                contentAlignment = Alignment.Center,
            ) { PlaceArt(line.destination, line.faded, Modifier.width(TSize.tripArtWidth).height(TSize.tripArtHeight)) }
            Column(Modifier.weight(1f)) {
                Text(line.destination.ifBlank { "Trip" }, style = TText.lead.copy(fontWeight = TType.price.weight), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(if (line.upcoming) formatTripWhen(line.at) else formatRideWhen(line.at), style = TText.caption)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(TSpace.xxs)) {
                Text(line.amount, style = TText.bodyStrong)
                line.tag?.let { SoftBadge(it.text, null, it.background, it.ink) }
            }
        }
        Box(Modifier.fillMaxWidth().height(TSize.hairline).background(TColor.border))
    }
}

@Composable
private fun PlaceArt(place: String, faded: Boolean, modifier: Modifier) {
    ArtImage(
        Art.place(place),
        modifier.graphicsLayer { alpha = if (faded) TArt.pastAlpha else 1f },
        colorFilter = if (faded) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(TArt.pastSaturation) }) else null,
    )
}

@Composable
private fun TripSkeleton() {
    Row(
        Modifier.fillMaxWidth().heightIn(min = TSize.tripRowMinHeight).testTag("trip_skeleton"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        SkeletonBlock(Modifier.size(TSize.tripCircle), CircleShape)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
            SkeletonBlock(Modifier.fillMaxWidth(0.6f).height(TSpace.md))
            SkeletonBlock(Modifier.fillMaxWidth(0.4f).height(TSpace.sm))
        }
    }
}

@Composable
private fun RideDetails(b: PassengerBooking, onClose: () -> Unit, onBookAgain: () -> Unit, onOpenBooking: () -> Unit) {
    val paid = b.status in setOf("confirmed", "completed", "no_show")
    TripSheet(
        b.board, b.alight, b.board.at, faded = !b.isUpcoming && b.status != "completed", tag = rideTag(b), onClose = onClose,
        facts = listOf(
            "Meet at" to b.board.name,
            "Driver" to b.driver.name,
            "Car" to listOf(b.driver.vehicle, b.driver.plateNumber).filter { it.isNotBlank() }.joinToString(", "),
            "Seats" to "${b.seats}",
            (if (paid) "Paid" else if (b.status == "approved") "To pay" else "Price") to formatNaira(b.amountKobo),
            "Refund" to (b.refundedKobo?.takeIf { it > 0 }?.let { formatNaira(it) }.orEmpty()),
        ),
    ) {
        if (b.isUpcoming) {
            val code = b.boardingCode.orEmpty()
            when {
                b.status == "confirmed" && code.isNotBlank() -> {
                    Text("Show this code when you board", style = TText.body.copy(color = TColor.textMuted))
                    Text(code.toList().joinToString(" "), style = TText.title.copy(color = TColor.primaryDeep))
                }
                b.status == "approved" && b.payBy != null -> Text(
                    "Your seat is held. ${formatPayBy(b.payBy)}.",
                    style = TText.body.copy(color = TColor.textMuted), textAlign = TextAlign.Center,
                )
                b.status == "pending" -> Text(
                    "Your driver hasn't answered yet.", style = TText.body.copy(color = TColor.textMuted), textAlign = TextAlign.Center,
                )
            }
            // Paying and cancelling both live there, next to what happens to the money.
            RaisedButton(if (b.status == "approved") "Pay ${formatNaira(b.amountKobo)}" else "Open booking", onOpenBooking)
        } else {
            refundWords(b)?.let { words ->
                Text(words, style = TText.body.copy(color = TColor.leafInk), textAlign = TextAlign.Center)
                SheetLink("See refund", onOpenBooking)
            }
            if (b.status == "completed" && b.myRating == null) SheetLink("Rate this trip", onOpenBooking)
            RaisedButton("Book again", onBookAgain)
        }
    }
}

@Composable
private fun DriveDetails(
    t: DriverPublishedTrip,
    onClose: () -> Unit,
    onManage: () -> Unit,
    onOpenRoad: () -> Unit,
    onPublishAgain: () -> Unit,
) {
    TripSheet(
        t.origin ?: PlannedStop(), t.destination ?: PlannedStop(), t.departureAt,
        faded = t.status == "cancelled", tag = driveTag(t), onClose = onClose,
        facts = listOf(
            "Riders pay" to "${formatNaira(t.contributionKobo)} a seat",
            "Seats taken" to if (t.isAhead) "${t.seatsConfirmed} of ${t.seatsTotal}" else "",
        ),
    ) {
        when {
            t.status == "in_progress" -> {
                RaisedButton("Continue trip", onOpenRoad)
                SheetLink("See riders", onManage)
            }
            t.isAhead -> RaisedButton("Manage trip", onManage)
            else -> {
                RaisedButton("Publish it again", onPublishAgain)
                SheetLink("See riders", onManage)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TripSheet(
    from: PlannedStop,
    to: PlannedStop,
    at: String,
    faded: Boolean,
    tag: TripTag?,
    onClose: () -> Unit,
    facts: List<Pair<String, String>>,
    actions: @Composable () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = TColor.background,
        shape = RoundedCornerShape(topStart = TRadius.sheet, topEnd = TRadius.sheet),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = TSpace.screen).padding(bottom = TSpace.lg).testTag("trip_details"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(TSpace.xs),
        ) {
            PlaceArt(to.place, faded, Modifier.width(TSize.sheetArtWidth).height(TSize.sheetArtHeight))
            Text(
                routeText(from.place, to.place), style = TText.heading, textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            val arrive = formatStopTime(to.at)
            Text(
                formatTripWhen(at) + if (arrive.isBlank()) "" else ", arrives $arrive",
                style = TText.body.copy(color = TColor.textMuted), textAlign = TextAlign.Center,
            )
            if (tag != null) SoftBadge(tag.text, null, tag.background, tag.ink)
            Column(
                Modifier.fillMaxWidth().background(TColor.surface, RoundedCornerShape(TRadius.tile)).padding(TSpace.md),
                verticalArrangement = Arrangement.spacedBy(TSpace.xs),
            ) {
                facts.filter { it.second.isNotBlank() }.forEach { (name, value) ->
                    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(TSpace.md)) {
                        Text(name, style = TText.body.copy(color = TColor.textMuted))
                        Text(value, style = TText.bodyStrong, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                    }
                }
            }
            actions()
            SheetLink("Close", onClose)
        }
    }
}

@Composable
private fun SheetLink(text: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(CircleShape).clickable(role = Role.Button, onClick = onClick).heightIn(min = TSize.stepButton),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = TText.bodyStrong.copy(color = TColor.primaryDeep)) }
}
