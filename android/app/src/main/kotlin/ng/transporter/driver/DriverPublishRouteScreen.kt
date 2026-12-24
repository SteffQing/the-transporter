package ng.transporter.driver

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.model.LatLng
import ng.transporter.model.formatDistance
import ng.transporter.model.formatDuration
import ng.transporter.ui.BackButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.PrimaryButton
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TransporterMap

/** What the publish screen puts on its map. The screen takes a slot of this, so tests never load a map. */
@Immutable
data class PublishMapScene(
    val center: LatLng?,
    val origin: LatLng?,
    val destination: LatLng?,
    val route: List<LatLng>,
    val alternatives: List<List<LatLng>>,
    val selectedIndex: Int,
)

@Composable
fun DriverPublishRouteScreen(
    onBack: () -> Unit,
    onPublished: () -> Unit = onBack,
    vm: DriverPublishViewModel = hiltViewModel(),
    map: @Composable (PublishMapScene, Modifier) -> Unit = { scene, modifier ->
        TransporterMap(
            points = emptyList(),
            center = scene.center,
            routeOrigin = scene.origin,
            routeDestination = scene.destination,
            route = scene.route,
            alternativeRoutes = scene.alternatives,
            selectedRouteIndex = scene.selectedIndex,
            modifier = modifier,
        )
    },
) {
    val s by vm.state.collectAsStateWithLifecycle()
    val selected = s.selectedRoute
    val origin = selected?.from?.takeIf { it.hasCoords }?.let { LatLng(it.lat, it.lng) } ?: LatLng(s.from.lat, s.from.lng)
    val destination = selected?.to?.takeIf { it.hasCoords }?.let { LatLng(it.lat, it.lng) } ?: LatLng(s.to.lat, s.to.lng)

    Column(
        Modifier.fillMaxSize().background(TColor.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Column(Modifier.weight(0.54f).fillMaxWidth()) {
            map(
                PublishMapScene(
                    center = if (selected == null) origin else null,
                    origin = origin.takeIf { selected != null },
                    destination = destination.takeIf { selected != null },
                    route = selected?.geometry?.map { LatLng(it.lat, it.lng) }.orEmpty(),
                    alternatives = s.routes.map { route -> route.geometry.map { LatLng(it.lat, it.lng) } },
                    selectedIndex = s.selectedRouteIndex,
                ),
                Modifier.fillMaxSize(),
            )
        }
        Column(
            Modifier.weight(0.46f).fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = TSpace.screen)
                .padding(top = TSpace.sm, bottom = TSpace.lg),
            verticalArrangement = Arrangement.spacedBy(TSpace.sm),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BackButton(onClick = onBack)
                Column(Modifier.weight(1f)) {
                    Text("What is your route?", style = TText.heading)
                    Text(
                        "${s.from.name} → ${s.to.name}",
                        style = TText.caption.copy(color = TColor.textMuted),
                    )
                }
            }

            when {
                s.loadingRoutes -> Text("Finding driving routes…", style = TText.body.copy(color = TColor.textMuted))
                s.routes.isEmpty() -> Text("We couldn't find a driving route. Try choosing the places again.", style = TText.body)
                else -> s.routes.forEachIndexed { index, route ->
                    val chosen = index == s.selectedRouteIndex
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(TRadius.card))
                            .background(if (chosen) TColor.primaryTint else TColor.surface)
                            .border(1.dp, if (chosen) TColor.primary else TColor.border, RoundedCornerShape(TRadius.card))
                            .clickable { vm.selectRoute(index) }
                            .padding(horizontal = TSpace.sm, vertical = TSpace.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "${formatDuration(route.durationS)} · Route ${index + 1}",
                                style = TText.bodyStrong,
                            )
                            Text(formatDistance(route.distanceM), style = TText.caption.copy(color = TColor.textMuted))
                        }
                        RadioButton(selected = chosen, onClick = { vm.selectRoute(index) })
                    }
                }
            }

            Text("Journey details", style = TText.bodyStrong)
            Row(horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                OutlinedTextField(
                    value = s.date,
                    onValueChange = vm::updateDate,
                    label = { Text("Departure date") },
                    placeholder = { Text("YYYY-MM-DD") },
                    singleLine = true,
                    modifier = Modifier.weight(1.3f),
                )
                OutlinedTextField(
                    value = s.time,
                    onValueChange = vm::updateTime,
                    label = { Text("Time") },
                    placeholder = { Text("HH:MM") },
                    singleLine = true,
                    modifier = Modifier.weight(0.8f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                OutlinedTextField(
                    value = s.seats,
                    onValueChange = vm::updateSeats,
                    label = { Text("Seats") },
                    singleLine = true,
                    modifier = Modifier.weight(0.8f),
                )
                OutlinedTextField(
                    value = s.contributionNaira,
                    onValueChange = vm::updateContribution,
                    label = { Text("₦ per seat") },
                    singleLine = true,
                    modifier = Modifier.weight(1.2f),
                )
            }
            Text("Passenger requests", style = TText.caption.copy(color = TColor.textMuted))
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = s.approval == "manual", onClick = { vm.updateApproval("manual") })
                Text("Approve each request")
                Spacer(Modifier.size(TSpace.sm))
                RadioButton(selected = s.approval == "auto", onClick = { vm.updateApproval("auto") })
                Text("Auto-approve")
            }
            OutlinedTextField(
                value = s.notes,
                onValueChange = vm::updateNotes,
                label = { Text("Notes (optional)") },
                modifier = Modifier.fillMaxWidth(),
            )
            if (s.maxSeats == 0) {
                Text(
                    "Preview mode · You can explore the route choice, but publishing requires an approved driver account.",
                    style = TText.caption.copy(color = TColor.textMuted),
                )
            } else {
                Text("Your vehicle has ${s.maxSeats} passenger seats.", style = TText.caption.copy(color = TColor.textMuted))
            }
            ErrorText(s.error)
            if (s.publishedTrip != null) {
                Text("Journey published successfully.", style = TText.bodyStrong.copy(color = TColor.success))
                PrimaryButton("Back to driver home", onPublished)
            } else {
                PrimaryButton(
                    "Publish journey",
                    onClick = vm::publish,
                    loading = s.publishing,
                    enabled = s.canPublish && !s.loadingRoutes,
                )
            }
        }
    }
}
