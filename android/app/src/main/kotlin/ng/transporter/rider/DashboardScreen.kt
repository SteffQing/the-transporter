package ng.transporter.rider

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import ng.transporter.account.PhotoActions
import ng.transporter.account.PhotoState
import ng.transporter.account.PhotoViewModel
import ng.transporter.onboarding.OnboardingValidation
import ng.transporter.onboarding.Routes
import ng.transporter.ui.AppIcon
import ng.transporter.ui.ErrorText
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.ui.Motion
import ng.transporter.ui.StatusBarIcons
import ng.transporter.ui.TColor
import ng.transporter.ui.TMotion
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TType

/** What the photo sheet sees when there is nothing to do the work. */
private val NO_PHOTO_WORK: StateFlow<PhotoState> = MutableStateFlow(PhotoState())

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
    onPickLocation: (LocationField, Boolean) -> Unit = { _, _ -> },
    onPublishTrip: (TripSearch) -> Unit = {},
    onOpenDriverRequests: (String) -> Unit = {},
    onOpenRoad: (String) -> Unit = {},
    // Screens that belong to the account: papers, bank details, money history.
    onOpenRoute: (String) -> Unit = {},
    /** They finished signing up a moment ago. */
    joined: Boolean = false,
    hour: Int = LocalTime.now().hour,
    // A slot, so tests can put the phone in any location state.
    locationAccess: @Composable () -> LocationAccess = { rememberLocationAccess() },
    vm: DashboardViewModel = hiltViewModel(),
    /** Sets and removes the profile photo; without it the photo sheet does nothing. */
    photo: PhotoViewModel? = null,
) {
    val s by vm.state.collectAsStateWithLifecycle()
    val photoState by (photo?.state ?: NO_PHOTO_WORK).collectAsStateWithLifecycle()
    // A saved photo shows on Profile at once.
    LaunchedEffect(photo, vm) { photo?.changed?.collect { vm.photoChanged(it.photo) } }
    var tabName by rememberSaveable { mutableStateOf(DashboardTab.HOME.name) }
    val tab = DashboardTab.valueOf(tabName)
    var driverMode by rememberSaveable(s.role, s.isDriver) { mutableStateOf(s.isDriver) }
    val reduced = LocalReducedMotion.current
    val openRoad by rememberUpdatedState(onOpenRoad)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        vm.refreshPapers()
        vm.refreshMoney()
        vm.refreshUnread()
    }
    LaunchedEffect(vm) { vm.openTrip.collect { openRoad(it) } }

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
                    onOpenRoad = onOpenRoad,
                    onDrive = onDrive,
                    onOpenRoute = onOpenRoute,
                    joined = joined,
                    driverMode = driverMode,
                    onDriverMode = { driverMode = it },
                )
                DashboardTab.TRIPS -> if (driverMode) {
                    MyDrives(
                        s,
                        onPublish = { tabName = DashboardTab.HOME.name },
                        onBecomeDriver = onDrive,
                        onManage = onOpenDriverRequests,
                        onOpenRoad = onOpenRoad,
                        onPublishAgain = { onPublishTrip(s.publishAgain(it)) },
                        onRetry = { vm.load() },
                    )
                } else {
                    MyRides(
                        s,
                        onFindRide = { tabName = DashboardTab.HOME.name },
                        onBookAgain = { vm.bookAgain(it); tabName = DashboardTab.HOME.name },
                        onOpenBooking = { onOpenRoute(Routes.booking(it)) },
                        onRetry = { vm.load() },
                    )
                }
                DashboardTab.PROFILE -> ProfileTab(
                    s, onBecomeDriver = onDrive, onOpenRoute = onOpenRoute,
                    photo = PhotoActions(
                        busy = photoState.busy,
                        error = photoState.error,
                        onPicked = { photo?.setPhoto(it) },
                        onRemove = { photo?.removePhoto() },
                        onClear = { photo?.clearError() },
                    ),
                )
            }
        }
        DashboardBottomBar(
            selected = tab,
            onSelect = {
                // Payment windows and answers move on while the app sits open.
                if (it == DashboardTab.TRIPS && it != tab) vm.load()
                tabName = it.name
            },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

/** Room under scrolling content so the floating bar never covers the last item. */
@Composable
internal fun Modifier.clearOfBottomBar(): Modifier =
    windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = TSize.bottomBarClearance)

private fun greetingFor(hour: Int): String = when (hour) {
    in 0..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    else -> "Good evening"
}

@Composable
private fun HomeTab(
    s: DashboardState,
    vm: DashboardViewModel,
    hour: Int,
    access: LocationAccess,
    onOpenTrips: () -> Unit,
    onSearch: (TripSearch) -> Unit,
    onPickLocation: (LocationField, Boolean) -> Unit,
    onPublishTrip: (TripSearch) -> Unit,
    onOpenDriverRequests: (String) -> Unit,
    onOpenRoad: (String) -> Unit,
    onDrive: () -> Unit,
    onOpenRoute: (String) -> Unit,
    joined: Boolean,
    driverMode: Boolean,
    onDriverMode: (Boolean) -> Unit,
) {
    val first = if (s.userName.isBlank()) "" else OnboardingValidation.firstName(s.userName)
    val greeting = if (joined) "Welcome" else greetingFor(hour)
    val scroll = rememberScrollState()
    var headerHeight by remember { mutableIntStateOf(Int.MAX_VALUE) }
    val pastHeader by remember { derivedStateOf { scroll.value > headerHeight } }
    LaunchedEffect(access.fix, driverMode) {
        if (!driverMode) access.fix?.let(vm::showNearby)
    }
    StatusBarIcons(light = isNight(hour) && !pastHeader)
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(-TSize.homeSheetOverlap),
        ) {
            Box(Modifier.onSizeChanged { headerHeight = it.height }) {
                HomeHeader(if (first.isBlank()) greeting else "$greeting, $first", isNight(hour), driverMode, onDriverMode, if (joined) "Where to first?" else "Where to today?", canDrive = s.isDriver, unread = s.unread, onBell = { onOpenRoute(Routes.NOTIFICATIONS) })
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
                    DriverHome(s, vm, access, onPickLocation, onPublishTrip, onOpenDriverRequests, onOpenRoad, onDrive, onOpenRoute)
                } else {
                    RideForm(
                        s = s,
                        toPlaceholder = "Where are you going?",
                        seatsTitle = "How many of you?",
                        seatsLabel = "Seats",
                        seats = s.seats,
                        maxSeats = MAX_BOOKING_SEATS,
                        submit = "Find my ride",
                        submitIcon = AppIcon.Search,
                        actions = RideFormActions(
                            onPickLocation = { onPickLocation(it, false) },
                            onHopped = vm::hopped,
                            onSwap = vm::swap,
                            onDate = { vm.selectDate(it) },
                            onSeats = vm::selectSeats,
                            onSubmit = { onSearch(s.searchQuery()) },
                        ),
                    )
                    s.nextTrip?.let { trip ->
                        Column(verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                            SectionTitle("Your next trip", link = "All trips", onLink = onOpenTrips)
                            NextTripTicket(trip) { onOpenRoute(Routes.booking(trip.id)) }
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
