package ng.transporter.rider

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.model.LatLng
import ng.transporter.model.SearchResult
import ng.transporter.model.formatNaira
import ng.transporter.model.parseStopTime
import ng.transporter.model.formatDistance
import ng.transporter.ui.AppIcon
import ng.transporter.ui.BackButton
import ng.transporter.ui.CircleIconButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.ui.Motion
import ng.transporter.ui.SecondaryButton
import ng.transporter.ui.SkeletonBlock
import ng.transporter.ui.TColor
import ng.transporter.ui.TMotion
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TType
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.*
import ng.transporter.ui.TransporterMap

private enum class ResultsMode { Loading, Error, Empty, Results }

/**
 * Search results and selected-driver pickup preview share one draggable sheet.
 * The first stage is a compact trip picker; the second stage is the map-led
 * rendezvous preview shown only after a driver is selected.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchResultsScreen(onBack: () -> Unit, vm: SearchResultsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val reduced = LocalReducedMotion.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val spec = tween<Float>(
        durationMillis = if (reduced) TMotion.Duration.fast else TMotion.Duration.base,
        easing = Motion.standard,
    )
    val mode = when {
        s.loading -> ResultsMode.Loading
        s.error != null -> ResultsMode.Error
        s.results.isEmpty() -> ResultsMode.Empty
        else -> ResultsMode.Results
    }

    ModalBottomSheet(
        onDismissRequest = onBack,
        sheetState = sheetState,
        containerColor = TColor.background,
        dragHandle = {
            Box(Modifier.fillMaxWidth().padding(top = TSpace.sm, bottom = TSpace.xs), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.width(TSpace.xl + TSpace.xs).height(TSpace.xs / 2)
                        .background(TColor.border, RoundedCornerShape(TRadius.pill)),
                )
            }
        },
    ) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.9f)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = TSpace.screen),
        ) {
            if (s.selectedTrip == null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Select a trip", style = TText.heading, modifier = Modifier.weight(1f))
                    CircleIconButton(AppIcon.Close, "Close", onClick = onBack)
                }
                Spacer(Modifier.height(TSpace.md))
                Row(
                    Modifier.fillMaxWidth()
                        .background(TColor.surface, RoundedCornerShape(TRadius.card))
                        .padding(horizontal = TSpace.md, vertical = TSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(AppIcon.Search, tint = TColor.textMuted, modifier = Modifier.size(TSpace.lg))
                    Spacer(Modifier.width(TSpace.sm))
                    Text(s.routeTitle, style = TText.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(TSpace.md))
                Column(
                    Modifier.fillMaxWidth()
                        .background(TColor.surface, RoundedCornerShape(TRadius.card))
                        .padding(TSpace.md),
                    verticalArrangement = Arrangement.spacedBy(TSpace.sm),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Pickup radius", style = TText.bodyStrong)
                            Text("Distance from your selected origin", style = TText.caption.copy(color = TColor.textMuted))
                        }
                        Text("${s.searchRadiusKm} km", style = TText.bodyStrong.copy(color = TColor.primary))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                        listOf(25, 50, 75, 100).forEach { km ->
                            val selected = s.searchRadiusKm == km
                            Box(
                                Modifier.weight(1f)
                                    .clip(RoundedCornerShape(TRadius.button))
                                    .background(if (selected) TColor.primaryTint else TColor.background)
                                    .border(1.dp, if (selected) TColor.primary else TColor.border, RoundedCornerShape(TRadius.button))
                                    .clickable { vm.setSearchRadius(km) }
                                    .padding(vertical = TSpace.sm),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "${km}",
                                    style = TText.bodyStrong.copy(color = if (selected) TColor.primary else TColor.text),
                                )
                            }
                        }
                    }
                    Text("Kilometres", style = TText.caption.copy(color = TColor.textMuted))
                }
                Spacer(Modifier.height(TSpace.md))
                AnimatedContent(
                    targetState = mode,
                    transitionSpec = { fadeIn(spec) togetherWith fadeOut(spec) },
                    label = "searchResults",
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) { m ->
                    when (m) {
                        ResultsMode.Loading -> Column(verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
                            repeat(4) { SkeletonResultCard() }
                        }
                        ResultsMode.Error -> Column(verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
                            ErrorText(s.error)
                            SecondaryButton("Try again", vm::load)
                        }
                        ResultsMode.Empty -> Column(verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                            Text("No trips found for this route yet.", style = TText.body.copy(color = TColor.textMuted))
                            Text("Try another date or nearby town.", style = TText.caption)
                            Spacer(Modifier.height(TSpace.xs))
                            SecondaryButton("Change search", onBack)
                        }
                        ResultsMode.Results -> LazyColumn(
                            Modifier.fillMaxSize().testTag("search_results"),
                            verticalArrangement = Arrangement.spacedBy(TSpace.sm),
                        ) {
                            items(s.results, key = { it.tripId.ifBlank { "${it.board.at}|${it.priceKobo}" } }) { r ->
                                ResultCard(r, onClick = { vm.selectTrip(r) })
                            }
                        }
                    }
                }
            } else {
                Box(Modifier.fillMaxWidth().height(TSpace.xl + TSpace.sm), contentAlignment = Alignment.Center) {
                    Text("Pickup point", style = TText.heading)
                    Box(Modifier.align(Alignment.CenterStart)) {
                        BackButton(onClick = vm::clearSelectedTrip)
                    }
                    Box(Modifier.align(Alignment.CenterEnd)) {
                        CircleIconButton(AppIcon.Close, "Close", onClick = onBack)
                    }
                }
                SelectedTripPreview(
                    state = s,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(TSpace.sm))
        }
    }
}

@Composable
private fun SelectedTripPreview(
    state: SearchResultsState,
    modifier: Modifier = Modifier,
) {
    val selected = state.selectedTrip ?: return
    val route = state.selectedRoute
    val board = selected.board
    val alight = selected.alight
    val adjustedPickup = route?.from?.takeIf { it.hasCoords }?.let { LatLng(it.lat, it.lng) }
        ?: board.takeIf { it.hasCoords }?.let { LatLng(it.lat, it.lng) }
    val adjustedDropoff = route?.to?.takeIf { it.hasCoords }?.let { LatLng(it.lat, it.lng) }
        ?: alight.takeIf { it.hasCoords }?.let { LatLng(it.lat, it.lng) }
    val requestedOrigin = if (state.fromLat != null && state.fromLng != null) LatLng(state.fromLat, state.fromLng) else null
    val requestedDestination = if (state.toLat != null && state.toLng != null) LatLng(state.toLat, state.toLng) else null
    val pickupDistance = requestedOrigin?.let { origin -> adjustedPickup?.let { distanceBetween(origin, it) } }
    val dropoffDistance = requestedDestination?.let { destination -> adjustedDropoff?.let { distanceBetween(destination, it) } }

    Column(modifier) {
        Box(
            Modifier.weight(1f).fillMaxWidth()
                .clip(RoundedCornerShape(TRadius.card))
                .background(TColor.surface),
        ) {
            TransporterMap(
                points = emptyList(),
                center = requestedOrigin,
                routeOrigin = if (route != null) adjustedPickup else null,
                routeDestination = if (route != null) adjustedDropoff else null,
                route = route?.geometry?.map { LatLng(it.lat, it.lng) } ?: emptyList(),
                requestedOrigin = requestedOrigin,
                requestedDestination = requestedDestination,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (state.routeLoading) {
            Text("Finding a practical meeting point along this driver's route…", style = TText.caption)
        }
        state.routeError?.let { ErrorText(it) }
        Spacer(Modifier.height(TSpace.md))
        Column(
            Modifier.fillMaxWidth()
                .background(TColor.surface, RoundedCornerShape(TRadius.card))
                .padding(TSpace.md),
            verticalArrangement = Arrangement.spacedBy(TSpace.sm),
        ) {
            Text(
                pickupDistance?.let { "Pickup ${formatDistance(it)} from selected origin" } ?: "Pickup point near selected origin",
                style = TText.bodyStrong,
            )
            Box(Modifier.fillMaxWidth().height(1.dp).background(TColor.border))
            Text(
                dropoffDistance?.let { "Drop-off ${formatDistance(it)} from selected destination" } ?: "Drop-off point near selected destination",
                style = TText.bodyStrong,
            )
        }
    }
}

private fun distanceBetween(a: LatLng, b: LatLng): Int {
    val earthRadiusM = 6_371_000.0
    val lat1 = Math.toRadians(a.lat)
    val lat2 = Math.toRadians(b.lat)
    val dLat = Math.toRadians(b.lat - a.lat)
    val dLng = Math.toRadians(b.lng - a.lng)
    val h = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLng / 2).pow(2)
    return (2 * earthRadiusM * asin(sqrt(h.coerceIn(0.0, 1.0)))).roundToInt()
}

private fun formatTripTime(iso: String): String =
    parseStopTime(iso)?.atZoneSameInstant(ZoneId.systemDefault())?.format(DateTimeFormatter.ofPattern("h:mm a")) ?: ""

@Composable
private fun ResultCard(r: SearchResult, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 84.dp)
            .clip(RoundedCornerShape(TRadius.card))
            .clickable(onClick = onClick)
            .background(TColor.surface)
            .border(1.dp, TColor.border, RoundedCornerShape(TRadius.card))
            .padding(TSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
            val window = listOf(formatTripTime(r.board.at), formatTripTime(r.alight.at))
                .filter { it.isNotBlank() }.joinToString(" – ")
            if (window.isNotBlank()) {
                Text(window, style = TText.lead.copy(fontWeight = TType.bodyStrong.weight))
            }
            Text(
                "${r.driver.name} · ${if (r.seatsLeft == 1) "1 seat left" else "${r.seatsLeft} seats left"}",
                style = TText.caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier.width(104.dp).fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                formatNaira(r.priceKobo),
                style = TText.lead.copy(fontWeight = TType.bodyStrong.weight, color = TColor.primary),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

@Composable
private fun SkeletonResultCard() {
    Row(
        Modifier.fillMaxWidth()
            .background(TColor.background, RoundedCornerShape(TRadius.card))
            .border(1.dp, TColor.border, RoundedCornerShape(TRadius.card))
            .padding(TSpace.md)
            .testTag("result_skeleton"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
            SkeletonBlock(Modifier.fillMaxWidth(0.6f).height(TSpace.md))
            SkeletonBlock(Modifier.fillMaxWidth(0.45f).height(TSpace.sm))
        }
        Spacer(Modifier.width(TSpace.sm))
        SkeletonBlock(Modifier.width(TSpace.xl + TSpace.md).height(TSpace.md))
    }
}
