package ng.transporter.rider

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.min
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.model.LatLng
import ng.transporter.model.PlannedStop
import ng.transporter.model.RouteStand
import ng.transporter.model.SearchResult
import ng.transporter.model.formatDistance
import ng.transporter.model.formatNaira
import ng.transporter.model.formatStopTime
import ng.transporter.ui.AppIcon
import ng.transporter.ui.Art
import ng.transporter.ui.ArtImage
import ng.transporter.ui.BackButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.LivingMap
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.model.RideWalk
import ng.transporter.model.walkWords
import ng.transporter.ui.MapLook
import ng.transporter.ui.MapOverlay
import ng.transporter.ui.MapReach
import ng.transporter.ui.MapScene
import ng.transporter.ui.Motion
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.SkeletonBlock
import ng.transporter.ui.TColor
import ng.transporter.ui.TGradient
import ng.transporter.ui.TMotion
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TTouch
import ng.transporter.ui.TType
import ng.transporter.ui.verticalGradientBrush
import java.time.LocalDate

private enum class ResultsMode { Loading, Error, Empty, Results }

/**
 * Choose a ride: a living map of the chosen ride's road over a sheet of rides.
 * Tapping a ride moves its pick-up and drop-off on the map. The first ride is
 * already chosen, so the map is never empty.
 */
@Composable
fun SearchResultsScreen(
    onBack: () -> Unit,
    onChoose: (SearchResult, Int, RideWalk) -> Unit,
    vm: SearchResultsViewModel = hiltViewModel(),
    // A slot, so tests never load a real map.
    map: @Composable (MapScene, Modifier) -> Unit = { scene, modifier -> LivingMap(scene, modifier) },
) {
    val s by vm.state.collectAsStateWithLifecycle()
    val reduced = LocalReducedMotion.current
    val mode = when {
        s.loading -> ResultsMode.Loading
        s.error != null -> ResultsMode.Error
        s.results.isEmpty() -> ResultsMode.Empty
        else -> ResultsMode.Results
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(TColor.mapGround)) {
        // On a short screen (landscape) the list keeps most of the room.
        val mapHeight = min(TSize.livingMapHeight, maxHeight * MAP_SHARE)
        map(rideScene(s), Modifier.fillMaxWidth().height(mapHeight + TRadius.sheet))
        Column(
            Modifier.fillMaxSize().padding(top = mapHeight)
                .clip(RoundedCornerShape(topStart = TRadius.sheet, topEnd = TRadius.sheet))
                .background(verticalGradientBrush(TGradient.leaf)),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(top = TSpace.md),
                verticalArrangement = Arrangement.spacedBy(TSpace.xxs),
            ) {
                Text(
                    s.routeTitle, style = TText.price, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = TSpace.screen).semantics { heading() },
                )
                Text(summary(s, mode), style = TText.caption, modifier = Modifier.padding(horizontal = TSpace.screen))
                Filters(s, vm)
            }
            AnimatedContent(
                targetState = mode,
                transitionSpec = {
                    val ms = if (reduced) TMotion.Duration.fast else TMotion.Duration.base
                    fadeIn(tween(ms, easing = Motion.standard)) togetherWith fadeOut(tween(ms, easing = Motion.exit))
                },
                label = "searchResults",
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) { m ->
                when (m) {
                    ResultsMode.Results -> LazyColumn(
                        Modifier.fillMaxSize().padding(horizontal = TSpace.md).testTag("search_results"),
                        verticalArrangement = Arrangement.spacedBy(TSpace.sm),
                    ) {
                        items(s.rides, key = { it.tripId.ifBlank { "${it.board.at}|${it.priceKobo}" } }) { ride ->
                            RideCard(ride, s, chosen = ride == s.selectedTrip) { vm.selectTrip(ride) }
                        }
                        item { Spacer(Modifier.height(TSpace.xs)) }
                    }
                    else -> Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(horizontal = TSpace.md),
                        verticalArrangement = Arrangement.spacedBy(TSpace.sm),
                    ) {
                        when (m) {
                            ResultsMode.Loading -> repeat(3) { SkeletonRideCard() }
                            ResultsMode.Error -> SoftPanel(
                                Art.Quiet, "We couldn't look for rides", s.error.orEmpty(), "Try again", { vm.load() },
                                background = TColor.background,
                            )
                            else -> NoRides(s, onWiden = vm::widenSearch, onNextDay = vm::tryNextDay, onChange = onBack)
                        }
                    }
                }
            }
            val chosen = s.selectedTrip
            if (mode == ResultsMode.Results && chosen != null) ChosenRideBar(chosen, s.seats) { onChoose(chosen, s.seats, s.walks()) }
        }
        BackButton(
            onClick = onBack,
            modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(TSpace.md)
                .shadow(TSize.shadowSmall, CircleShape),
        )
    }
}

private const val MAP_SHARE = 0.38f

private fun PlannedStop.point(): LatLng? = if (hasCoords) LatLng(lat, lng) else null
private fun RouteStand.point(): LatLng? = if (hasCoords) LatLng(lat, lng) else null

private fun pickupOf(s: SearchResultsState): LatLng? = s.selectedRoute?.from?.point() ?: s.selectedTrip?.board?.point()
private fun dropoffOf(s: SearchResultsState): LatLng? = s.selectedRoute?.to?.point() ?: s.selectedTrip?.alight?.point()

private fun rideScene(s: SearchResultsState): MapScene {
    val route = s.selectedRoute
    return MapScene(
        // No straight-line guess while the road loads: pins appear with it.
        route = route?.geometry?.map { LatLng(it.lat, it.lng) }.orEmpty(),
        pickup = if (route != null) pickupOf(s) else null,
        dropoff = if (route != null) dropoffOf(s) else null,
        requestedOrigin = s.origin,
        requestedDestination = s.destination,
        center = s.origin,
        // The area a pick-up may come from, so a wider search is something they can see.
        overlay = MapOverlay(reach = s.origin?.let { MapReach(it, s.searchRadiusKm * 1000) }),
        look = MapLook(living = true, vehicle = true, topInset = TSize.mapTopInset, bottomInset = TRadius.sheet),
    )
}

private fun summary(s: SearchResultsState, mode: ResultsMode): String {
    val day = runCatching { dateLabel(LocalDate.parse(s.date)) }.getOrDefault("")
    val rides = when {
        mode != ResultsMode.Results -> ""
        s.results.size == 1 -> "1 ride going your way"
        else -> "${s.results.size} rides going your way"
    }
    return listOf(day, seatLabel(s.seats), rides).filter { it.isNotBlank() }.joinToString(", ")
}

@Composable
private fun Filters(s: SearchResultsState, vm: SearchResultsViewModel) {
    var radiusOpen by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = TSpace.md, vertical = TSpace.xxs),
        horizontalArrangement = Arrangement.spacedBy(TSpace.xs),
    ) {
        s.sorts.forEach { sort -> Chip(sort.label, active = s.sort == sort) { vm.sortBy(sort) } }
        // How far from the start a pick-up may be. Only means something when we know the start.
        if (s.origin != null) {
            Box {
                Chip("Pick-up within ${s.searchRadiusKm} km", active = false) { radiusOpen = true }
                DropdownMenu(expanded = radiusOpen, onDismissRequest = { radiusOpen = false }, containerColor = TColor.background) {
                    SEARCH_RADII_KM.forEach { km ->
                        DropdownMenuItem(
                            text = { Text("Within $km km of your start", style = if (km == s.searchRadiusKm) TText.bodyStrong else TText.body) },
                            onClick = { radiusOpen = false; vm.setSearchRadius(km) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Chip(text: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(CircleShape).background(if (active) TColor.chipActive else TColor.background)
            .selectable(selected = active, role = Role.Button, onClick = onClick)
            .heightIn(min = TTouch.min).padding(horizontal = TSpace.md),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = TText.bodyStrong, maxLines = 1) }
}

@Composable
private fun RideCard(ride: SearchResult, s: SearchResultsState, chosen: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(TRadius.panel)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(TColor.background)
            .border(TSize.rideCardOutline, if (chosen) TColor.primary else TColor.background, shape)
            .selectable(selected = chosen, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = TSize.rideCardMinHeight)
            .padding(TSpace.sm),
        verticalArrangement = Arrangement.spacedBy(TSpace.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            ArtImage(Art.vehicle(ride.driver.vehicleType), Modifier.width(TSize.rideArtWidth).height(TSize.rideArtHeight))
            Column(Modifier.weight(1f)) {
                val times = listOf(formatStopTime(ride.board.at), formatStopTime(ride.alight.at)).filter { it.isNotBlank() }
                if (times.isNotEmpty()) Text(times.joinToString(" to "), style = TText.lead.copy(fontWeight = TType.price.weight))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.xxs)) {
                    Text(
                        ride.driver.name, style = TText.caption.copy(color = TColor.text), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    ride.driver.rating?.let { rating ->
                        AppIcon(AppIcon.Star, tint = TColor.sun, modifier = Modifier.size(TSize.iconSmall))
                        Text("%.1f".format(rating), style = TText.caption.copy(color = TColor.text))
                    }
                }
                s.pickupDistanceM(ride)?.let { Text("Pick-up ${formatDistance(it)} away", style = TText.caption) }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(TSpace.xxs)) {
                Text(formatNaira(ride.priceKobo), style = TText.lead.copy(fontWeight = TType.price.weight))
                if (ride.instantApproval) SoftBadge("Instant", AppIcon.Lightning, TColor.leafTint, TColor.leafInk)
                Text("${ride.seatsLeft} left", style = TText.caption)
            }
        }
        if (chosen) MeetingPoints(s)
    }
}

/** Where the rider really gets in and out along the chosen driver's road. */
@Composable
private fun MeetingPoints(s: SearchResultsState) {
    if (s.routeLoading) {
        Text("Finding a practical meeting point along this driver's route…", style = TText.caption)
        return
    }
    ErrorText(s.routeError)
    val pickup = s.origin?.let { from -> pickupOf(s)?.let { distanceBetween(from, it) } }
    val dropoff = s.destination?.let { to -> dropoffOf(s)?.let { distanceBetween(to, it) } }
    val ride = s.selectedTrip ?: return
    MeetingRow(Art.Pin, "Get in", ride.board.name.ifBlank { ride.board.city }, pickup?.let { walkWords(it, "your start") })
    MeetingRow(
        Art.PinGo, "Get out", ride.alight.name.ifBlank { ride.alight.city },
        dropoff?.let { walkWords(it, "where you're going") },
    )
}

@Composable
private fun MeetingRow(art: Art, label: String, place: String, distance: String?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
        ArtImage(art, Modifier.size(TSize.navIcon))
        Column(Modifier.weight(1f)) {
            Text("$label at $place", style = TText.caption.copy(color = TColor.text, fontWeight = TType.bodyStrong.weight))
            if (distance != null) Text(distance, style = TText.caption)
        }
    }
}

/** What the chosen ride costs altogether, how it is confirmed, and the way in. */
@Composable
private fun ChosenRideBar(ride: SearchResult, seats: Int, onChoose: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(TColor.background)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = TSpace.screen, vertical = TSpace.sm),
    ) {
        Text("${formatNaira(ride.priceKobo * seats)} for ${seatLabel(seats)}", style = TText.price)
        Text(
            if (ride.instantApproval) "${ride.driver.name} accepts riders instantly" else "${ride.driver.name} answers each rider first",
            style = TText.caption, modifier = Modifier.padding(bottom = TSpace.xs),
        )
        RaisedButton("Choose this ride", onChoose)
    }
}

@Composable
private fun NoRides(s: SearchResultsState, onWiden: () -> Unit, onNextDay: () -> Unit, onChange: () -> Unit) {
    val next = s.nextDay()
    val wider = s.widerRadiusKm
    if (wider != null) {
        // Nothing close: offer one step further first. The ring on the map grows with it.
        SoftPanel(
            Art.Quiet,
            "No pick-ups within ${s.searchRadiusKm} km yet",
            "A driver passing a little further from your start may still have room. The circle on the map shows where we looked.",
            "Look within $wider km",
            onWiden,
            background = TColor.background,
        )
        if (next != null) TextAction("Try " + dateLabel(next).let { if (it == "Tomorrow") "tomorrow" else it }, onNextDay)
        TextAction("Change search", onChange)
        return
    }
    SoftPanel(
        Art.Quiet,
        "No rides on this day yet",
        if (s.seats > 4) "Groups this size fill a car early. Another day may have more room."
        else "Drivers often publish a day or two before they leave.",
        next?.let { day -> "Try " + dateLabel(day).let { if (it == "Tomorrow") "tomorrow" else it } },
        onNextDay,
        background = TColor.background,
    )
    Box(
        Modifier.fillMaxWidth().clip(CircleShape).clickable(role = Role.Button, onClick = onChange).heightIn(min = TTouch.min),
        contentAlignment = Alignment.Center,
    ) { Text("Change search", style = TText.bodyStrong.copy(color = TColor.primary)) }
}

@Composable
private fun SkeletonRideCard() {
    Row(
        Modifier.fillMaxWidth().background(TColor.background, RoundedCornerShape(TRadius.panel))
            .heightIn(min = TSize.rideCardMinHeight).padding(TSpace.sm).testTag("result_skeleton"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        SkeletonBlock(Modifier.width(TSize.rideArtWidth).height(TSize.rideArtHeight))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
            SkeletonBlock(Modifier.fillMaxWidth(0.7f).height(TSpace.md))
            SkeletonBlock(Modifier.fillMaxWidth(0.5f).height(TSpace.sm))
        }
    }
}

@Composable
private fun TextAction(text: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(CircleShape).clickable(role = Role.Button, onClick = onClick).heightIn(min = TTouch.min),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = TText.bodyStrong.copy(color = TColor.primary)) }
}

/** How far the chosen ride's pick-up and drop-off are from the places they chose, to carry to the next screen. */
private fun SearchResultsState.walks(): RideWalk = RideWalk(
    toPickupM = origin?.let { from -> pickupOf(this)?.let { distanceBetween(from, it) } },
    fromDropoffM = destination?.let { to -> dropoffOf(this)?.let { distanceBetween(to, it) } },
)
