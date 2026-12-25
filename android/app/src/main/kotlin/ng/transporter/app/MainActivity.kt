package ng.transporter.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.core.view.WindowCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dagger.hilt.android.AndroidEntryPoint
import ng.transporter.account.AccountDetailsScreen
import ng.transporter.account.EmailScreen
import ng.transporter.account.EmergencyNumbersScreen
import ng.transporter.account.NotificationsScreen
import ng.transporter.account.PasskeysScreen
import ng.transporter.account.PaymentScreen
import ng.transporter.account.SafetyScreen
import ng.transporter.account.SettingsScreen
import ng.transporter.account.VehicleScreen
import ng.transporter.account.VehicleViewModel
import ng.transporter.account.SupportScreen
import ng.transporter.account.SupportViewModel
import ng.transporter.account.TrustedContactsScreen
import ng.transporter.account.TrustedContactsViewModel
import ng.transporter.booking.BookingScreen
import ng.transporter.booking.RideDetailsScreen
import ng.transporter.driver.DriverTripScreen
import ng.transporter.driver.DriverPublishRouteScreen
import ng.transporter.driver.DriverRequestsScreen
import ng.transporter.driver.LocationService
import ng.transporter.money.BankAccountScreen
import ng.transporter.money.MoneyHistoryScreen
import ng.transporter.network.MapChoice
import ng.transporter.network.RealtimeClient
import ng.transporter.network.SessionState
import ng.transporter.network.SessionStore
import ng.transporter.onboarding.CodeScreen
import ng.transporter.onboarding.CreateAccountScreen
import ng.transporter.onboarding.DriverIdScreen
import ng.transporter.onboarding.IntroScreen
import ng.transporter.onboarding.LoginScreen
import ng.transporter.onboarding.OnboardingDraft
import ng.transporter.onboarding.PasskeyOfferScreen
import ng.transporter.onboarding.PrivacyScreen
import ng.transporter.onboarding.Routes
import ng.transporter.onboarding.SplashScreen
import ng.transporter.onboarding.WelcomeScreen
import ng.transporter.onboarding.YourCarScreen
import ng.transporter.papers.LicenceScreen
import ng.transporter.papers.NinScreen
import ng.transporter.papers.VehiclePapersScreen
import ng.transporter.push.AskToNotify
import ng.transporter.push.PushRegistrar
import ng.transporter.push.routeFor
import ng.transporter.rider.DashboardViewModel
import ng.transporter.rider.LocationField
import ng.transporter.rider.LocationSearchScreen
import ng.transporter.rider.DashboardScreen
import ng.transporter.rider.PaperStatus
import ng.transporter.rider.SearchResultsScreen
import ng.transporter.ui.LocalMapChoice
import ng.transporter.ui.LocalPhotos
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.ui.Motion
import ng.transporter.ui.Photos
import ng.transporter.ui.TMotion
import ng.transporter.ui.TransporterTheme
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var sessions: SessionStore
    @Inject lateinit var realtime: RealtimeClient
    @Inject lateinit var draft: OnboardingDraft
    @Inject lateinit var push: PushRegistrar
    @Inject lateinit var photos: Photos
    @Inject lateinit var mapChoice: MapChoice

    /** Where a tapped notification leads, until the app has gone there. */
    private var tapped by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Turning the phone recreates the screen with the same intent: that is not a new tap.
        if (savedInstanceState == null) tapped = routeIn(intent)
        setContent {
            TransporterTheme {
                // No padding here: every screen paints its own full-screen background
                // (so the splash blue reaches behind the status bar and cutout) and
                // applies WindowInsets.safeDrawing to its content.
                CompositionLocalProvider(LocalPhotos provides photos, LocalMapChoice provides mapChoice) {
                    Surface(Modifier.fillMaxSize()) {
                        AppNavHost(sessions, realtime, draft, push, tapped) { tapped = null }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        routeIn(intent)?.let { tapped = it }
    }

    private fun routeIn(intent: Intent?): String? =
        intent?.extras?.let { routeFor(it.getString("type"), it.getString("booking_id"), it.getString("trip_id")) }

    override fun onStart() {
        super.onStart()
        realtime.start()
        // Asks which map to show now (app start, or back from the background), then every 5 minutes.
        mapChoice.start()
    }

    override fun onStop() {
        super.onStop()
        mapChoice.stop()
        // While a driver is online, LocationService keeps the socket open for offers.
        if (!LocationService.running) realtime.stop()
    }
}

/**
 * One navigation graph for the whole app.
 *
 * Splash -> first launch: intro (ride or drive) -> create account -> email code -> [passkey offer]
 *              -> drivers: ID check -> your car -> the car drives off -> Home
 *        -> returning, signed out: login (passkey first, email code fallback)
 *        -> signed in: shared dashboard, with rider/driver mode sections
 */
@Composable
private fun AppNavHost(
    sessions: SessionStore,
    realtime: RealtimeClient,
    draft: OnboardingDraft,
    push: PushRegistrar,
    tapped: String?,
    onOpened: () -> Unit,
) {
    val state by sessions.state.collectAsState(initial = SessionState.Loading)
    val ready = state as? SessionState.Ready
    val nav = rememberNavController()
    val context = LocalContext.current

    // White system bar icons on the blue splash, dark icons everywhere else.
    val view = LocalView.current
    val backStackEntry by nav.currentBackStackEntryAsState()
    val onSplash = backStackEntry?.destination?.route == Routes.SPLASH || backStackEntry == null
    // Only when it changes: a screen with a dark top (night home, on the road) sets its own icons.
    LaunchedEffect(onSplash) {
        val window = view.context.findActivity()?.window ?: return@LaunchedEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !onSplash
            isAppearanceLightNavigationBars = !onSplash
        }
    }

    LaunchedEffect(ready?.session?.userId) { if (ready?.session != null) push.register() }

    // A tapped notification opens over Home, so Back leads there. Signed out, it waits for sign in.
    val signedIn = ready?.session != null
    val homeIsUp = signedIn && backStackEntry != null && runCatching { nav.getBackStackEntry(Routes.RIDER_HOME) }.isSuccess
    LaunchedEffect(tapped, homeIsUp) {
        if (tapped != null && homeIsUp) {
            nav.navigate(tapped) { popUpTo(Routes.RIDER_HOME) }
            onOpened()
        }
    }

    // Session cleared while in the signed-in area (refresh failed / signed out): back to Login.
    LaunchedEffect(ready?.session) {
        val route = nav.currentDestination?.route ?: return@LaunchedEffect
        val inSignedInArea = route.startsWith("rider/") || route.startsWith("account/") || route == Routes.DRIVER_HOME || route == Routes.DRIVER_TRIP_PATTERN
        if (ready != null && ready.session == null && inSignedInArea) {
            nav.navigate(Routes.LOGIN) { popUpTo(0) }
        }
    }

    // Route transitions (DESIGN.md §3.5): push enters from the right over slow/standard
    // while the outgoing screen drifts 30% left and dims to 0.96 opacity. Pop reverses
    // it in 0.7x the time. Reduced motion is an opacity-only fade at `fast`.
    val reduced = LocalReducedMotion.current
    val pushSlide = tween<IntOffset>(durationMillis = TMotion.Duration.slow, easing = Motion.standard)
    val popSlide = tween<IntOffset>(durationMillis = (TMotion.Duration.slow * 0.7f).toInt(), easing = Motion.standard)
    val pushFade = tween<Float>(durationMillis = TMotion.Duration.slow, easing = Motion.standard)
    val popFade = tween<Float>(durationMillis = (TMotion.Duration.slow * 0.7f).toInt(), easing = Motion.standard)
    val reducedFade = tween<Float>(durationMillis = TMotion.Duration.fast, easing = Motion.standard)
    val roadFade = tween<Float>(durationMillis = TMotion.Duration.base, easing = Motion.standard)
    val pushEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
        when {
            reduced -> fadeIn(reducedFade)
            fromSplash() -> EnterTransition.None // the splash has already drawn what comes next
            targetState.destination.route == Routes.RIDER_HOME && initialState.destination.route == Routes.WELCOME ->
                slideInVertically(pushSlide) { it / 3 } + fadeIn(pushFade)
            alongTheRoad() || initialState.destination.route == Routes.SPLASH -> fadeIn(roadFade)
            else -> slideInHorizontally(pushSlide) { it }
        }
    }
    val pushExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
        if (reduced) {
            fadeOut(reducedFade)
        } else if (alongTheRoad() || initialState.destination.route in Routes.ON_THE_ROAD) {
            // Stays put underneath while the next one appears over it.
            fadeOut(roadFade, targetAlpha = 0.99f)
        } else {
            slideOutHorizontally(pushSlide) { -(it * 0.3f).toInt() } + fadeOut(pushFade, targetAlpha = 0.96f)
        }
    }
    val popEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
        if (reduced) {
            fadeIn(reducedFade)
        } else if (alongTheRoad()) {
            EnterTransition.None
        } else {
            slideInHorizontally(popSlide) { -(it * 0.3f).toInt() } + fadeIn(popFade, initialAlpha = 0.96f)
        }
    }
    val popExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
        if (reduced) fadeOut(reducedFade) else if (alongTheRoad()) fadeOut(roadFade) else slideOutHorizontally(popSlide) { it }
    }

    NavHost(
        navController = nav,
        startDestination = Routes.SPLASH,
        enterTransition = pushEnter,
        exitTransition = pushExit,
        popEnterTransition = popEnter,
        popExitTransition = popExit,
    ) {
        composable(Routes.SPLASH) {
            SplashScreen(onFinished = { route ->
                nav.navigate(route) { popUpTo(Routes.SPLASH) { inclusive = true } }
            })
        }

        // ---- intro + intro carousel ----
        composable(
            Routes.INTRO_PATTERN,
            arguments = listOf(navArgument("page") { type = NavType.IntType; defaultValue = 0 }),
        ) {
            IntroScreen(
                onLogin = { nav.navigate(Routes.LOGIN) { popUpTo(0) } },
                onSignup = { nav.navigate(Routes.SIGNUP) },
            )
        }

        // ---- auth ----
        composable(Routes.LOGIN) {
            LoginScreen(
                // The code screen keeps this one behind it, so "Change email" has somewhere to go.
                onNavigate = { route ->
                    if (route == Routes.code(Routes.MODE_LOGIN)) nav.navigate(route) else nav.navigate(route) { popUpTo(0) }
                },
                onCreateAccount = { nav.navigate(Routes.SIGNUP) },
            )
        }
        composable(Routes.SIGNUP) {
            CreateAccountScreen(
                onBack = { nav.popBackStack() },
                onPrivacy = { nav.navigate(Routes.PRIVACY) },
                onSent = { nav.navigate(Routes.code(Routes.MODE_SIGNUP)) },
            )
        }
        composable(Routes.PRIVACY) {
            PrivacyScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.CODE_PATTERN) { entry ->
            CodeScreen(
                mode = entry.arguments?.getString("mode").orEmpty(),
                onNavigate = { route -> nav.navigate(route) { popUpTo(0) } },
                onBack = { nav.popBackStack() },
            )
        }
        composable(Routes.PASSKEY_OFFER_PATTERN) {
            PasskeyOfferScreen(onNavigate = { route -> nav.navigate(route) { popUpTo(0) } })
        }

        // ---- role-specific endings ----
        composable(Routes.WELCOME) {
            WelcomeScreen(onHome = {
                draft.markJoined()
                nav.navigate(Routes.RIDER_HOME) { popUpTo(0) }
            })
        }
        composable(Routes.DRIVER_ID) {
            DriverIdScreen(
                onContinue = { nav.navigate(Routes.DRIVER_CAR) },
                onDoLater = { nav.navigate(Routes.DRIVER_CAR) },
                onOpenUrl = { url ->
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                },
                onUpload = { nav.navigate(Routes.DRIVER_NIN) },
            )
        }
        composable(Routes.DRIVER_CAR) {
            YourCarScreen(onDone = { nav.navigate(Routes.WELCOME) { popUpTo(0) } })
        }

        // Driver setup for an existing signed-in rider (from the dashboard).
        // "Do it later" returns to the dashboard.
        composable(Routes.DRIVER_SETUP_ID) {
            DriverIdScreen(
                onContinue = { nav.navigate(Routes.DRIVER_SETUP_CAR) },
                onDoLater = { nav.popBackStack() },
                onOpenUrl = { url ->
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                },
                onUpload = { nav.navigate(Routes.DRIVER_NIN) },
            )
        }
        composable(Routes.DRIVER_SETUP_CAR) {
            YourCarScreen(onDone = { nav.navigate(Routes.DRIVER_HOME) { popUpTo(0) } })
        }

        // ---- dashboard area ----
        composable(Routes.RIDER_HOME) {
            val vm: DashboardViewModel = hiltViewModel()
            val joined = rememberSaveable { draft.takeJoined() }
            // The location service outlives the on-the-road screen; stop it once no trip is
            // running (the system can end a trip while the driver is elsewhere).
            val home by vm.state.collectAsState()
            LaunchedEffect(home.driverTrips) {
                if (home.driverTrips.isNotEmpty() && home.driverTrips.none { it.status == "in_progress" }) LocationService.stop(context)
            }
            // A driver with a trip out there is waiting for requests.
            if (home.driverTrips.any { it.status == "published" }) AskToNotify()
            DashboardScreen(
                // Someone whose ID is already verified isn't asked for it again.
                onDrive = { nav.navigate(Routes.becomeDriver(vm.state.value.idStatus == PaperStatus.DONE)) },
                onSearch = { q ->
                    nav.navigate(Routes.riderSearch(q.from, q.to, q.date, q.seats, q.fromLat, q.fromLng, q.toLat, q.toLng))
                },
                onPickLocation = { field, drive ->
                    val h = vm.state.value
                    nav.navigate(Routes.places(field.name, h.from, h.fromLat, h.fromLng, h.to, h.toLat, h.toLng, drive))
                },
                onPublishTrip = { q ->
                    val (fromLat, fromLng) = q.fromLat to q.fromLng
                    val (toLat, toLng) = q.toLat to q.toLng
                    nav.navigate(
                        if (fromLat != null && fromLng != null && toLat != null && toLng != null) {
                            Routes.driverPublishRoute(q.from, q.to, fromLat, fromLng, toLat, toLng, q.date, q.seats)
                        } else {
                            // A place without a position has to be picked on the map first.
                            Routes.places(
                                if (fromLat == null) LocationField.FROM.name else LocationField.TO.name,
                                q.from, fromLat, fromLng, q.to, toLat, toLng, drive = true,
                            )
                        },
                    )
                },
                onOpenRoad = { id -> nav.navigate(Routes.driverTrip(id)) },
                onOpenDriverRequests = { id -> nav.navigate(Routes.driverRequests(id)) },
                onOpenRoute = { nav.navigate(it) },
                joined = joined,
                vm = vm,
            )
        }
        composable(
            Routes.DRIVER_REQUESTS_PATTERN,
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) {
            val homeEntry = nav.getBackStackEntry(Routes.RIDER_HOME)
            val dashboardVm: DashboardViewModel = hiltViewModel(homeEntry)
            DriverRequestsScreen(onBack = {
                dashboardVm.load()
                nav.popBackStack()
            })
        }
        composable(
            Routes.DRIVER_PUBLISH_ROUTE_PATTERN,
            arguments = listOf(
                navArgument("from") { type = NavType.StringType; defaultValue = "" },
                navArgument("to") { type = NavType.StringType; defaultValue = "" },
                navArgument("fromLat") { type = NavType.StringType; defaultValue = "0" },
                navArgument("fromLng") { type = NavType.StringType; defaultValue = "0" },
                navArgument("toLat") { type = NavType.StringType; defaultValue = "0" },
                navArgument("toLng") { type = NavType.StringType; defaultValue = "0" },
                navArgument("date") { type = NavType.StringType; defaultValue = "" },
                navArgument("seats") { type = NavType.IntType; defaultValue = 0 },
            ),
        ) {
            val homeEntry = nav.getBackStackEntry(Routes.RIDER_HOME)
            val dashboardVm: DashboardViewModel = hiltViewModel(homeEntry)
            DriverPublishRouteScreen(
                onBack = { nav.popBackStack() },
                onPublished = {
                    dashboardVm.load()
                    nav.popBackStack(Routes.RIDER_HOME, inclusive = false)
                },
            )
        }

        composable(
            Routes.PLACES_PATTERN,
            arguments = listOf("from", "fromLat", "fromLng", "to", "toLat", "toLng", "drive")
                .map { navArgument(it) { type = NavType.StringType; defaultValue = "" } },
        ) {
            val homeEntry = nav.getBackStackEntry(Routes.RIDER_HOME)
            val dashboardVm: DashboardViewModel = hiltViewModel(homeEntry)
            LocationSearchScreen(
                onBack = { nav.popBackStack() },
                onPicked = {
                    dashboardVm.routePicked(it)
                    nav.popBackStack()
                },
            )
        }
        composable(
            Routes.RIDER_SEARCH_PATTERN,
            arguments = listOf(
                navArgument("from") { type = NavType.StringType; defaultValue = "" },
                navArgument("to") { type = NavType.StringType; defaultValue = "" },
                navArgument("date") { type = NavType.StringType; defaultValue = "" },
                navArgument("seats") { type = NavType.IntType; defaultValue = 1 },
                navArgument("fromLat") { type = NavType.StringType; defaultValue = "" },
                navArgument("fromLng") { type = NavType.StringType; defaultValue = "" },
                navArgument("toLat") { type = NavType.StringType; defaultValue = "" },
                navArgument("toLng") { type = NavType.StringType; defaultValue = "" },
            ),
        ) {
            SearchResultsScreen(
                onBack = { nav.popBackStack() },
                onChoose = { ride, seats, walk ->
                    nav.navigate(
                        Routes.ride(
                            ride.tripId, ride.board.distanceFromStartM, ride.alight.distanceFromStartM,
                            ride.board.name.ifBlank { ride.board.city }, ride.alight.name.ifBlank { ride.alight.city }, seats,
                            walk.toPickupM, walk.fromDropoffM,
                        ),
                    )
                },
            )
        }
        // ---- booking ----
        composable(
            Routes.RIDE_PATTERN,
            arguments = listOf(
                navArgument("id") { type = NavType.StringType },
                navArgument("boardM") { type = NavType.IntType; defaultValue = 0 },
                navArgument("alightM") { type = NavType.IntType; defaultValue = 0 },
                navArgument("board") { type = NavType.StringType; defaultValue = "" },
                navArgument("alight") { type = NavType.StringType; defaultValue = "" },
                navArgument("seats") { type = NavType.IntType; defaultValue = 1 },
                navArgument("walkTo") { type = NavType.IntType; defaultValue = -1 },
                navArgument("walkFrom") { type = NavType.IntType; defaultValue = -1 },
            ),
        ) {
            RideDetailsScreen(
                onBack = { nav.popBackStack() },
                // Back from the booking goes home, never to a ride that is already asked for.
                onBooked = { id -> nav.navigate(Routes.booking(id)) { popUpTo(Routes.RIDER_HOME) } },
            )
        }
        composable(Routes.BOOKING_PATTERN, arguments = listOf(navArgument("id") { type = NavType.StringType })) {
            val homeEntry = nav.getBackStackEntry(Routes.RIDER_HOME)
            val dashboardVm: DashboardViewModel = hiltViewModel(homeEntry)
            val toHome: () -> Unit = {
                dashboardVm.load()
                nav.popBackStack(Routes.RIDER_HOME, inclusive = false)
            }
            BackHandler(onBack = toHome)
            AskToNotify()
            BookingScreen(
                onBack = toHome,
                onHome = toHome,
                onOpenMoney = { nav.navigate(Routes.MONEY_HISTORY) },
                onAskAgain = { b ->
                    nav.navigate(Routes.ride(b.tripId, b.boardM, b.alightM, b.board.name, b.alight.name, b.seats)) {
                        popUpTo(Routes.RIDER_HOME)
                    }
                },
            )
        }
        // ---- papers and money ----
        composable(Routes.DRIVER_IDENTITY) {
            DriverIdScreen(
                onContinue = { nav.popBackStack() },
                onDoLater = { nav.popBackStack() },
                onOpenUrl = { url ->
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                },
                onUpload = { nav.navigate(Routes.DRIVER_NIN) },
            )
        }
        composable(Routes.ACCOUNT_DETAILS) {
            val dashboardVm: DashboardViewModel = hiltViewModel(nav.getBackStackEntry(Routes.RIDER_HOME))
            val back: () -> Unit = {
                dashboardVm.load() // the name and phone may have changed
                nav.popBackStack()
            }
            BackHandler(onBack = back)
            AccountDetailsScreen(onBack = back)
        }
        composable(Routes.ACCOUNT_PAYMENT) {
            val dashboardVm: DashboardViewModel = hiltViewModel(nav.getBackStackEntry(Routes.RIDER_HOME))
            val home by dashboardVm.state.collectAsState()
            LaunchedEffect(Unit) { dashboardVm.refreshMoney() }
            PaymentScreen(home.readyKobo, onBack = { nav.popBackStack() }, onOpenRoute = { nav.navigate(it) })
        }
        composable(Routes.NOTIFICATIONS) {
            NotificationsScreen(onBack = { nav.popBackStack() }, onOpenRoute = { nav.navigate(it) })
        }
        composable(Routes.ACCOUNT_SUPPORT) {
            val dashboardVm: DashboardViewModel = hiltViewModel(nav.getBackStackEntry(Routes.RIDER_HOME))
            val home by dashboardVm.state.collectAsState()
            SupportScreen(onBack = { nav.popBackStack() }, nextRide = home.nextTrip)
        }
        composable(Routes.TRUSTED_CONTACTS) { TrustedContactsScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.ACCOUNT_SAFETY) {
            val dashboardVm: DashboardViewModel = hiltViewModel(nav.getBackStackEntry(Routes.RIDER_HOME))
            val home by dashboardVm.state.collectAsState()
            val trusted: TrustedContactsViewModel = hiltViewModel()
            val people by trusted.state.collectAsState()
            LaunchedEffect(Unit) { trusted.load() } // they may have just added someone
            val support: SupportViewModel = hiltViewModel()
            val reach by support.contacts.collectAsState()
            SafetyScreen(home.nextTrip, people.contacts, reach.whatsapp, onBack = { nav.popBackStack() }, onOpenRoute = { nav.navigate(it) })
        }
        composable(Routes.EMERGENCY_NUMBERS) { EmergencyNumbersScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.ACCOUNT_SETTINGS) {
            val dashboardVm: DashboardViewModel = hiltViewModel(nav.getBackStackEntry(Routes.RIDER_HOME))
            SettingsScreen(
                onBack = { nav.popBackStack() },
                onEmail = { nav.navigate(Routes.ACCOUNT_EMAIL) },
                onPasskeys = { nav.navigate(Routes.ACCOUNT_PASSKEYS) },
                onNotifications = {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                        )
                    }
                },
                onPrivacy = { nav.navigate(Routes.PRIVACY) },
                onSignOut = { dashboardVm.signOut() },
                onDeleted = { dashboardVm.signOut() },
            )
        }
        composable(Routes.ACCOUNT_EMAIL) {
            val dashboardVm: DashboardViewModel = hiltViewModel(nav.getBackStackEntry(Routes.RIDER_HOME))
            val back: () -> Unit = {
                dashboardVm.load() // the email may have changed
                nav.popBackStack()
            }
            BackHandler(onBack = back)
            EmailScreen(onBack = back)
        }
        composable(Routes.ACCOUNT_PASSKEYS) { PasskeysScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.ACCOUNT_VEHICLE) {
            val dashboardVm: DashboardViewModel = hiltViewModel(nav.getBackStackEntry(Routes.RIDER_HOME))
            val back: () -> Unit = {
                dashboardVm.load() // the vehicle may have changed
                nav.popBackStack()
            }
            BackHandler(onBack = back)
            VehicleScreen(onBack = back, onAdd = { nav.navigate(Routes.ACCOUNT_VEHICLE_ADD) }, onPapers = { nav.navigate(Routes.DRIVER_VEHICLE_PAPERS) }, onLicence = { nav.navigate(Routes.DRIVER_LICENCE) })
        }
        composable(Routes.ACCOUNT_VEHICLE_ADD) {
            val vehicleVm: VehicleViewModel = hiltViewModel(nav.getBackStackEntry(Routes.ACCOUNT_VEHICLE))
            YourCarScreen(
                onDone = {
                    vehicleVm.load()
                    nav.popBackStack()
                },
                adding = true,
                onBack = { nav.popBackStack() },
            )
        }
        composable(Routes.DRIVER_NIN) { NinScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.DRIVER_LICENCE) { LicenceScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.DRIVER_VEHICLE_PAPERS) { VehiclePapersScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.BANK_ACCOUNT) { BankAccountScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.MONEY_HISTORY) {
            MoneyHistoryScreen(onBack = { nav.popBackStack() }, onAddBank = { nav.navigate(Routes.BANK_ACCOUNT) })
        }

        composable(Routes.DRIVER_TRIP_PATTERN) {
            val homeEntry = nav.getBackStackEntry(Routes.RIDER_HOME)
            val dashboardVm: DashboardViewModel = hiltViewModel(homeEntry)
            val toHome: () -> Unit = {
                dashboardVm.load()
                nav.popBackStack(Routes.DRIVER_HOME, inclusive = false)
            }
            BackHandler(onBack = toHome)
            DriverTripScreen(onDone = toHome)
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Moving between two screens that show the same road. */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.alongTheRoad(): Boolean =
    initialState.destination.route in Routes.ON_THE_ROAD && targetState.destination.route in Routes.ON_THE_ROAD

private fun AnimatedContentTransitionScope<NavBackStackEntry>.fromSplash(): Boolean =
    initialState.destination.route == Routes.SPLASH && targetState.destination.route in Routes.ON_THE_ROAD
