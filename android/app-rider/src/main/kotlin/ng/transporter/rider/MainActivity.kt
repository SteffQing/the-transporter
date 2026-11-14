package ng.transporter.rider

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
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
import ng.transporter.feature.auth.SignInScreen
import ng.transporter.rider.home.HomeScreen
import ng.transporter.rider.trip.TripScreen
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
                    RiderNavHost(sessions, realtime)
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
        realtime.stop() // riders only need live updates while the app is open
    }
}

/** Routes: sign-in -> home -> trip/{id}. Signed-out users always land on sign-in. */
@Composable
private fun RiderNavHost(sessions: SessionStore, realtime: RealtimeClient) {
    val state by sessions.state.collectAsState(initial = SessionState.Loading)
    val ready = state as? SessionState.Ready ?: return // blank for a split second at launch
    val nav = rememberNavController()
    val start = remember { if (ready.session == null) "signin" else "home" }

    // Session cleared (sign-out or refresh failed): back to sign-in.
    LaunchedEffect(ready.session) {
        if (ready.session == null && nav.currentDestination?.route != "signin") {
            nav.navigate("signin") { popUpTo(0) }
        }
    }

    NavHost(navController = nav, startDestination = start) {
        composable("signin") {
            SignInScreen(title = "Sign in to ride", onSignedIn = {
                realtime.start()
                nav.navigate("home") { popUpTo("signin") { inclusive = true } }
            })
        }
        composable("home") {
            HomeScreen(onTripStarted = { id -> nav.navigate("trip/$id") })
        }
        composable("trip/{id}") { entry ->
            TripScreen(
                tripId = entry.arguments?.getString("id").orEmpty(),
                onDone = { nav.popBackStack("home", inclusive = false) },
            )
        }
    }
}
