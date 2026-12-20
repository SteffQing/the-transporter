package ng.transporter.rider

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import ng.transporter.app.R
import ng.transporter.model.DriverPublishedTrip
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
import kotlin.math.roundToInt

/** The three tabs of the bottom nav: Home, Trips, Profile. */
enum class DashboardTab(val label: String, val icon: AppIcon) {
    HOME("Home", AppIcon.Home),
    TRIPS("Trips", AppIcon.Trips),
    PROFILE("Profile", AppIcon.Profile),
}

private enum class SearchPanel { NONE, DATE, SEATS }

/**
 * Shared rider/driver dashboard. Rider and driver mode-specific sections live here.
 *
 * Blue header behind the status bar, the Search card on a white sheet that
 * overlaps the header, then "Your next trip" (only when a booking is still
 * upcoming) and the Drive banner. Search trips is enabled only when From and
 * To are picked (plus date and seats, which have defaults) and then pushes the
 * trip picker screen. From/To push the map + location search screen.
 */
@Composable
fun DashboardScreen(
    onDrive: () -> Unit,
    onSearch: (TripSearch) -> Unit = {},
    onPickLocation: (LocationField, String) -> Unit = { _, _ -> },
    onPublishTrip: () -> Unit = {},
    onOpenDriverRequests: (String) -> Unit = {},
    vm: DashboardViewModel = hiltViewModel(),
) {
    val s by vm.state.collectAsStateWithLifecycle()
    var tabName by rememberSaveable { mutableStateOf(DashboardTab.HOME.name) }
    val tab = DashboardTab.valueOf(tabName)
    var driverMode by rememberSaveable(s.role) { mutableStateOf(s.isDriver) }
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
                        onPublishTrip = onPublishTrip,
                        onOpenDriverRequests = onOpenDriverRequests,
                        driverMode = driverMode,
                        onSwitchToDriver = { driverMode = !driverMode },
                    )
                    DashboardTab.TRIPS -> if (driverMode) DriverTripsTab(s, onOpenDriverRequests) else TripsTab(s, onFindTrip = { tabName = DashboardTab.HOME.name })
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
    onSearch: (TripSearch) -> Unit,
    onPickLocation: (LocationField, String) -> Unit,
    onPublishTrip: () -> Unit,
    onOpenDriverRequests: (String) -> Unit,
    driverMode: Boolean,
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
                    Text(if (driverMode) "Ready to share a journey?" else "Where to today?", style = TText.heading.copy(color = TColor.onPrimary))
                }
                SteeringWheelButton(
                    driverMode = driverMode,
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
            if (driverMode) {
                DriverWorkspaceSection(s, onPublishTrip, onOpenDriverRequests)
            } else {
                SearchCard(s, vm, onPickLocation, onSearch)
                s.nextTrip?.let { trip -> NextTripSection(trip, onAllTrips = onOpenTrips) }
                DrivingBanner(onDrive)
            }
        }
    }
}

/**
 * Steering wheel where the notification bell used to be. It is an always-
 * available preview switch; driver verification is enforced by publishing APIs.
 */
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
private fun SteeringWheelButton(driverMode: Boolean, onSwitchToDriver: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier.size(TTouch.min).clip(CircleShape)
            .background(TColor.onPrimary.copy(alpha = 0.16f))
            .clickable(interactionSource = interaction, indication = LocalIndication.current, onClick = onSwitchToDriver)
            .pressFeedback(interaction)
            .semantics {
                contentDescription = if (driverMode) "Switch to riding" else "Switch to driving"
            },
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(
            AppIcon.SteeringWheel,
            tint = TColor.onPrimary,
            modifier = Modifier.size(TSpace.lg),
        )
    }
}

/** Popup anchored under its parent field, clamped to the window. */
private class AnchoredBelowProvider(private val gapPx: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val maxX = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
        val x = anchorBounds.left.coerceIn(0, maxX)
        val below = anchorBounds.bottom + gapPx
        val y = if (below + popupContentSize.height <= windowSize.height) {
            below
        } else {
            (anchorBounds.top - gapPx - popupContentSize.height).coerceAtLeast(0)
        }
        return IntOffset(x, y)
    }
}

/**
 * Floating popup for the Date calendar and the Seats stepper (DESIGN.md:
 * popover enters over `base` scaling TMotion.Scale.modal -> 1 with the
 * emphasized curve and fades in; exits with the exit curve at 0.7x; reduced
 * motion = fade `fast`). It overlays the screen instead of taking layout space.
 */
@Composable
private fun SearchPopup(visible: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val reduced = LocalReducedMotion.current
    val transition = remember { MutableTransitionState(false) }
    transition.targetState = visible
    var composed by remember { mutableStateOf(visible) }
    if (visible) composed = true
    if (!composed) return
    val density = LocalDensity.current
    val gapPx = with(density) { TSpace.xs.roundToPx() }
    val provider = remember(gapPx) { AnchoredBelowProvider(gapPx) }
    val exitMs = (TMotion.Duration.base * 0.7f).roundToInt()
    Popup(
        popupPositionProvider = provider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        AnimatedVisibility(
            visibleState = transition,
            enter = if (reduced) {
                fadeIn(tween(durationMillis = TMotion.Duration.fast, easing = Motion.standard))
            } else {
                scaleIn(
                    animationSpec = tween(durationMillis = TMotion.Duration.base, easing = Motion.emphasized),
                    initialScale = TMotion.Scale.modal,
                    transformOrigin = TransformOrigin(0f, 0f),
                ) + fadeIn(tween(durationMillis = TMotion.Duration.base, easing = Motion.standard))
            },
            exit = if (reduced) {
                fadeOut(tween(durationMillis = TMotion.Duration.fast, easing = Motion.exit))
            } else {
                scaleOut(
                    animationSpec = tween(durationMillis = exitMs, easing = Motion.exit),
                    targetScale = TMotion.Scale.modal,
                    transformOrigin = TransformOrigin(0f, 0f),
                ) + fadeOut(tween(durationMillis = exitMs, easing = Motion.exit))
            },
        ) {
            content()
        }
        LaunchedEffect(transition.isIdle, transition.currentState) {
            if (transition.isIdle && !transition.currentState) composed = false
        }
    }
}

/** From/To value that slides + fades when it changes (swapping places, picking). */
@Composable
private fun AnimatedPlaceValue(
    text: String,
    placeholder: String,
    enterFromBelow: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val reduced = LocalReducedMotion.current
    val enterMs = if (reduced) TMotion.Duration.fast else TMotion.Duration.base
    val exitMs = if (reduced) TMotion.Duration.fast else (TMotion.Duration.base * 0.7f).roundToInt()
    AnimatedContent(
        targetState = text,
        transitionSpec = {
            if (reduced) {
                fadeIn(tween(durationMillis = enterMs, easing = Motion.standard)) togetherWith fadeOut(tween(durationMillis = exitMs, easing = Motion.exit))
            } else {
                val direction = if (enterFromBelow) 1 else -1
                (slideInVertically(tween(durationMillis = enterMs, easing = Motion.outExpo)) { it * direction } + fadeIn(tween(durationMillis = enterMs, easing = Motion.standard))) togetherWith
                    (slideOutVertically(tween(durationMillis = exitMs, easing = Motion.exit)) { -it * direction } + fadeOut(tween(durationMillis = exitMs, easing = Motion.exit)))
            }
        },
        label = "placeValue",
        modifier = modifier.fillMaxWidth(),
    ) { value ->
        Text(
            value,
            style = TText.bodyStrong.copy(color = if (!enabled || value == placeholder) TColor.textMuted else TColor.text),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SearchCard(
    s: DashboardState,
    vm: DashboardViewModel,
    onPickLocation: (LocationField, String) -> Unit,
    onSearch: (TripSearch) -> Unit,
) {
    val reduced = LocalReducedMotion.current
    val today = remember { LocalDate.now() }
    var panel by remember { mutableStateOf(SearchPanel.NONE) }
    var swapTurns by remember { mutableStateOf(0) }
    val swapRotation by animateFloatAsState(
        targetValue = if (reduced) 0f else swapTurns * 180f,
        animationSpec = tween(
            durationMillis = if (reduced) TMotion.Duration.reduced else TMotion.Duration.base,
            easing = Motion.outExpo,
        ),
        label = "swapRotation",
    )
    val swapInteraction = remember { MutableInteractionSource() }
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
                    AnimatedPlaceValue(
                        text = s.from.ifEmpty { "Where from?" },
                        placeholder = "Where from?",
                        enterFromBelow = true,
                    )
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(TColor.border))
                // To stays disabled until From has a location.
                val toEnabled = s.from.isNotBlank()
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(TRadius.button))
                        .clickable(enabled = toEnabled) { onPickLocation(LocationField.TO, s.from) }
                        .padding(vertical = TSpace.xs).testTag("search_to"),
                ) {
                    Text("To", style = TText.caption)
                    AnimatedPlaceValue(
                        text = s.to.ifEmpty { "Where are you going?" },
                        placeholder = "Where are you going?",
                        enterFromBelow = false,
                        enabled = toEnabled,
                    )
                }
            }
            Spacer(Modifier.width(TSpace.sm))
            Box(
                Modifier.size(TTouch.min)
                    .clip(CircleShape)
                    .background(if (s.canSwap) TColor.primaryTint else TColor.surface)
                    .border(1.dp, if (s.canSwap) TColor.primary.copy(alpha = 0.3f) else TColor.border, CircleShape)
                    .clickable(
                        interactionSource = swapInteraction,
                        indication = LocalIndication.current,
                        enabled = s.canSwap,
                    ) {
                        if (!reduced) swapTurns += 1
                        vm.swap()
                    }
                    .pressFeedback(swapInteraction, enabled = s.canSwap)
                    .semantics { contentDescription = "Swap from and to" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_swap_rounded),
                    contentDescription = null,
                    tint = if (s.canSwap) TColor.primary else TColor.textMuted,
                    modifier = Modifier.size(TSpace.lg).graphicsLayer { rotationZ = swapRotation },
                )
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            val dateActive = panel == SearchPanel.DATE
            PickerField(
                icon = AppIcon.Calendar,
                label = "Date",
                value = dateLabel(s.date, today),
                active = dateActive,
                onClick = { panel = if (dateActive) SearchPanel.NONE else SearchPanel.DATE },
                onDismiss = { if (dateActive) panel = SearchPanel.NONE },
                modifier = Modifier.weight(1f),
                tag = "date_field",
            ) {
                Box(Modifier.width(TSpace.xl * 9.5f).shadow(TSpace.sm, RoundedCornerShape(TRadius.card), clip = false)) {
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
            val seatsActive = panel == SearchPanel.SEATS
            PickerField(
                icon = AppIcon.Seats,
                label = "Seats",
                value = seatLabel(s.seats),
                active = seatsActive,
                onClick = { panel = if (seatsActive) SearchPanel.NONE else SearchPanel.SEATS },
                onDismiss = { if (seatsActive) panel = SearchPanel.NONE },
                modifier = Modifier.weight(1f),
                tag = "seats_field",
            ) {
                Box(Modifier.width(TSpace.xl * 7f).shadow(TSpace.sm, RoundedCornerShape(TRadius.card), clip = false)) {
                    SeatsStepper(seats = s.seats, onSeats = vm::selectSeats)
                }
            }
        }

        PrimaryButton(
            "Search trips",
            onClick = { onSearch(s.searchQuery()) },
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
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    tag: String,
    popup: @Composable () -> Unit,
) {
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth()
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
        SearchPopup(visible = active, onDismiss = onDismiss) { popup() }
    }
}

/** Seats popup content: − [n seats] +. */
@Composable
private fun SeatsStepper(seats: Int, onSeats: (Int) -> Unit) {
    val reduced = LocalReducedMotion.current
    Row(
        Modifier.fillMaxWidth()
            .background(TColor.surface, RoundedCornerShape(TRadius.card))
            .border(1.dp, TColor.border, RoundedCornerShape(TRadius.card))
            .padding(TSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircleIconButton(AppIcon.Minus, "Remove seat", onClick = { onSeats(seats - 1) }, enabled = seats > 1)
        Spacer(Modifier.weight(1f))
        AnimatedContent(
            targetState = seats,
            transitionSpec = {
                fadeIn(tween(durationMillis = if (reduced) TMotion.Duration.fast else TMotion.Duration.base, easing = Motion.standard)) togetherWith
                    fadeOut(tween(durationMillis = if (reduced) TMotion.Duration.fast else (TMotion.Duration.base * 0.7f).roundToInt(), easing = Motion.exit))
            },
            label = "seatCount",
        ) { n ->
            Text(seatLabel(n), style = TText.bodyStrong)
        }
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
private fun DriverTripsTab(s: DashboardState, onOpenDriverRequests: (String) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = TSpace.screen)
            .padding(top = TSpace.md, bottom = TSpace.lg),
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
