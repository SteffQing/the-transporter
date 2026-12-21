package ng.transporter.rider

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalTime
import ng.transporter.model.DriverPublishedTrip
import ng.transporter.model.PassengerBooking
import ng.transporter.model.formatNaira
import ng.transporter.model.formatRideMonth
import ng.transporter.model.formatRideWhen
import ng.transporter.model.parseStopTime
import ng.transporter.onboarding.OnboardingValidation
import ng.transporter.ui.AppIcon
import ng.transporter.ui.Badge
import ng.transporter.ui.ErrorText
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.ui.Motion
import ng.transporter.ui.PrimaryButton
import ng.transporter.ui.SecondaryButton
import ng.transporter.ui.TColor
import ng.transporter.ui.TMotion
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TType
import ng.transporter.ui.Tone

/** The three tabs of the bottom nav: Home, Trips, Profile. */
enum class DashboardTab(val label: String, val icon: AppIcon, val activeIcon: AppIcon) {
    HOME("Home", AppIcon.Home, AppIcon.HomeFill),
    TRIPS("Trips", AppIcon.Trips, AppIcon.TripsFill),
    PROFILE("Profile", AppIcon.Profile, AppIcon.ProfileFill),
}

/**
 * Shared rider/driver dashboard. Rider and driver mode-specific sections live here.
 *
 * Home is the still 3D scene with the Ride / Drive switch, then a white sheet
 * over it: the search form, the next-trip ticket (only when a booking is still
 * upcoming) and "Trips near you". Find my ride is enabled once From and To are
 * picked and pushes Choose a ride. From/To push the map + location search screen.
 */
@Composable
fun DashboardScreen(
    onDrive: () -> Unit,
    onSearch: (TripSearch) -> Unit = {},
    onPickLocation: (LocationField, String) -> Unit = { _, _ -> },
    onPublishTrip: () -> Unit = {},
    onOpenDriverRequests: (String) -> Unit = {},
    hour: Int = LocalTime.now().hour,
    // A slot, so tests can put the phone in any location state.
    locationAccess: @Composable () -> LocationAccess = { rememberLocationAccess() },
    vm: DashboardViewModel = hiltViewModel(),
) {
    val s by vm.state.collectAsStateWithLifecycle()
    var tabName by rememberSaveable { mutableStateOf(DashboardTab.HOME.name) }
    val tab = DashboardTab.valueOf(tabName)
    var driverMode by rememberSaveable(s.role) { mutableStateOf(s.isDriver) }
    val reduced = LocalReducedMotion.current

    Box(Modifier.fillMaxSize().background(TColor.background)) {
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
            modifier = Modifier.fillMaxSize(),
        ) { current ->
            when (current) {
                DashboardTab.HOME -> HomeTab(
                    s = s,
                    vm = vm,
                    hour = hour,
                    access = locationAccess(),
                    onOpenTrips = { tabName = DashboardTab.TRIPS.name },
                    onSearch = onSearch,
                    onPickLocation = onPickLocation,
                    onPublishTrip = onPublishTrip,
                    onOpenDriverRequests = onOpenDriverRequests,
                    driverMode = driverMode,
                    onDriverMode = { driverMode = it },
                )
                DashboardTab.TRIPS -> if (driverMode) DriverTripsTab(s, onOpenDriverRequests) else TripsTab(s, onFindTrip = { tabName = DashboardTab.HOME.name })
                DashboardTab.PROFILE -> ProfileTab(s, vm::signOut, onBecomeDriver = onDrive)
            }
        }
        DashboardBottomBar(selected = tab, onSelect = { tabName = it.name }, modifier = Modifier.align(Alignment.BottomCenter))
    }
}

/** Room under scrolling content so the floating bar never covers the last item. */
@Composable
private fun Modifier.clearOfBottomBar(): Modifier =
    windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = TSize.bottomBarClearance)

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
    hour: Int,
    access: LocationAccess,
    onOpenTrips: () -> Unit,
    onSearch: (TripSearch) -> Unit,
    onPickLocation: (LocationField, String) -> Unit,
    onPublishTrip: () -> Unit,
    onOpenDriverRequests: (String) -> Unit,
    driverMode: Boolean,
    onDriverMode: (Boolean) -> Unit,
) {
    val first = if (s.userName.isBlank()) "" else OnboardingValidation.firstName(s.userName)
    val greeting = greetingFor(hour)
    val scroll = rememberScrollState()
    var headerHeight by remember { mutableIntStateOf(Int.MAX_VALUE) }
    val pastHeader by remember { derivedStateOf { scroll.value > headerHeight } }
    LaunchedEffect(access.fix, driverMode) {
        if (!driverMode) access.fix?.let(vm::showNearby)
    }
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(-TSize.homeSheetOverlap),
        ) {
            Box(Modifier.onSizeChanged { headerHeight = it.height }) {
                HomeHeader(if (first.isBlank()) greeting else "$greeting, $first", isNight(hour), driverMode, onDriverMode)
            }
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = TRadius.sheet, topEnd = TRadius.sheet))
                    .background(TColor.background)
                    .padding(horizontal = TSpace.md)
                    .padding(top = TSpace.md)
                    .clearOfBottomBar(),
                verticalArrangement = Arrangement.spacedBy(TSpace.lg),
            ) {
                if (s.error != null) ErrorText(s.error)
                if (driverMode) {
                    DriverWorkspaceSection(s, onPublishTrip, onOpenDriverRequests)
                } else {
                    RideForm(
                        s = s,
                        toPlaceholder = "Where are you going?",
                        seatsTitle = "How many of you?",
                        seatsLabel = "Seats",
                        maxSeats = MAX_BOOKING_SEATS,
                        submit = "Find my ride",
                        submitIcon = AppIcon.Search,
                        actions = RideFormActions(
                            onPickLocation = onPickLocation,
                            onSwap = vm::swap,
                            onDate = { vm.selectDate(it) },
                            onSeats = vm::selectSeats,
                            onSubmit = { onSearch(s.searchQuery()) },
                        ),
                    )
                    s.nextTrip?.let { trip ->
                        Column(verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                            SectionTitle("Your next trip", link = "All trips", onLink = onOpenTrips)
                            NextTripTicket(trip)
                        }
                    }
                    NearbySection(
                        nearby = s.nearby,
                        access = access,
                        onRetry = vm::retryNearby,
                        onLookFurther = vm::lookFurther,
                        onChoose = { onSearch(vm.chooseNearby(it)) },
                    )
                }
            }
        }
        // Once the scene has scrolled away, keep the clock and battery readable.
        if (pastHeader) {
            Box(Modifier.fillMaxWidth().background(TColor.background).windowInsetsPadding(WindowInsets.statusBars))
        }
    }
}

@Composable
private fun DriverWorkspaceSection(s: DashboardState, onPublishTrip: () -> Unit, onOpenDriverRequests: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(TSpace.md)) {
        Text("Your driver workspace", style = TText.heading)
        if (!s.isDriver) {
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(TRadius.card))
                    .background(TColor.primaryTint)
                    .padding(TSpace.md),
                verticalArrangement = Arrangement.spacedBy(TSpace.xs),
            ) {
                Text("PREVIEW MODE", style = TText.caption.copy(color = TColor.primary))
                Text("You're viewing the driver home.", style = TText.bodyStrong)
                Text(
                    "You can explore this side of Transporter. Driver verification is still required before you can publish a journey or manage passengers.",
                    style = TText.body.copy(color = TColor.textMuted),
                )
            }
        }

        val published = s.driverTrips.firstOrNull { it.status == "published" || it.status == "in_progress" }
        if (published == null) {
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(TRadius.card))
                    .border(1.dp, TColor.border, RoundedCornerShape(TRadius.card))
                    .padding(TSpace.md),
                verticalArrangement = Arrangement.spacedBy(TSpace.xs),
            ) {
                Text("No published journey yet", style = TText.bodyStrong)
                Text(
                    if (s.isDriver) "Your next planned journey will appear here."
                    else "A driver's published journey will appear here once one is available.",
                    style = TText.body.copy(color = TColor.textMuted),
                )
            }
        } else {
            PublishedJourneyCard(published, onClick = { onOpenDriverRequests(published.id) })
        }

        PrimaryButton(
            if (s.isDriver) "Publish a journey" else "Preview publishing flow",
            onClick = onPublishTrip,
        )
    }
}

@Composable
private fun PublishedJourneyCard(trip: DriverPublishedTrip, onClick: (() -> Unit)? = null) {
    val from = trip.origin?.name.orEmpty()
    val to = trip.destination?.name.orEmpty()
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(TRadius.card))
            .background(TColor.surface)
            .border(1.dp, TColor.border, RoundedCornerShape(TRadius.card))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(TSpace.md),
        verticalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Your published trip", style = TText.bodyStrong, modifier = Modifier.weight(1f))
            Badge(if (trip.status == "in_progress") "In progress" else "Published", if (trip.status == "in_progress") Tone.Success else Tone.Primary)
        }
        Text("$from  →  $to", style = TText.lead)
        Text(formatRideWhen(trip.departureAt), style = TText.caption.copy(color = TColor.textMuted))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${trip.seatsConfirmed} / ${trip.seatsTotal} seats confirmed", style = TText.body)
            if (trip.pendingRequests > 0) {
                Text("${trip.pendingRequests} pending requests", style = TText.bodyStrong.copy(color = TColor.primary))
            }
        }
        Text(formatNaira(trip.contributionKobo) + " per seat", style = TText.bodyStrong)
    }
}

@Composable
private fun TripsTab(s: DashboardState, onFindTrip: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = TSpace.screen)
            .padding(top = TSpace.md)
            .clearOfBottomBar(),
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
private fun DriverTripsTab(s: DashboardState, onOpenDriverRequests: (String) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = TSpace.screen)
            .padding(top = TSpace.md)
            .clearOfBottomBar(),
        verticalArrangement = Arrangement.spacedBy(TSpace.md),
    ) {
        Text("Your published trips", style = TText.heading)
        if (s.driverTrips.isEmpty()) {
            Text(
                if (s.isDriver) "You haven't published a journey yet."
                else "This is a preview. Published journeys will appear here when you're using a driver account.",
                style = TText.body.copy(color = TColor.textMuted),
            )
        } else {
            s.driverTrips.forEach { trip -> PublishedJourneyCard(trip, onClick = { onOpenDriverRequests(trip.id) }) }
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
            .padding(top = TSpace.md)
            .clearOfBottomBar(),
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

/** Three tabs on a white pill that floats over the content. */
@Composable
private fun DashboardBottomBar(selected: DashboardTab, onSelect: (DashboardTab) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(TRadius.sheet)
    Row(
        modifier.windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = TSpace.md).padding(bottom = TSpace.sm)
            .fillMaxWidth()
            .shadow(TSize.shadowLarge, shape)
            .background(TColor.background, shape)
            .heightIn(min = TSize.bottomBarHeight)
            .padding(TSpace.xxs)
            .selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DashboardTab.entries.forEach { t -> BottomBarItem(t, t == selected, Modifier.weight(1f)) { onSelect(t) } }
    }
}

@Composable
private fun BottomBarItem(tab: DashboardTab, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val reduced = LocalReducedMotion.current
    val hop = remember { Animatable(1f) }
    LaunchedEffect(active) {
        if (active && !reduced) {
            hop.animateTo(TMotion.Scale.hop, tween(TMotion.Duration.instant, easing = Motion.outQuad))
            hop.animateTo(1f, Motion.playful())
        }
    }
    val tint = if (active) TColor.primary else TColor.textMuted
    Column(
        modifier.clip(RoundedCornerShape(TRadius.sheet - TSpace.xxs))
            .background(if (active) TColor.skyTint else TColor.background)
            .selectable(selected = active, role = Role.Tab, onClick = onClick)
            .heightIn(min = TSize.bottomBarHeight - TSpace.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        AppIcon(
            if (active) tab.activeIcon else tab.icon,
            tint = tint,
            modifier = Modifier.size(TSize.navIcon).graphicsLayer { scaleX = hop.value; scaleY = hop.value },
        )
        Text(
            tab.label,
            style = TText.caption.copy(color = tint, fontWeight = if (active) TType.bodyStrong.weight else null),
            maxLines = 1,
        )
    }
}
