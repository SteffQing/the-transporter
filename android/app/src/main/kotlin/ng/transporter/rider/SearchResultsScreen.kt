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
import ng.transporter.model.formatStopTime
import ng.transporter.ui.AppIcon
import ng.transporter.ui.BackButton
import ng.transporter.ui.Badge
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
import ng.transporter.ui.Tone
import ng.transporter.ui.TType
import ng.transporter.ui.TransporterMap

private enum class ResultsMode { Loading, Error, Empty, Results }

/**
 * Trip picker (docs/design/iphone-booking-mock.webp, without the product
 * tabs): a sheet over a pale backdrop with back/close, the route summary pill
 * and the matching trips as cards with the time window and price per seat.
 * Enters as a pushed screen (DESIGN.md §3.4), loading shows skeleton cards.
 */
@Composable
fun SearchResultsScreen(onBack: () -> Unit, vm: SearchResultsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val reduced = LocalReducedMotion.current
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

    Box(Modifier.fillMaxSize().background(TColor.surface)) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.94f)
                .clip(RoundedCornerShape(topStart = TSpace.lg, topEnd = TSpace.lg))
                .background(TColor.background)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = TSpace.screen),
        ) {
            Box(Modifier.fillMaxWidth().padding(top = TSpace.sm), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.width(TSpace.xl + TSpace.xs).height(TSpace.xs / 2)
                        .background(TColor.border, RoundedCornerShape(TRadius.pill)),
                )
            }
            Spacer(Modifier.height(TSpace.md))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BackButton(onClick = onBack)
                Spacer(Modifier.weight(1f))
                CircleIconButton(AppIcon.Close, "Close", onClick = onBack)
            }
            Spacer(Modifier.height(TSpace.md))
            Text(if (s.selectedTrip == null) "Select a trip" else "Review meeting points", style = TText.heading)
            Spacer(Modifier.height(TSpace.md))
            Row(
                Modifier.fillMaxWidth()
                    .background(TColor.background, RoundedCornerShape(TRadius.pill))
                    .border(1.dp, TColor.border, RoundedCornerShape(TRadius.pill))
                    .padding(horizontal = TSpace.md, vertical = TSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(AppIcon.Search, tint = TColor.textMuted, modifier = Modifier.size(TSpace.lg))
                Spacer(Modifier.width(TSpace.sm))
                Text(s.routeTitle, style = TText.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (s.selectedTrip != null) {
                SelectedTripPreview(
                    state = s,
                    onBack = vm::clearSelectedTrip,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            } else {
                Text("Pickup search radius", style = TText.bodyStrong)
                Text("How far from your requested starting point a driver may pass.", style = TText.caption.copy(color = TColor.textMuted))
                Spacer(Modifier.height(TSpace.xs))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                    listOf(25, 50, 75, 100).forEach { km ->
                        val selected = s.searchRadiusKm == km
                        Box(
                            Modifier.weight(1f)
                                .clip(RoundedCornerShape(TRadius.pill))
                                .background(if (selected) TColor.primary else TColor.surface)
                                .border(1.dp, if (selected) TColor.primary else TColor.border, RoundedCornerShape(TRadius.pill))
                                .clickable { vm.setSearchRadius(km) }
                                .padding(vertical = TSpace.sm),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("${km} km", style = TText.caption.copy(color = if (selected) TColor.onPrimary else TColor.text))
                        }
                    }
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
            }
            Spacer(Modifier.height(TSpace.sm))
        }
    }
}

@Composable
private fun SelectedTripPreview(
    state: SearchResultsState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val selected = state.selectedTrip ?: return
    val route = state.selectedRoute
    val board = selected.board
    val alight = selected.alight
    val adjustedPickup = route?.from?.let { if (it.lat != 0.0 || it.lng != 0.0) LatLng(it.lat, it.lng) else null }
        ?: board.takeIf { it.hasCoords }?.let { LatLng(it.lat, it.lng) }
    val adjustedDropoff = route?.to?.let { if (it.lat != 0.0 || it.lng != 0.0) LatLng(it.lat, it.lng) else null }
        ?: alight.takeIf { it.hasCoords }?.let { LatLng(it.lat, it.lng) }
    val requestedOrigin = if (state.fromLat != null && state.fromLng != null) LatLng(state.fromLat, state.fromLng) else null
    val requestedDestination = if (state.toLat != null && state.toLng != null) LatLng(state.toLat, state.toLng) else null

    Column(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onClick = onBack)
            Spacer(Modifier.width(TSpace.sm))
            Text("Your meeting points", style = TText.heading)
        }
        Spacer(Modifier.height(TSpace.xs))
        Text(
            "Faint line: estimated road route · Bold markers: suggested meeting points · Grey markers: your requested locations",
            style = TText.caption.copy(color = TColor.textMuted),
        )
        Spacer(Modifier.height(TSpace.sm))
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
            Text("Finding practical meeting points along this driver's route…", style = TText.caption)
        }
        state.routeError?.let { ErrorText(it) }
        Spacer(Modifier.height(TSpace.sm))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TSpace.md)) {
            Column(Modifier.weight(1f)) {
                Text("Pickup", style = TText.caption.copy(color = TColor.textMuted))
                Text(board.name, style = TText.bodyStrong, maxLines = 2, overflow = TextOverflow.Ellipsis)
                route?.from?.let { stand ->
                    Text(listOf(stand.highway, stand.ref).filter { it.isNotBlank() }.joinToString(" · "), style = TText.caption)
                }
            }
            Column(Modifier.weight(1f)) {
                Text("Drop-off", style = TText.caption.copy(color = TColor.textMuted))
                Text(alight.name, style = TText.bodyStrong, maxLines = 2, overflow = TextOverflow.Ellipsis)
                route?.to?.let { stand ->
                    Text(listOf(stand.highway, stand.ref).filter { it.isNotBlank() }.joinToString(" · "), style = TText.caption)
                }
            }
        }
        Spacer(Modifier.height(TSpace.sm))
        SecondaryButton("Back to rides", onBack)
    }
}

@Composable
private fun ResultCard(r: SearchResult, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .clickable(onClick = onClick)
            .background(TColor.background, RoundedCornerShape(TRadius.card))
            .border(1.dp, TColor.border, RoundedCornerShape(TRadius.card))
            .padding(TSpace.md),
        verticalArrangement = Arrangement.spacedBy(TSpace.xs),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                val window = listOf(formatStopTime(r.board.at), formatStopTime(r.alight.at))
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
            Spacer(Modifier.width(TSpace.sm))
            Text(formatNaira(r.priceKobo), style = TText.lead.copy(fontWeight = TType.bodyStrong.weight))
        }
        if (r.instantApproval) {
            Badge("Instant approval", Tone.Primary)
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
