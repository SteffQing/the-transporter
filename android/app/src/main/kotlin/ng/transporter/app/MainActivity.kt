package ng.transporter.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Bundle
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
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import ng.transporter.driver.DriverTripScreen
import ng.transporter.driver.DriverPublishRouteScreen
import ng.transporter.driver.DriverRequestsScreen
import ng.transporter.driver.LocationService
import ng.transporter.money.BankAccountScreen
import ng.transporter.money.MoneyHistoryScreen
import ng.transporter.network.RealtimeClient
import ng.transporter.network.SessionState
import ng.transporter.network.SessionStore
import ng.transporter.onboarding.CodeScreen
import ng.transporter.onboarding.CreateAccountScreen
import ng.transporter.onboarding.DoneDriverScreen
import ng.transporter.onboarding.DoneRiderScreen
import ng.transporter.onboarding.DriverIdScreen
import ng.transporter.onboarding.IntroScreen
import ng.transporter.onboarding.LoginScreen
import ng.transporter.onboarding.OnboardingDraft
import ng.transporter.onboarding.OnboardingValidation
import ng.transporter.onboarding.PasskeyOfferScreen
import ng.transporter.onboarding.PrivacyScreen
import ng.transporter.onboarding.Routes
import ng.transporter.onboarding.SplashScreen
import ng.transporter.onboarding.YourCarScreen
import ng.transporter.papers.LicenceScreen
import ng.transporter.papers.VehiclePapersScreen
import ng.transporter.rider.DashboardViewModel
import ng.transporter.rider.LocationField
import ng.transporter.rider.LocationSearchScreen
import ng.transporter.rider.DashboardScreen
import ng.transporter.rider.SearchResultsScreen
import ng.transporter.rider.TripScreen
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.ui.Motion
import ng.transporter.ui.TMotion
import ng.transporter.ui.TransporterTheme
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var sessions: SessionStore
    @Inject lateinit var realtime: RealtimeClient
    @Inject lateinit var draft: OnboardingDraft

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TransporterTheme {
                // No padding here: every screen paints its own full-screen background
                // (so the splash blue reaches behind the status bar and cutout) and
                // applies WindowInsets.safeDrawing to its content.
                Surface(Modifier.fillMaxSize()) {
                    AppNavHost(sessions, realtime, draft)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        realtime.start()
    }

    override fun onStop() {
        super.onStop()
        // While a driver is online, LocationService keeps the socket open for offers.
        if (!LocationService.running) realtime.stop()
    }
}

/**
 * One navigation graph for the whole app.
 *
 * Splash -> first launch: intro carousel -> Create account -> email code -> [passkey offer]
 *              -> Done, Rider (Find a trip)  /  driver: ID check -> Your car -> Done, Driver
 *        -> returning, signed out: Login (passkey first, email code fallback)
 *        -> signed in: shared dashboard, with rider/driver mode sections
 */
@Composable
private fun AppNavHost(sessions: SessionStore, realtime: RealtimeClient, draft: OnboardingDraft) {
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
    val pushEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
        if (reduced) fadeIn(reducedFade) else slideInHorizontally(pushSlide) { it }
    }
    val pushExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
        if (reduced) {
            fadeOut(reducedFade)
        } else {
            slideOutHorizontally(pushSlide) { -(it * 0.3f).toInt() } + fadeOut(pushFade, targetAlpha = 0.96f)
        }
    }
    val popEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
        if (reduced) {
            fadeIn(reducedFade)
        } else {
            slideInHorizontally(popSlide) { -(it * 0.3f).toInt() } + fadeIn(popFade, initialAlpha = 0.96f)
        }
    }
    val popExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
        if (reduced) fadeOut(reducedFade) else slideOutHorizontally(popSlide) { it }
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
                onNavigate = { route -> nav.navigate(route) { popUpTo(0) } },
                onCreateAccount = { nav.navigate(Routes.intro(1)) },
            )
        }
        composable(Routes.SIGNUP) {
            CreateAccountScreen(
                totalSteps = if (draft.role == OnboardingValidation.ROLE_DRIVER) 4 else 3,
                onBack = { nav.popBackStack() },
                onPrivacy = { nav.navigate(Routes.PRIVACY) },
                onLogin = { nav.navigate(Routes.LOGIN) { popUpTo(0) } },
                onSent = { nav.navigate(Routes.code(Routes.MODE_SIGNUP)) },
            )
        }
        composable(Routes.PRIVACY) {
            PrivacyScreen(onBack = { nav.popBackStack() })
        }
        composable(Routes.CODE_PATTERN) { entry ->
            CodeScreen(
                mode = entry.arguments?.getString("mode").orEmpty(),
                totalSteps = if (draft.role == OnboardingValidation.ROLE_DRIVER) 4 else 3,
                onNavigate = { route -> nav.navigate(route) { popUpTo(0) } },
                onBack = { nav.popBackStack() },
            )
        }
        composable(Routes.PASSKEY_OFFER_PATTERN) {
            PasskeyOfferScreen(onNavigate = { route -> nav.navigate(route) { popUpTo(0) } })
        }

        // ---- role-specific endings ----
        composable(Routes.DONE_RIDER) {
            DoneRiderScreen(
                firstName = draft.firstName(),
                onFindTrip = { nav.navigate(Routes.RIDER_HOME) { popUpTo(0) } },
            )
        }
        composable(Routes.DRIVER_ID) {
            DriverIdScreen(
                onContinue = { nav.navigate(Routes.DRIVER_CAR) },
                onDoLater = { nav.navigate(Routes.DRIVER_CAR) },
                onOpenUrl = { url ->
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                },
            )
        }
        composable(Routes.DRIVER_CAR) {
            YourCarScreen(onDone = { nav.navigate(Routes.DONE_DRIVER) })
        }
        composable(Routes.DONE_DRIVER) {
            DoneDriverScreen(onContinue = { nav.navigate(Routes.DRIVER_HOME) { popUpTo(0) } })
        }

        // Driver setup for an existing signed-in rider (from the dashboard): a 2-step
        // flow, not the signup flow's 3/4 -> 4/4. "Do it later" returns to the dashboard.
        composable(Routes.DRIVER_SETUP_ID) {
            DriverIdScreen(
                setup = true,
                onContinue = { nav.navigate(Routes.DRIVER_SETUP_CAR) },
                onDoLater = { nav.popBackStack() },
                onOpenUrl = { url ->
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                },
            )
        }
        composable(Routes.DRIVER_SETUP_CAR) {
            YourCarScreen(setup = true, onDone = { nav.navigate(Routes.DONE_DRIVER_SETUP) })
        }
        composable(Routes.DONE_DRIVER_SETUP) {
            DoneDriverScreen(setup = true, onContinue = { nav.navigate(Routes.DRIVER_HOME) { popUpTo(0) } })
        }

        // ---- dashboard area ----
        composable(Routes.RIDER_HOME) { entry ->
            val vm: DashboardViewModel = hiltViewModel()
            val pickFrom by entry.savedStateHandle.getStateFlow<String?>("pick_from", null).collectAsState()
            val pickTo by entry.savedStateHandle.getStateFlow<String?>("pick_to", null).collectAsState()
            val pickFromLat by entry.savedStateHandle.getStateFlow<Double?>("pick_from_lat", null).collectAsState()
            val pickFromLng by entry.savedStateHandle.getStateFlow<Double?>("pick_from_lng", null).collectAsState()
            val pickToLat by entry.savedStateHandle.getStateFlow<Double?>("pick_to_lat", null).collectAsState()
            val pickToLng by entry.savedStateHandle.getStateFlow<Double?>("pick_to_lng", null).collectAsState()
            LaunchedEffect(pickFrom, pickTo) {
                pickFrom?.let {
                    vm.chooseLocation(LocationField.FROM, it, pickFromLat, pickFromLng)
                    entry.savedStateHandle["pick_from"] = null
                    entry.savedStateHandle["pick_from_lat"] = null
                    entry.savedStateHandle["pick_from_lng"] = null
                }
                pickTo?.let {
                    vm.chooseLocation(LocationField.TO, it, pickToLat, pickToLng)
                    entry.savedStateHandle["pick_to"] = null
                    entry.savedStateHandle["pick_to_lat"] = null
                    entry.savedStateHandle["pick_to_lng"] = null
                }
            }
            // The location service outlives the on-the-road screen; stop it once no trip is
            // running (the system can end a trip while the driver is elsewhere).
            val home by vm.state.collectAsState()
            LaunchedEffect(home.driverTrips) {
                if (home.driverTrips.isNotEmpty() && home.driverTrips.none { it.status == "in_progress" }) LocationService.stop(context)
            }
            DashboardScreen(
                onDrive = { nav.navigate(Routes.DRIVER_SETUP_ID) },
                onSearch = { q ->
                    nav.navigate(Routes.riderSearch(q.from, q.to, q.date, q.seats, q.fromLat, q.fromLng, q.toLat, q.toLng))
                },
                onPickLocation = { field, origin -> nav.navigate(Routes.riderLocation(field.name, origin)) },
                onPublishTrip = { q ->
                    val (fromLat, fromLng) = q.fromLat to q.fromLng
                    val (toLat, toLng) = q.toLat to q.toLng
                    nav.navigate(
                        if (fromLat != null && fromLng != null && toLat != null && toLng != null) {
                            Routes.driverPublishRoute(q.from, q.to, fromLat, fromLng, toLat, toLng, q.date, q.seats)
                        } else {
                            // A place without a position: pick both on the map first.
                            Routes.driverPublishLocation()
                        },
                    )
                },
                onOpenRoad = { id -> nav.navigate(Routes.driverTrip(id)) },
                onOpenDriverRequests = { id -> nav.navigate(Routes.driverRequests(id)) },
                onOpenRoute = { nav.navigate(it) },
                vm = vm,
            )
        }
        composable(
            Routes.DRIVER_PUBLISH_LOCATION_PATTERN,
            arguments = listOf(
                navArgument("field") { type = NavType.StringType; defaultValue = "FROM" },
                navArgument("origin") { type = NavType.StringType; defaultValue = "" },
            ),
        ) {
            LocationSearchScreen(
                onBack = { nav.popBackStack() },
                onPicked = { picked ->
                    val fromLat = picked.fromLat
                    val fromLng = picked.fromLng
                    val toLat = picked.toLat
                    val toLng = picked.toLng
                    if (fromLat != null && fromLng != null && toLat != null && toLng != null && picked.from != null) {
                        nav.navigate(Routes.driverPublishRoute(picked.from, picked.to, fromLat, fromLng, toLat, toLng))
                    }
                },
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
            Routes.RIDER_LOCATION_PATTERN,
            arguments = listOf(navArgument("origin") { type = NavType.StringType; defaultValue = "" }),
        ) {
            LocationSearchScreen(
                onBack = { nav.popBackStack() },
                onPicked = { picked ->
                    nav.previousBackStackEntry?.savedStateHandle?.apply {
                        picked.from?.let { name ->
                            set("pick_from", name)
                            picked.fromLat?.let { set("pick_from_lat", it) }
                            picked.fromLng?.let { set("pick_from_lng", it) }
                        }
                        set("pick_to", picked.to)
                        picked.toLat?.let { set("pick_to_lat", it) }
                        picked.toLng?.let { set("pick_to_lng", it) }
                    }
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
            SearchResultsScreen(onBack = { nav.popBackStack() })
        }
        // ---- papers and money ----
        composable(Routes.DRIVER_LICENCE) { LicenceScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.DRIVER_VEHICLE_PAPERS) { VehiclePapersScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.BANK_ACCOUNT) { BankAccountScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.MONEY_HISTORY) {
            MoneyHistoryScreen(onBack = { nav.popBackStack() }, onAddBank = { nav.navigate(Routes.BANK_ACCOUNT) })
        }

        composable(Routes.RIDER_TRIP_PATTERN) { entry ->
            TripScreen(
                tripId = entry.arguments?.getString("id").orEmpty(),
                onDone = { nav.popBackStack(Routes.RIDER_HOME, inclusive = false) },
            )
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
