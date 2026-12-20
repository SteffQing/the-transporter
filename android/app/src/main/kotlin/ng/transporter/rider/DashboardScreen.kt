package ng.transporter.rider

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.model.PassengerBooking
import ng.transporter.model.SearchResult
import ng.transporter.model.formatDayOfMonth
import ng.transporter.model.formatNaira
import ng.transporter.model.formatStopTime
import ng.transporter.model.formatTripDay
import ng.transporter.model.formatWeekday
import ng.transporter.onboarding.OnboardingValidation
import ng.transporter.ui.AppIcon
import ng.transporter.ui.Badge
import ng.transporter.ui.Card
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
import java.time.LocalTime

/** The three tabs of the bottom nav: Home, Trips, Profile. */
enum class DashboardTab(val label: String, val icon: AppIcon) {
    HOME("Home", AppIcon.Home),
    TRIPS("Trips", AppIcon.Trips),
    PROFILE("Profile", AppIcon.Profile),
}

/**
 * Rider dashboard (docs/design/13-screen-with-upcoming-trip.png + Search card.png).
 *
 * Blue header behind the status bar, the full Search card sitting on a white
 * sheet that overlaps the header, then "Your next trip" (only when a booking is
 * still upcoming) and the Drive banner. The Search card is the default: with no
 * upcoming trip the header + Search card is the whole top of the screen.
 * Tapping From/To opens the bolt-style location search (docs/design/HomeP.png).
 */
@Composable
fun RiderDashboardScreen(onDrive: () -> Unit, vm: DashboardViewModel = hiltViewModel()) {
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
                    )
                    DashboardTab.TRIPS -> TripsTab(s, onFindTrip = { tabName = DashboardTab.HOME.name })
                    DashboardTab.PROFILE -> ProfileTab(s, vm::signOut)
                }
            }
            DashboardBottomBar(selected = tab, onSelect = { tabName = it.name })
        }

        val picker = s.picker
        if (picker != null) {
            LocationSearch(
                picker = picker,
                places = s.places,
                loading = s.placesLoading,
                error = s.placesError,
                onQuery = vm::onQueryChange,
                onPick = vm::chooseLocation,
                onDismiss = vm::dismissPicker,
                onRetry = vm::loadPlaces,
            )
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
                Box(
                    Modifier.size(TTouch.min).background(TColor.onPrimary.copy(alpha = 0.16f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(AppIcon.Bell, tint = TColor.onPrimary, modifier = Modifier.size(TSpace.lg))
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(top = TSpace.xs, end = TSpace.xs)
                            .size(TSpace.xs).background(TColor.onPrimary, CircleShape),
                    )
                }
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
            SearchCard(s, vm)
            s.results?.let { SearchResults(it) }
            s.nextTrip?.let { trip -> NextTripSection(trip, onAllTrips = onOpenTrips) }
            DrivingBanner(onDrive)
        }
    }
}

@Composable
private fun SearchCard(s: DashboardState, vm: DashboardViewModel) {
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
                        .clickable { vm.openPicker(LocationField.FROM) }
                        .padding(vertical = TSpace.xs).testTag("search_from"),
                ) {
                    Text("From", style = TText.caption)
                    Text(s.from, style = TText.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(TColor.border))
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(TRadius.button))
                        .clickable { vm.openPicker(LocationField.TO) }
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

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            var dateMenu by remember { mutableStateOf(false) }
            PickerField(
                icon = AppIcon.Calendar,
                label = "Date",
                value = s.date.label,
                expanded = dateMenu,
                onExpandedChange = { dateMenu = it },
                modifier = Modifier.weight(1f),
            ) {
                s.dates.forEachIndexed { i, d ->
                    DropdownMenuItem(text = { Text(d.label) }, onClick = { vm.selectDate(i); dateMenu = false })
                }
            }
            var seatsMenu by remember { mutableStateOf(false) }
            PickerField(
                icon = AppIcon.Seats,
                label = "Seats",
                value = seatLabel(s.seats),
                expanded = seatsMenu,
                onExpandedChange = { seatsMenu = it },
                modifier = Modifier.weight(1f),
            ) {
                (1..4).forEach { n ->
                    DropdownMenuItem(text = { Text(seatLabel(n)) }, onClick = { vm.selectSeats(n); seatsMenu = false })
                }
            }
        }

        PrimaryButton("Search trips", vm::search, loading = s.searching, enabled = s.canSearch, icon = AppIcon.Search)
        ErrorText(s.searchError)
    }
}

@Composable
private fun PickerField(
    icon: AppIcon,
    label: String,
    value: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    menu: @Composable () -> Unit,
) {
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth()
                .background(TColor.surface, RoundedCornerShape(TRadius.button))
                .border(1.dp, TColor.border, RoundedCornerShape(TRadius.button))
                .clickable { onExpandedChange(true) }
                .padding(TSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(icon, tint = TColor.text, modifier = Modifier.size(TSpace.lg))
            Spacer(Modifier.width(TSpace.xs))
            Column(Modifier.weight(1f)) {
                Text(label, style = TText.caption)
                Text(value, style = TText.bodyStrong, maxLines = 1)
            }
            AppIcon(AppIcon.ChevronDown, tint = TColor.textMuted, modifier = Modifier.size(TSpace.md))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { onExpandedChange(false) }) { menu() }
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
private fun SearchResults(results: List<SearchResult>) {
    Column(verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
        Text("Trips", style = TText.bodyStrong)
        if (results.isEmpty()) {
            Text("No trips found for that route yet.", style = TText.body.copy(color = TColor.textMuted))
        } else {
            results.forEach { SearchResultCard(it) }
        }
    }
}

@Composable
private fun SearchResultCard(r: SearchResult) {
    Card {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            Box(
                Modifier.size(TSpace.xl + TSpace.xs).background(TColor.primaryTint, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(AppIcon.Car, tint = TColor.primary, modifier = Modifier.size(TSpace.md))
            }
            Column(Modifier.weight(1f)) {
                Text("${r.board.city} → ${r.alight.city}", style = TText.bodyStrong)
                Text("${formatStopTime(r.board.at)} · ${r.board.name}", style = TText.caption)
                Text("${r.driver.name} · ${r.driver.vehicle}", style = TText.caption, maxLines = 1)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(formatNaira(r.priceKobo), style = TText.bodyStrong.copy(color = TColor.primary))
                Text(if (r.seatsLeft == 1) "1 seat left" else "${r.seatsLeft} seats left", style = TText.caption)
            }
        }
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
        verticalArrangement = Arrangement.spacedBy(TSpace.md),
    ) {
        Text("My trips", style = TText.heading)
        ErrorText(s.error)
        if (s.bookings.isEmpty()) {
            Text("No trips yet. Find a seat on a trip going your way.", style = TText.body.copy(color = TColor.textMuted))
            SecondaryButton("Find a trip", onFindTrip)
        } else {
            s.bookings.forEach { b -> BookingRow(b) }
        }
    }
}

@Composable
private fun BookingRow(b: PassengerBooking) {
    Card {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            Column(Modifier.weight(1f)) {
                Text("${b.board.city} → ${b.alight.city}", style = TText.bodyStrong)
                Text(
                    "${formatTripDay(b.board.at)} · ${formatStopTime(b.board.at)} · ${seatLabel(b.seats)}",
                    style = TText.caption,
                )
            }
            Badge(b.statusLabel, statusTone(b.status))
        }
    }
}

@Composable
private fun ProfileTab(s: DashboardState, onSignOut: () -> Unit) {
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
