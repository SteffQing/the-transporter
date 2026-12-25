package ng.transporter.driver

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.model.LatLng
import ng.transporter.model.formatDistance
import ng.transporter.model.formatDuration
import ng.transporter.ui.AppIcon
import ng.transporter.ui.BackButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.PrimaryButton
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TransporterMap
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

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
    var pickingTime by remember { mutableStateOf(false) }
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
            // The back button sits on its own line, with the title below it.
            BackButton(onClick = onBack)
            Column(Modifier.padding(top = TSpace.xxs), verticalArrangement = Arrangement.spacedBy(TSpace.xxs)) {
                Text("What is your route?", style = TText.heading)
                Text("${s.from.name} → ${s.to.name}", style = TText.caption)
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
                            .border(TSize.hairline, if (chosen) TColor.primary else TColor.border, RoundedCornerShape(TRadius.card))
                            .clickable { vm.selectRoute(index) }
                            .padding(horizontal = TSpace.sm, vertical = TSpace.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TSpace.hair)) {
                            Text(routeTitle(route.via, index), style = TText.bodyStrong)
                            Text(
                                routeFacts(route.durationS, route.distanceM, fastest = index == s.routes.indices.minByOrNull { s.routes[it].durationS }, trafficDelayS = route.trafficDelayS),
                                style = TText.caption,
                            )
                        }
                        RadioButton(selected = chosen, onClick = { vm.selectRoute(index) })
                    }
                }
            }

            if (!s.loadingRoutes && s.routes.isNotEmpty() && s.routes.none { it.trafficDelayS != null }) Text(NO_TRAFFIC_NOTE, style = TText.caption)
            Text("Journey details", style = TText.bodyStrong)
            // The day and the seats were picked on Home; here they are fixed.
            Row(horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                Fact("Leaving", dayLabel(s.date), Modifier.weight(1.3f))
                Fact("Seats", s.seats, Modifier.weight(0.7f))
            }
            TimeField(s.time, s.timeProblem, onClick = { pickingTime = true })
            OutlinedTextField(
                value = s.contributionNaira,
                onValueChange = vm::updateContribution,
                label = { Text("₦ per seat") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            earningsWords(s.contributionNaira.toLongOrNull(), s.seats.toIntOrNull(), s.commissionPct)?.let { Text(it, style = TText.caption) }
            ApprovalChoice(s.approval, vm::updateApproval)
            OutlinedTextField(
                value = s.notes,
                onValueChange = vm::updateNotes,
                label = { Text("Meeting note (optional)") },
                placeholder = { Text("Where to wait and what to look for, like \"by the Total filling station\"") },
                modifier = Modifier.fillMaxWidth(),
            )
            if (s.maxSeats == 0) {
                Text(
                    "Preview mode · You can explore the route choice, but publishing requires an approved driver account.",
                    style = TText.caption,
                )
            } else {
                Text("Your vehicle has ${s.maxSeats} passenger seats.", style = TText.caption)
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
    if (pickingTime) {
        TimeDialog(s.time, onDismiss = { pickingTime = false }) { h, m -> vm.setTime(h, m); pickingTime = false }
    }
}

/** A value picked earlier that can't be changed here. */
@Composable
private fun Fact(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(TRadius.card)).background(TColor.surface)
            .padding(horizontal = TSpace.sm, vertical = TSpace.xs),
        verticalArrangement = Arrangement.spacedBy(TSpace.hair),
    ) {
        Text(label, style = TText.caption)
        Text(value, style = TText.bodyStrong)
    }
}

@Composable
private fun TimeField(time: String, problem: String?, onClick: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(TSpace.xxs)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(TRadius.card))
                .border(TSize.hairline, if (problem != null) TColor.danger else TColor.border, RoundedCornerShape(TRadius.card))
                .clickable(role = Role.Button, onClickLabel = "Change the time", onClick = onClick)
                .padding(horizontal = TSpace.sm, vertical = TSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
        ) {
            AppIcon(AppIcon.Clock, tint = TColor.primary, modifier = Modifier.size(TSize.iconMedium))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TSpace.hair)) {
                Text("Departure time", style = TText.caption)
                Text(timeLabel(time), style = TText.bodyStrong)
            }
            Text("Change", style = TText.caption.copy(color = TColor.primary))
        }
        if (problem != null) Text(problem, style = TText.caption.copy(color = TColor.danger))
    }
}

/** A clock to pick the time, with typing the time as the fallback. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(time: String, onDismiss: () -> Unit, onPick: (Int, Int) -> Unit) {
    val start = runCatching { LocalTime.parse(time) }.getOrDefault(LocalTime.of(8, 0))
    val state = rememberTimePickerState(initialHour = start.hour, initialMinute = start.minute, is24Hour = false)
    var typing by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Departure time", style = TText.bodyStrong) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                if (typing) TimeInput(state) else TimePicker(state)
                TextButton(onClick = { typing = !typing }) { Text(if (typing) "Use the clock" else "Type the time") }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(state.hour, state.minute) }) { Text("Set time") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The two ways to take passengers, each with what it means right under it. */
internal val APPROVAL_CHOICES = listOf(
    Triple("manual", "Approve each request", "You see who asked, then accept or decline."),
    Triple("auto", "Auto-approve", "Anyone who books gets a seat straight away."),
)

@Composable
private fun ApprovalChoice(approval: String, onChoose: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
        Text("Passenger requests", style = TText.caption)
        APPROVAL_CHOICES.forEach { (value, label, meaning) ->
            val chosen = approval == value
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(TRadius.card))
                    .background(if (chosen) TColor.primaryTint else TColor.surface)
                    .border(TSize.hairline, if (chosen) TColor.primary else TColor.border, RoundedCornerShape(TRadius.card))
                    .selectable(selected = chosen, role = Role.RadioButton, onClick = { onChoose(value) })
                    .padding(horizontal = TSpace.sm, vertical = TSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TSpace.xs),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TSpace.hair)) {
                    Text(label, style = TText.bodyStrong)
                    Text(meaning, style = TText.caption)
                }
                RadioButton(selected = chosen, onClick = null)
            }
        }
    }
}

/** "Thursday 26 December" from "2026-12-26". */
internal fun dayLabel(date: String): String =
    runCatching { LocalDate.parse(date).format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK)) }.getOrDefault(date)

/** "8:00 AM" from "08:00". */
internal fun timeLabel(time: String): String =
    runCatching { LocalTime.parse(time).format(DateTimeFormatter.ofPattern("h:mm a", Locale.UK)).uppercase(Locale.UK) }.getOrDefault(time)

/** A route choice is named by its roads ("Via A2 and F126"), or by its place in the list when the router named none. */
internal fun routeTitle(via: String, index: Int): String = if (via.isNotBlank()) "Via $via" else "Route ${index + 1}"

/** "3h 25m · 198 km · +15 min traffic · Fastest". The traffic part only when the router knows it. */
internal fun routeFacts(durationS: Int, distanceM: Int, fastest: Boolean, trafficDelayS: Int? = null): String =
    listOfNotNull(formatDuration(durationS), formatDistance(distanceM), trafficDelayS?.let(::trafficLabel), "Fastest".takeIf { fastest }).joinToString(" · ")

/** "+15 min traffic", or "Clear roads" under two minutes. */
internal fun trafficLabel(delayS: Int): String = if (delayS < 120) "Clear roads" else "+${formatDuration(delayS)} traffic"

/** Said once under the routes when none of them knows today's traffic (a fallback router planned them). */
internal const val NO_TRAFFIC_NOTE = "Drive times don't include live traffic right now."
