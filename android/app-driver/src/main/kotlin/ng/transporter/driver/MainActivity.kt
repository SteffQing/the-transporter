package ng.transporter.driver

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
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dagger.hilt.android.AndroidEntryPoint
import ng.transporter.core.designsystem.TransporterTheme
import ng.transporter.core.network.RealtimeClient
import ng.transporter.core.network.SessionState
import ng.transporter.core.network.SessionStore
import ng.transporter.driver.home.DriverHomeScreen
import ng.transporter.driver.location.LocationService
import ng.transporter.driver.onboarding.OnboardingScreen
import ng.transporter.driver.trip.DriverTripScreen
import ng.transporter.feature.auth.SignInScreen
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
                    DriverNavHost(sessions)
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
        // While online, LocationService keeps the socket open for offers.
        if (!LocationService.running) realtime.stop()
    }
}

/** Routes: sign-in -> onboarding (until approved) -> home -> trip/{id}. */
@Composable
private fun DriverNavHost(sessions: SessionStore) {
    val state by sessions.state.collectAsState(initial = SessionState.Loading)
    val ready = state as? SessionState.Ready ?: return
    val nav = rememberNavController()
    val start = remember {
        when {
            ready.session == null -> "signin"
            ready.session?.role != "driver" -> "onboarding"
            else -> "home"
        }
    }

    LaunchedEffect(ready.session) {
        if (ready.session == null && nav.currentDestination?.route != "signin") {
            nav.navigate("signin") { popUpTo(0) }
        }
    }

    NavHost(navController = nav, startDestination = start) {
        composable("signin") {
            SignInScreen(title = "Drive with us", onSignedIn = {
                nav.navigate("onboarding") { popUpTo("signin") { inclusive = true } }
            })
        }
        // Onboarding skips itself straight to home when the driver is already approved.
        composable("onboarding") {
            OnboardingScreen(onApproved = { nav.navigate("home") { popUpTo("onboarding") { inclusive = true } } })
        }
        composable("home") {
            DriverHomeScreen(onTripAccepted = { id -> nav.navigate("trip/$id") })
        }
        composable("trip/{id}") {
            DriverTripScreen(onDone = { nav.popBackStack("home", inclusive = false) })
        }
    }
}
