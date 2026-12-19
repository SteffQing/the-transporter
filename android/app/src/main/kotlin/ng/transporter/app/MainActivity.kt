package ng.transporter.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import ng.transporter.auth.SignInScreen
import ng.transporter.driver.DriverHomeScreen
import ng.transporter.driver.DriverTripScreen
import ng.transporter.driver.LocationService
import ng.transporter.driver.OnboardingScreen
import ng.transporter.network.RealtimeClient
import ng.transporter.network.SessionState
import ng.transporter.network.SessionStore
import ng.transporter.rider.HomeScreen
import ng.transporter.rider.TripScreen
import ng.transporter.ui.TransporterTheme
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var sessions: SessionStore
    @Inject lateinit var realtime: RealtimeClient

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TransporterTheme {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                    AppNavHost(sessions, realtime)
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
 * Signed out -> signin. The account's role picks the side:
 *   rider  -> rider/home  (can start driver onboarding from there)
 *   driver -> driver/onboarding (until approved) -> driver/home
 * Driver home can switch to the rider side; a driver can still book a seat.
 */
@Composable
private fun AppNavHost(sessions: SessionStore, realtime: RealtimeClient) {
    val state by sessions.state.collectAsState(initial = SessionState.Loading)
    val ready = state as? SessionState.Ready ?: return // blank for a split second at launch
    val nav = rememberNavController()
    val start = remember {
        when {
            ready.session == null -> "signin"
            ready.session?.role == "driver" -> "driver/onboarding"
            else -> "rider/home"
        }
    }

    // Session cleared (sign-out or refresh failed): back to sign-in.
    LaunchedEffect(ready.session) {
        if (ready.session == null && nav.currentDestination?.route != "signin") {
            nav.navigate("signin") { popUpTo(0) }
        }
    }

    NavHost(navController = nav, startDestination = start) {
        composable("signin") {
            val scope = rememberCoroutineScope()
            SignInScreen(title = "Sign in", onSignedIn = {
                scope.launch {
                    val isDriver = sessions.current()?.role == "driver"
                    realtime.start()
                    nav.navigate(if (isDriver) "driver/onboarding" else "rider/home") {
                        popUpTo("signin") { inclusive = true }
                    }
                }
            })
        }

        // ---- passenger side ----
        composable("rider/home") {
            HomeScreen(
                onTripStarted = { id -> nav.navigate("rider/trip/$id") },
                onDrive = { nav.navigate("driver/onboarding") },
            )
        }
        composable("rider/trip/{id}") { entry ->
            TripScreen(
                tripId = entry.arguments?.getString("id").orEmpty(),
                onDone = { nav.popBackStack("rider/home", inclusive = false) },
            )
        }

        // ---- driver side ----
        // Onboarding skips itself straight to home when the driver is already approved.
        composable("driver/onboarding") {
            OnboardingScreen(onApproved = {
                nav.navigate("driver/home") { popUpTo("driver/onboarding") { inclusive = true } }
            })
        }
        composable("driver/home") {
            DriverHomeScreen(
                onTripAccepted = { id -> nav.navigate("driver/trip/$id") },
                onRide = { nav.navigate("rider/home") },
            )
        }
        composable("driver/trip/{id}") {
            DriverTripScreen(onDone = { nav.popBackStack("driver/home", inclusive = false) })
        }
    }
}
