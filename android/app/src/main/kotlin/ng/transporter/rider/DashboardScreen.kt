package ng.transporter.rider

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import ng.transporter.model.PassengerBooking
import ng.transporter.model.formatDayOfMonth
import ng.transporter.model.formatNaira
import ng.transporter.model.formatRideMonth
import ng.transporter.model.formatRideWhen
import ng.transporter.model.formatStopTime
import ng.transporter.model.formatWeekday
import ng.transporter.model.parseStopTime
import ng.transporter.onboarding.OnboardingValidation
import ng.transporter.ui.AppIcon
import ng.transporter.ui.Badge
import ng.transporter.ui.CircleIconButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.ui.Motion
import ng.transporter.ui.PrimaryButton
import ng.transporter.ui.SecondaryButton
import ng.transporter.ui.TColor
import ng.transporter.ui.TGradient
import ng.transporter.ui.TMotion
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TTouch
import ng.transporter.ui.TType
import ng.transporter.ui.Tone
import ng.transporter.ui.gradientBrush
import ng.transporter.ui.pressFeedback
import java.time.LocalDate
import java.time.LocalTime

/** The three tabs of the bottom nav: Home, Trips, Profile. */
enum class DashboardTab(val label: String, val icon: AppIcon) {
    HOME("Home", AppIcon.Home),
    TRIPS("Trips", AppIcon.Trips),
    PROFILE("Profile", AppIcon.Profile),
}

private enum class SearchPanel { NONE, DATE, SEATS }

private const val TOOLTIP_MS = 4000L

/**
 * Rider dashboard (docs/design/13-screen-with-upcoming-trip.png + Search card.png).
 *
 * Blue header behind the status bar, the Search card on a white sheet that
 * overlaps the header, then "Your next trip" (only when a booking is still
 * upcoming) and the Drive banner. Search trips is enabled only when From and
 * To are picked (plus date and seats, which have defaults) and then pushes the
 * trip picker screen. From/To push the map + location search screen.
 */
@Composable
fun RiderDashboardScreen(
    onDrive: () -> Unit,
    onSearch: (from: String, to: String, date: String, seats: Int) -> Unit = { _, _, _, _ -> },
    onPickLocation: (LocationField, String) -> Unit = { _, _ -> },
    onSwitchToDriver: () -> Unit = {},
    vm: DashboardViewModel = hiltViewModel(),
) {
    val s by vm.state.collectAsStateWithLifecycle()
    var tabName by rememberSaveable { mutableStateOf(DashboardTab.HOME.name) }
    val tab = DashboardTab.valueOf(tabName)
    val reduced = LocalReducedMotion.current
    val greeting = remember { greetingFor(LocalTime.now().hour) }

    Box(Modifier.fillMaxSize().background(TColor.background)) {
        Column(Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    val spec = tween<Float>(
                        durationMillis = if (reduced) TMotion.Duration.reduced else TMotion.Duration.base,
                        easing = Motion.standard,
                    )
                    fadeIn(spec) togetherWith fadeOut(spec)
                },
                label = "dashboardTab",
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) { current ->
                when (current) {
                    DashboardTab.HOME -> HomeTab(
                        s = s,
                        vm = vm,
                        greeting = greeting,
                        onDrive = onDrive,
                        onOpenTrips = { tabName = DashboardTab.TRIPS.name },
                        onSearch = onSearch,
                        onPickLocation = onPickLocation,
                        onSwitchToDriver = onSwitchToDriver,
                    )
                    DashboardTab.TRIPS -> TripsTab(s, onFindTrip = { tabName = DashboardTab.HOME.name })
                    DashboardTab.PROFILE -> ProfileTab(s, vm::signOut, onBecomeDriver = onDrive)
                }
            }
            DashboardBottomBar(selected = tab, onSelect = { tabName = it.name })
        }
    }
}

private fun greetingFor(hour: Int): String = when (hour) {
    in 0..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    else -> "Good evening"
}

private fun statusTone(status: String): Tone = when (status) {
    "confirmed" -> Tone.Success
    "approved" -> Tone.Primary
    else -> Tone.Neutral
}

@Composable
private fun HomeTab(
    s: DashboardState,
    vm: DashboardViewModel,
    greeting: String,
    onDrive: () -> Unit,
    onOpenTrips: () -> Unit,
    onSearch: (from: String, to: String, date: String, seats: Int) -> Unit,
    onPickLocation: (LocationField, String) -> Unit,
    onSwitchToDriver: () -> Unit,
) {
    val first = if (s.userName.isBlank()) "" else OnboardingValidation.firstName(s.userName)
    // The blue header runs long and the white sheet rises over it, so the blue
    // ends near the bottom of the From/To box (design 13). Extra bottom padding
    // on the header keeps the heading clear of the sheet's top edge.
    val headerOverlap = TSpace.xl * 3.5f
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Column(
            Modifier.fillMaxWidth().background(gradientBrush(TGradient.brand))
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = TSpace.screen)
                .padding(top = TSpace.md, bottom = TSpace.xl * 4),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (first.isBlank()) greeting else "$greeting, $first",
                        style = TText.body.copy(color = TColor.onPrimary.copy(alpha = 0.9f)),
                    )
                    Text("Where to today?", style = TText.heading.copy(color = TColor.onPrimary))
                }
                SteeringWheelButton(
                    isDriver = s.isDriver,
                    onSwitchToDriver = onSwitchToDriver,
                )
            }
        }
        Column(
            Modifier.fillMaxWidth()
                .offset(y = -headerOverlap)
                .clip(RoundedCornerShape(topStart = TSpace.lg, topEnd = TSpace.lg))
                .background(TColor.background)
                .padding(horizontal = TSpace.screen)
                .padding(top = TSpace.md, bottom = TSpace.lg),
            verticalArrangement = Arrangement.spacedBy(TSpace.md),
        ) {
            ErrorText(s.error)
            SearchCard(s, vm, onPickLocation, onSearch)
            s.nextTrip?.let { trip -> NextTripSection(trip, onAllTrips = onOpenTrips) }
            DrivingBanner(onDrive)
        }
    }
}

/**
 * Steering wheel where the notification bell used to be. Drivers tap it to
 * switch to driving; anyone else sees a tooltip pointing at Profile.
 */
@Composable
private fun SteeringWheelButton(isDriver: Boolean, onSwitchToDriver: () -> Unit) {
    var tipVisible by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    Box {
        Box(
            Modifier.size(TTouch.min).clip(CircleShape)
                .background(TColor.onPrimary.copy(alpha = if (isDriver) 0.16f else 0.10f))
                .clickable(interactionSource = interaction, indication = LocalIndication.current) {
                    if (isDriver) onSwitchToDriver() else tipVisible = true
                }
                .pressFeedback(interaction)
                .semantics {
                    contentDescription = if (isDriver) "Switch to driving" else "Become a driver"
                },
            contentAlignment = Alignment.Center,
        ) {
            AppIcon(
                AppIcon.SteeringWheel,
                tint = TColor.onPrimary.copy(alpha = if (isDriver) 1f else 0.45f),
                modifier = Modifier.size(TSpace.lg),
            )
        }
        if (tipVisible) {
            val density = LocalDensity.current
            LaunchedEffect(Unit) {
                delay(TOOLTIP_MS)
                tipVisible = false
            }
            Popup(
                alignment = Alignment.TopEnd,
                offset = IntOffset(0, with(density) { (TTouch.min + TSpace.xs).roundToPx() }),
                onDismissRequest = { tipVisible = false },
            ) {
                Text(
                    "Create a driver account in Profile to start driving.",
                    style = TText.caption.copy(color = TColor.onPrimary),
                    modifier = Modifier.widthIn(max = TSpace.xl * 7f)
                        .background(TColor.text, RoundedCornerShape(TRadius.button))
                        .padding(TSpace.sm),
                )
            }
        }
    }
}

@Composable
private fun SearchCard(
    s: DashboardState,
    vm: DashboardViewModel,
    onPickLocation: (LocationField, String) -> Unit,
    onSearch: (from: String, to: String, date: String, seats: Int) -> Unit,
) {
    val reduced = LocalReducedMotion.current
    val today = remember { LocalDate.now() }
    var panel by remember { mutableStateOf(SearchPanel.NONE) }
    val panelIn = tween<Float>(
        durationMillis = if (reduced) TMotion.Duration.fast else TMotion.Duration.base,
        easing = Motion.standard,
    )
    val panelOut = tween<Float>(
        durationMillis = if (reduced) TMotion.Duration.reduced else TMotion.Duration.fast,
        easing = Motion.exit,
    )
    Column(verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
        Row(
            Modifier.fillMaxWidth()
                .background(TColor.surface, RoundedCornerShape(TRadius.card))
                .border(1.dp, TColor.border, RoundedCornerShape(TRadius.card))
                .padding(TSpace.md)
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Origin / destination rail: filled dot, dashed line, hollow ring.
            Column(
                Modifier.width(TSpace.md).fillMaxHeight()
                    .padding(top = TSpace.xl, bottom = TSpace.sm),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(TSpace.sm).background(TColor.primary, CircleShape))
                Canvas(Modifier.weight(1f).width(TSpace.xs)) {
                    val cx = size.width / 2f
                    drawLine(
                        color = TColor.primary.copy(alpha = 0.35f),
                        start = Offset(cx, 0f),
                        end = Offset(cx, size.height),
                        strokeWidth = 2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 8f), 0f),
                    )
                }
                Box(Modifier.size(TSpace.sm).border(2.dp, TColor.primary, CircleShape))
            }
            Spacer(Modifier.width(TSpace.sm))
            Column(Modifier.weight(1f)) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(TRadius.button))
                        .clickable { onPickLocation(LocationField.FROM, s.from) }
                        .padding(vertical = TSpace.xs).testTag("search_from"),
                ) {
                    Text("From", style = TText.caption)
                    Text(
                        s.from.ifEmpty { "Where from?" },
                        style = TText.bodyStrong.copy(color = if (s.from.isEmpty()) TColor.textMuted else TColor.text),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(TColor.border))
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(TRadius.button))
                        .clickable { onPickLocation(LocationField.TO, s.from) }
                        .padding(vertical = TSpace.xs).testTag("search_to"),
                ) {
                    Text("To", style = TText.caption)
                    Text(
                        s.to.ifEmpty { "Where are you going?" },
                        style = TText.bodyStrong.copy(color = if (s.to.isEmpty()) TColor.textMuted else TColor.text),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(TSpace.sm))
            Box(
                Modifier.size(TTouch.min)
                    .clip(CircleShape)
                    .background(TColor.background)
                    .border(1.dp, TColor.border, CircleShape)
                    .clickable(enabled = s.canSwap, onClick = vm::swap)
                    .semantics { contentDescription = "Swap from and to" },
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(
                    AppIcon.Swap,
                    tint = if (s.canSwap) TColor.text else TColor.textMuted,
                    modifier = Modifier.size(TSpace.lg),
                )
            }
        }

        Column {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TSpace.sm)) {
                PickerField(
                    icon = AppIcon.Calendar,
                    label = "Date",
                    value = dateLabel(s.date, today),
                    active = panel == SearchPanel.DATE,
                    onClick = { panel = if (panel == SearchPanel.DATE) SearchPanel.NONE else SearchPanel.DATE },
                    modifier = Modifier.weight(1f),
                    tag = "date_field",
                )
                PickerField(
                    icon = AppIcon.Seats,
                    label = "Seats",
                    value = seatLabel(s.seats),
                    active = panel == SearchPanel.SEATS,
                    onClick = { panel = if (panel == SearchPanel.SEATS) SearchPanel.NONE else SearchPanel.SEATS },
                    modifier = Modifier.weight(1f),
                    tag = "seats_field",
                )
            }
            AnimatedVisibility(visible = panel == SearchPanel.DATE, enter = fadeIn(panelIn), exit = fadeOut(panelOut)) {
                Box(Modifier.padding(top = TSpace.sm)) {
                    CalendarPanel(
                        selected = s.date,
                        today = today,
                        onSelect = {
                            vm.selectDate(it, today)
                            panel = SearchPanel.NONE
                        },
                    )
                }
            }
            AnimatedVisibility(visible = panel == SearchPanel.SEATS, enter = fadeIn(panelIn), exit = fadeOut(panelOut)) {
                Box(Modifier.padding(top = TSpace.sm)) {
                    SeatsStepper(seats = s.seats, onSeats = vm::selectSeats)
                }
            }
        }

        PrimaryButton(
            "Search trips",
            onClick = { onSearch(s.from.trim(), s.to.trim(), s.date.toString(), s.seats) },
            enabled = s.canSearch,
            icon = AppIcon.Search,
        )
    }
}

@Composable
private fun PickerField(
    icon: AppIcon,
    label: String,
    value: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tag: String,
) {
    Row(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(TRadius.button))
            .background(TColor.surface, RoundedCornerShape(TRadius.button))
            .border(1.dp, if (active) TColor.primary else TColor.border, RoundedCornerShape(TRadius.button))
            .clickable(onClick = onClick)
            .padding(TSpace.sm)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(icon, tint = TColor.text, modifier = Modifier.size(TSpace.lg))
        Spacer(Modifier.width(TSpace.xs))
        Column(Modifier.weight(1f)) {
            Text(label, style = TText.caption)
            Text(value, style = TText.bodyStrong, maxLines = 1)
        }
    }
}

/** Attached component under the Seats field: − [n seats] +. */
@Composable
private fun SeatsStepper(seats: Int, onSeats: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .background(TColor.surface, RoundedCornerShape(TRadius.card))
            .border(1.dp, TColor.border, RoundedCornerShape(TRadius.card))
            .padding(TSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircleIconButton(AppIcon.Minus, "Remove seat", onClick = { onSeats(seats - 1) }, enabled = seats > 1)
        Spacer(Modifier.weight(1f))
        Text(seatLabel(seats), style = TText.bodyStrong)
        Spacer(Modifier.weight(1f))
        CircleIconButton(AppIcon.Plus, "Add seat", onClick = { onSeats(seats + 1) }, enabled = seats < 4)
    }
}

@Composable
private fun NextTripSection(trip: PassengerBooking, onAllTrips: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Your next trip", style = TText.price)
            Spacer(Modifier.weight(1f))
            Text(
                "All trips",
                style = TText.bodyStrong.copy(color = TColor.primary),
                modifier = Modifier.clip(RoundedCornerShape(TRadius.pill))
                    .clickable(onClick = onAllTrips)
                    .padding(horizontal = TSpace.xs, vertical = TSpace.xs),
            )
        }
        NextTripCard(trip)
    }
}

@Composable
private fun NextTripCard(b: PassengerBooking) {
    Row(
        Modifier.fillMaxWidth()
            .background(TColor.background, RoundedCornerShape(TRadius.card))
            .border(1.dp, TColor.border, RoundedCornerShape(TRadius.card))
            .padding(TSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        Column(
            Modifier.width(TSpace.xl + TSpace.xs).height(TSpace.xl + TSpace.md)
                .background(TColor.primary, RoundedCornerShape(TRadius.button)),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                formatWeekday(b.board.at),
                style = TText.caption.copy(
                    color = TColor.onPrimary.copy(alpha = 0.82f),
                    fontWeight = TType.bodyStrong.weight,
                ),
            )
            Text(formatDayOfMonth(b.board.at), style = TText.bodyStrong.copy(color = TColor.onPrimary))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TSpace.xs / 2)) {
            val route = listOf(b.board.city.ifBlank { b.board.name }, b.alight.city.ifBlank { b.alight.name })
                .filter { it.isNotBlank() }.joinToString(" → ")
            Text(
                route,
                style = TText.lead.copy(fontWeight = TType.bodyStrong.weight),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOf(formatStopTime(b.board.at), b.driver.name, b.board.name)
                    .filter { it.isNotBlank() }.joinToString(" · "),
                style = TText.caption,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Badge(if (b.status == "confirmed") "✓ ${b.statusLabel}" else b.statusLabel, statusTone(b.status))
    }
}

@Composable
private fun DrivingBanner(onDrive: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(TRadius.card))
            .background(gradientBrush(TGradient.glow))
            .clickable(onClick = onDrive)
            .padding(TSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(TSpace.xl + TSpace.md).background(TColor.onPrimary.copy(alpha = 0.18f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            AppIcon(AppIcon.Car, tint = TColor.onPrimary, modifier = Modifier.size(TSpace.lg))
        }
        Spacer(Modifier.width(TSpace.sm))
        Column(Modifier.weight(1f)) {
            Text("Driving somewhere soon?", style = TText.bodyStrong.copy(color = TColor.onPrimary))
            Text("Post your trip and share the cost.", style = TText.caption.copy(color = TColor.onPrimary.copy(alpha = 0.86f)))
        }
        Text("Start", style = TText.bodyStrong.copy(color = TColor.onPrimary))
    }
}

@Composable
private fun TripsTab(s: DashboardState, onFindTrip: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = TSpace.screen)
            .padding(top = TSpace.md, bottom = TSpace.lg),
    ) {
        Text("My rides", style = TText.heading)
        ErrorText(s.error)
        if (s.bookings.isEmpty()) {
            Spacer(Modifier.height(TSpace.md))
            Text("No trips yet. Find a seat on a trip going your way.", style = TText.body.copy(color = TColor.textMuted))
            Spacer(Modifier.height(TSpace.md))
            SecondaryButton("Find a trip", onFindTrip)
        } else {
            val rides = s.bookings.sortedByDescending { parseStopTime(it.board.at)?.toInstant()?.toEpochMilli() ?: 0L }
            rides.groupBy { formatRideMonth(it.board.at) }.forEach { (month, list) ->
                if (month.isNotBlank()) {
                    Text(
                        month,
                        style = TText.bodyStrong,
                        modifier = Modifier.padding(top = TSpace.lg, bottom = TSpace.xs),
                    )
                }
                list.forEach { b -> RideRow(b) }
            }
        }
    }
}

@Composable
private fun RideRow(b: PassengerBooking) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = TSpace.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(TSpace.xl + TSpace.md).background(TColor.surface, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(AppIcon.Car, tint = TColor.text, modifier = Modifier.size(TSpace.lg))
            }
            Spacer(Modifier.width(TSpace.md))
            Column(Modifier.weight(1f)) {
                val route = listOf(b.board.city.ifBlank { b.board.name }, b.alight.city.ifBlank { b.alight.name })
                    .filter { it.isNotBlank() }.joinToString(" → ")
                Text(
                    route,
                    style = TText.lead.copy(fontWeight = TType.bodyStrong.weight),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(formatRideWhen(b.board.at), style = TText.caption)
            }
            Spacer(Modifier.width(TSpace.sm))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(TSpace.xs / 2)) {
                Text(formatNaira(b.amountKobo), style = TText.lead.copy(fontWeight = TType.bodyStrong.weight))
                Badge(b.statusLabel, statusTone(b.status))
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(TColor.border))
    }
}

@Composable
private fun ProfileTab(s: DashboardState, onSignOut: () -> Unit, onBecomeDriver: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = TSpace.screen)
            .padding(top = TSpace.md, bottom = TSpace.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        Text("Profile", style = TText.heading, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(TSpace.md))
        val initials = s.userName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            .take(2).joinToString("") { it.first().uppercase() }
        Box(
            Modifier.size(TSpace.xl * 2.5f).background(TColor.primaryTint, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(initials.ifBlank { "?" }, style = TText.heading.copy(color = TColor.primary))
        }
        Text(s.userName.ifBlank { "Rider" }, style = TText.heading)
        if (s.userEmail.isNotBlank()) Text(s.userEmail, style = TText.body.copy(color = TColor.textMuted))
        if (s.userPhone.isNotBlank()) Text(s.userPhone, style = TText.body.copy(color = TColor.textMuted))
        Spacer(Modifier.height(TSpace.lg))
        if (!s.isDriver) {
            SecondaryButton("Become a driver", onBecomeDriver)
        }
        SecondaryButton("Sign out", onSignOut)
    }
}

@Composable
private fun DashboardBottomBar(selected: DashboardTab, onSelect: (DashboardTab) -> Unit) {
    Column(Modifier.fillMaxWidth().background(TColor.background)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(TColor.border))
        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(vertical = TSpace.xs)) {
            DashboardTab.entries.forEach { t ->
                val active = t == selected
                Column(
                    Modifier.weight(1f).fillMaxWidth()
                        .clip(RoundedCornerShape(TRadius.button))
                        .clickable { onSelect(t) }
                        .padding(vertical = TSpace.xs),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(TSpace.xs / 2),
                ) {
                    Box(
                        Modifier.width(TSpace.xl + TSpace.sm).height(TSpace.lg + TSpace.xs / 2)
                            .background(
                                if (active) TColor.primaryTint else TColor.background,
                                RoundedCornerShape(TRadius.pill),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        AppIcon(
                            t.icon,
                            tint = if (active) TColor.primary else TColor.textMuted,
                            modifier = Modifier.size(TSpace.lg),
                        )
                    }
                    Text(
                        t.label,
                        style = TText.caption.copy(
                            color = if (active) TColor.primary else TColor.textMuted,
                            fontWeight = if (active) TType.bodyStrong.weight else null,
                        ),
                    )
                }
            }
        }
    }
}
