package ng.transporter.driver

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.model.DriverBookingRequest
import ng.transporter.model.LatLng
import ng.transporter.model.FixState
import ng.transporter.model.LiveFix
import ng.transporter.model.fixState
import ng.transporter.model.fixWords
import ng.transporter.model.PlannedStop
import ng.transporter.model.formatDeparture
import ng.transporter.model.formatStopTime
import ng.transporter.rider.LocationAccess
import ng.transporter.rider.LocationStatus
import ng.transporter.rider.floatOffset
import ng.transporter.rider.isNight
import ng.transporter.rider.rememberLocationAccess
import ng.transporter.rider.seatLabel
import ng.transporter.ui.AppIcon
import ng.transporter.ui.Art
import ng.transporter.ui.FixLine
import ng.transporter.ui.ArtImage
import ng.transporter.ui.BackButton
import ng.transporter.ui.LivingMap
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.ui.MapLook
import ng.transporter.ui.MapScene
import ng.transporter.ui.Motion
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.StatusBarIcons
import ng.transporter.ui.TArt
import ng.transporter.ui.TColor
import ng.transporter.ui.TMotion
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TTouch
import ng.transporter.ui.rememberNow
import ng.transporter.ui.TType
import java.time.Instant
import java.time.LocalTime

/**
 * On the road: a full screen for a trip in progress, readable at a glance. One
 * next stop on top, one big button below. Going back Home keeps the trip
 * running. Turn-by-turn is handed to whatever maps app the phone has.
 */
@Composable
fun DriverTripScreen(
    onDone: () -> Unit,
    vm: DriverTripViewModel = hiltViewModel(),
    hour: Int = LocalTime.now().hour,
    // Slots, so tests need no phone location, map, maps app or running service.
    locationAccess: @Composable () -> LocationAccess = { rememberLocationAccess() },
    driverAt: @Composable () -> LiveFix? = { LocationService.position.collectAsStateWithLifecycle().value },
    now: @Composable () -> Long = { rememberNow() },
    map: @Composable (MapScene, Modifier) -> Unit = { scene, modifier -> LivingMap(scene, modifier) },
    onShareLocation: (Context, Boolean) -> Unit = ::shareLocation,
    onDirections: (Context, PlannedStop) -> Unit = ::openDirections,
) {
    val s by vm.state.collectAsStateWithLifecycle()
    val access = locationAccess()
    val context = LocalContext.current
    val fix = driverAt()
    // The phone's last known place only centres the map: the pin is for a fresh GPS fix.
    val at = fix?.position ?: access.fix
    val trip = s.trip

    // Events are not replayed after a dropped connection, so look again on every return.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.load() }
    LaunchedEffect(at) { at?.let(vm::driverMoved) }
    LaunchedEffect(trip?.status, access.isOff) {
        if (trip != null) onShareLocation(context, s.isLive && !access.isOff)
    }

    Box(Modifier.fillMaxSize().background(TColor.mapGround)) {
        when {
            trip == null && s.error != null -> Message(
                Art.Quiet, "We couldn't open this trip", s.error.orEmpty(), "Try again", { vm.load() }, "Back to Home", onDone,
            )
            trip == null -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = TColor.primary)
            s.isOver -> Finished(s, onDone)
            trip.status == "cancelled" -> Message(
                Art.Quiet, "This trip was cancelled", "Everyone who paid gets their money back.", "Back to Home", onDone,
            )
            !s.isLive -> Message(
                Art.Wheel, "Ready to go?",
                listOfNotNull(trip.title + ".", formatDeparture(trip.departureAt, Instant.now()) + ".", s.notice).joinToString(" "),
                "Start trip", { if (access.isOff) access.resolve() else vm.start() }, "Back to Home", onDone, busy = s.busy,
            )
            access.isOff -> LocationOff(s, access, onDone)
            else -> Driving(s, vm, at, fix, now(), isNight(hour), map, onBack = onDone, onDirections = { onDirections(context, it) })
        }
    }
}

private fun shareLocation(context: Context, on: Boolean) {
    if (on) LocationService.start(context) else LocationService.stop(context)
}

private fun openDirections(context: Context, stop: PlannedStop) {
    val uri = Uri.parse("geo:0,0?q=${stop.lat},${stop.lng}(${Uri.encode(stop.name.ifBlank { stop.city })})")
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
}

private enum class Ask { END, NO_SHOW }

@Composable
private fun Driving(
    s: DriverTripState,
    vm: DriverTripViewModel,
    at: LatLng?,
    fix: LiveFix?,
    nowMs: Long,
    night: Boolean,
    map: @Composable (MapScene, Modifier) -> Unit,
    onBack: () -> Unit,
    onDirections: (PlannedStop) -> Unit,
) {
    var asking by remember { mutableStateOf<Ask?>(null) }
    val stop = s.nextStop ?: return
    val rider = s.next
    StatusBarIcons(light = night)
    val gps = fixState(fix, nowMs)
    val gpsWords = fixWords(fix, nowMs, none = "Looking for your location.")
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panelMax = maxHeight * PANEL_MAX_SHARE
        map(
            MapScene(
                route = s.leg,
                pickup = if (rider != null) stop.point() else null,
                dropoff = if (rider == null) stop.point() else null,
                driver = fix?.position,
                center = at ?: stop.point(),
                look = MapLook(
                    living = true, night = night, topInset = TSize.livingMapHeight / 2, bottomInset = maxHeight * MAP_COVER,
                    driverDimmed = gps != FixState.LIVE,
                ),
            ),
            Modifier.fillMaxSize(),
        )
        Column(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(TSpace.md),
            verticalArrangement = Arrangement.spacedBy(TSpace.sm),
        ) {
            NextCard(s, stop, rider) { FixLine(gps, gpsWords, onDark = true) }
            BackButton(onBack, Modifier.shadow(TSize.shadowSmall, CircleShape))
        }
        val shape = RoundedCornerShape(topStart = TRadius.sheet, topEnd = TRadius.sheet)
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .heightIn(max = panelMax)
                .shadow(TSize.shadowLarge, shape)
                .background(TColor.background, shape)
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(TSpace.md),
            verticalArrangement = Arrangement.spacedBy(TSpace.sm),
        ) {
            if (!s.connected) {
                Text(
                    "Riders can't see where you are right now. Reconnecting.",
                    style = TText.bodyStrong.copy(color = TColor.danger),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            if (s.notice != null) {
                Text(s.notice, style = TText.bodyStrong, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            if (s.atPickup && rider != null) {
                CodePanel(s, rider, vm, onNotHere = { asking = Ask.NO_SHOW })
            } else {
                SeatsOnBoard(s)
                Riders(s, vm)
                Row(horizontalArrangement = Arrangement.spacedBy(TSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                    if (stop.hasCoords) QuietButton("Directions", AppIcon.Navigation, Modifier.weight(1f)) { onDirections(stop) }
                    RaisedButton(
                        if (rider != null) "I'm here" else "End trip",
                        onClick = { if (rider != null) vm.arrive() else asking = Ask.END },
                        modifier = Modifier.weight(1f),
                        loading = s.busy,
                    )
                }
                if (rider != null) TextLink("End trip early") { asking = Ask.END }
            }
        }
    }
    when (asking) {
        Ask.END -> {
            val left = s.waiting
            Confirm(
                title = if (left.isEmpty()) "End this trip?" else "End without ${names(left)}?",
                message = if (left.isEmpty()) {
                    "Only end it once everyone has got out."
                } else {
                    "${names(left)} paid but ${if (left.size == 1) "wasn't" else "weren't"} picked up or reported as not there. " +
                        "They get all their money back, and you aren't paid for them."
                },
                yes = "End it",
                onYes = { asking = null; vm.complete() },
                onNo = { asking = null },
            )
        }
        Ask.NO_SHOW -> Confirm(
            title = "${rider?.firstName ?: "This rider"} isn't here?",
            message = "Look around first. If you report them, they get only part of their money back.",
            yes = "Report not here",
            onYes = { asking = null; vm.noShow() },
            onNo = { asking = null },
        )
        null -> Unit
    }
}

private const val PANEL_MAX_SHARE = 0.72f

// The share of the screen the panel covers while driving.
private const val MAP_COVER = 0.32f

private fun PlannedStop.point(): LatLng? = if (hasCoords) LatLng(lat, lng) else null

private fun names(riders: List<DriverBookingRequest>): String {
    val names = riders.map { it.firstName }
    return if (names.size == 1) names.first() else names.dropLast(1).joinToString(", ") + " and " + names.last()
}

@Composable
private fun NextCard(s: DriverTripState, stop: PlannedStop, rider: DriverBookingRequest?, status: @Composable () -> Unit) {
    val shape = RoundedCornerShape(TRadius.panel)
    Column(
        Modifier.fillMaxWidth().shadow(TSize.shadowSmall, shape).background(TColor.text, shape)
            .padding(horizontal = TSpace.screen, vertical = TSpace.md),
    ) {
        Text(if (s.atPickup) "You're here" else "Next", style = TText.caption.copy(color = TColor.roadMuted))
        Text(
            stop.name.ifBlank { stop.city }, style = TText.price.copy(color = TColor.onPrimary),
            modifier = Modifier.semantics { heading() },
        )
        val what = if (rider == null) "Everyone gets out here" else "Pick up ${rider.passengerName.ifBlank { "a rider" }}, ${seatLabel(rider.seats)}"
        Text(what, style = TText.body.copy(color = TColor.roadMuted))
        val time = formatStopTime(stop.at)
        if (time.isNotBlank()) Text("Planned for $time", style = TText.body.copy(color = TColor.roadMuted))
        status()
    }
}

/** The car's seats, filling up as riders board. */
@Composable
private fun SeatsOnBoard(s: DriverTripState) {
    val seated = s.onBoard.flatMap { r -> List(r.seats) { r.initials } }
    val total = maxOf(s.trip?.seatsTotal ?: 0, seated.size)
    Column {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).clearAndSetSemantics {},
            horizontalArrangement = Arrangement.spacedBy(TSpace.xxs),
        ) {
            repeat(total) { i ->
                val taken = i < seated.size
                Box(Modifier.width(TSize.roadSeatWidth).height(TSize.roadSeatHeight), contentAlignment = Alignment.TopCenter) {
                    ArtImage(Art.Seat, Modifier.fillMaxSize().graphicsLayer { alpha = if (taken) 1f else TArt.restingAlpha })
                    if (taken) {
                        Text(
                            seated[i],
                            style = TText.caption.copy(color = TColor.onPrimary, fontWeight = TType.price.weight),
                            modifier = Modifier.padding(top = TSpace.xs).background(TColor.primaryDeep, CircleShape)
                                .padding(horizontal = TSpace.xxs),
                        )
                    }
                }
            }
        }
        Text("${seated.size} of $total seats taken", style = TText.caption)
    }
}

/** The other pick-ups, and anyone reported missing who may still turn up. */
@Composable
private fun Riders(s: DriverTripState, vm: DriverTripViewModel) {
    val others = s.waiting.filter { it.id != s.next?.id }
    if (others.isNotEmpty()) {
        Text("Also waiting", style = TText.caption)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
            others.forEach { r ->
                Box(
                    Modifier.clip(CircleShape).background(TColor.surface).clickable(role = Role.Button) { vm.choose(r) }
                        .heightIn(min = TTouch.min).padding(horizontal = TSpace.md),
                    contentAlignment = Alignment.Center,
                ) { Text("${r.firstName} at ${r.board.name.ifBlank { r.board.city }}", style = TText.bodyStrong, maxLines = 1) }
            }
        }
    }
    s.missing.filter { it.id != s.next?.id }.forEach { r -> TextLink("${r.firstName} turned up after all") { vm.turnedUp(r) } }
}

@Composable
private fun ColumnScope.CodePanel(s: DriverTripState, rider: DriverBookingRequest, vm: DriverTripViewModel, onNotHere: () -> Unit) {
    if (s.isLocked) {
        Text("${rider.firstName}'s code is locked", style = TText.price)
        Text(
            s.codeError ?: "Too many wrong codes were entered. Contact support to sort it out.",
            style = TText.body, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        QuietButton("Back to the trip", null, Modifier.fillMaxWidth()) { vm.leavePickup() }
        return
    }
    val reduced = LocalReducedMotion.current
    val shake = remember { Animatable(0f) }
    LaunchedEffect(s.codeError) {
        if (s.codeError != null && !reduced) {
            for (x in listOf(-1f, 1f, -1f, 0f)) shake.animateTo(x, tween(TMotion.Duration.instant, easing = Motion.standard))
        }
    }
    Text("Ask ${rider.firstName} for the 4-digit code", style = TText.price, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    Row(
        Modifier.align(Alignment.CenterHorizontally)
            .graphicsLayer { translationX = shake.value * TMotion.Distance.shake.toPx() }
            .clearAndSetSemantics { contentDescription = "${s.code.length} of $BOARDING_CODE_LENGTH digits entered" },
        horizontalArrangement = Arrangement.spacedBy(TSpace.xs),
    ) {
        repeat(BOARDING_CODE_LENGTH) { i ->
            val here = i == s.code.length && !s.busy
            val shape = RoundedCornerShape(TRadius.raised)
            Box(
                Modifier.width(TSize.codeBoxWidth).heightIn(min = TSize.codeBoxHeight)
                    .background(if (s.codeError != null) TColor.dangerTint else TColor.surface, shape)
                    .border(TSize.outline, if (here) TColor.primary else Color.Transparent, shape),
                contentAlignment = Alignment.Center,
            ) { Text(s.code.getOrNull(i)?.toString().orEmpty(), style = TText.heading) }
        }
    }
    Text(
        s.codeError ?: "It's on their ticket.",
        style = TText.body.copy(color = if (s.codeError != null) TColor.danger else TColor.textMuted),
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    )
    Column(verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
        for (row in listOf(1..3, 4..6, 7..9)) {
            Row(horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                for (n in row) Key("$n", s.busy, Modifier.weight(1f)) { vm.type(n) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
            Key("Not here?", s.busy, Modifier.weight(1f), quiet = true, onClick = onNotHere)
            Key("0", s.busy, Modifier.weight(1f)) { vm.type(0) }
            Key("Delete", s.busy, Modifier.weight(1f), icon = AppIcon.Backspace) { vm.erase() }
        }
    }
    TextLink("Back to the trip") { vm.leavePickup() }
}

@Composable
private fun Key(label: String, busy: Boolean, modifier: Modifier, icon: AppIcon? = null, quiet: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(TRadius.raised)).background(if (quiet) TColor.background else TColor.surface)
            .clickable(enabled = !busy, role = Role.Button, onClick = onClick)
            .heightIn(min = TSize.keyHeight)
            .then(if (icon != null) Modifier.semantics { contentDescription = label } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        when {
            icon != null -> AppIcon(icon, tint = TColor.text, modifier = Modifier.size(TSize.navIcon))
            quiet -> Text(label, style = TText.bodyStrong.copy(color = TColor.primaryDeep), textAlign = TextAlign.Center)
            else -> Text(label, style = TText.price)
        }
    }
}

@Composable
private fun QuietButton(text: String, icon: AppIcon?, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(TRadius.raised)).background(TColor.skyTint)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = TSize.raisedButtonHeight).padding(horizontal = TSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.xs, Alignment.CenterHorizontally),
    ) {
        if (icon != null) AppIcon(icon, tint = TColor.primaryDeep, modifier = Modifier.size(TSize.iconMedium))
        Text(text, style = TText.bodyStrong.copy(color = TColor.primaryDeep))
    }
}

@Composable
private fun TextLink(text: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(CircleShape).clickable(role = Role.Button, onClick = onClick).heightIn(min = TTouch.min),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = TText.bodyStrong.copy(color = TColor.primaryDeep), textAlign = TextAlign.Center) }
}

@Composable
private fun Confirm(title: String, message: String, yes: String, onYes: () -> Unit, onNo: () -> Unit) {
    AlertDialog(
        onDismissRequest = onNo,
        containerColor = TColor.background,
        title = { Text(title, style = TText.price) },
        text = { Text(message, style = TText.body) },
        confirmButton = { TextButton(onClick = onYes) { Text(yes, style = TText.bodyStrong.copy(color = TColor.danger)) } },
        dismissButton = { TextButton(onClick = onNo) { Text("Not yet", style = TText.bodyStrong.copy(color = TColor.primary)) } },
    )
}

@Composable
private fun LocationOff(s: DriverTripState, access: LocationAccess, onHome: () -> Unit) {
    val who = s.next?.firstName ?: "Everyone on board"
    Message(
        Art.Pin, "Riders can't see you",
        "Your location is off. $who is relying on it, and pick-ups won't work without it.",
        if (access.status == LocationStatus.BLOCKED) "Open settings" else "Turn on location", access.resolve,
        "Back to Home", onHome, floating = true,
    )
}

@Composable
private fun Finished(s: DriverTripState, onDone: () -> Unit) {
    val city = s.trip?.destination?.place.orEmpty()
    val riders = s.onBoard.size
    Message(
        Art.place(city),
        "You made it to ${city.ifBlank { "the end" }}",
        when (riders) {
            0 -> "Nobody shared this trip."
            1 -> "1 rider shared the trip. Your share goes to your bank."
            else -> "$riders riders shared the trip. Your share goes to your bank."
        },
        "Done", onDone,
    )
}

/** A whole-screen message: one picture, what is going on, and what to do about it. */
@Composable
private fun Message(
    art: Art,
    title: String,
    message: String,
    action: String,
    onAction: () -> Unit,
    second: String? = null,
    onSecond: () -> Unit = {},
    busy: Boolean = false,
    floating: Boolean = false,
) {
    Column(
        Modifier.fillMaxSize().background(TColor.background).verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars)
            .padding(TSpace.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(TSpace.sm, Alignment.CenterVertically),
    ) {
        val lift = if (floating) floatOffset() else 0f
        ArtImage(
            art,
            Modifier.graphicsLayer { translationY = -lift * TMotion.Distance.float.toPx() }
                .width(TSize.emptyArtWidth).height(TSize.emptyArtHeight),
        )
        Text(title, style = TText.heading, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        Text(message, style = TText.body, textAlign = TextAlign.Center)
        RaisedButton(action, onAction, loading = busy)
        if (second != null) TextLink(second, onSecond)
    }
}
