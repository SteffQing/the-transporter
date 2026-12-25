package ng.transporter.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import ng.transporter.network.DeviceBody
import ng.transporter.network.SessionStore
import ng.transporter.network.TransporterApi
import ng.transporter.onboarding.Routes

/** Which phone gets a person's notifications. Never throws: push is a courtesy. */
interface PushRegistrar {
    /** This phone now belongs to whoever is signed in. */
    suspend fun register()

    /** Before signing out: the next person on this phone must not get their notifications. */
    suspend fun forget()

    object None : PushRegistrar {
        override suspend fun register() = Unit
        override suspend fun forget() = Unit
    }
}

/** Where the phone's own push token comes from; null when this build has no Firebase config. */
interface PushTokens {
    suspend fun current(): String?
    suspend fun discard()
}

class FirebasePushTokens(private val context: Context) : PushTokens {
    override suspend fun current(): String? =
        if (pushAvailable(context)) FirebaseMessaging.getInstance().token.await() else null

    override suspend fun discard() {
        if (pushAvailable(context)) FirebaseMessaging.getInstance().deleteToken().await()
    }
}

fun pushAvailable(context: Context): Boolean = FirebaseApp.getApps(context).isNotEmpty()

class ServerPushRegistrar(
    private val api: TransporterApi,
    private val sessions: SessionStore,
    private val tokens: PushTokens,
) : PushRegistrar {
    override suspend fun register() = quietly {
        if (sessions.current() != null) tokens.current()?.let { api.addDevice(DeviceBody(it, "android")) }
    }

    override suspend fun forget() {
        quietly { tokens.current()?.let { api.removeDevice(it) } }
        // Even when the server can't be reached, the old token stops working.
        quietly { tokens.discard() }
    }

    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            withTimeoutOrNull(PATIENCE_MS) { block() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private companion object {
        // Signing out waits for this, so not long.
        const val PATIENCE_MS = 4_000L
    }
}

const val CHANNEL_REQUESTS = "requests"
const val CHANNEL_TRIPS = "trips"

fun createPushChannels(context: Context) {
    context.getSystemService(NotificationManager::class.java).createNotificationChannels(
        listOf(
            NotificationChannel(CHANNEL_REQUESTS, "Seat requests", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CHANNEL_TRIPS, "Your trips and money", NotificationManager.IMPORTANCE_HIGH),
        ),
    )
}

/** The screen a notification leads to, or null for Home. Ids come from outside, so [Routes] encodes them. */
fun routeFor(type: String?, bookingId: String?, tripId: String?): String? = when (type) {
    "booking.requested" -> tripId?.ifBlank { null }?.let(Routes::driverRequests)
    // Only ever sent to the rider. Confirmed and cancelled go to drivers too, so those open Home.
    "booking.approved", "booking.pay_soon", "booking.declined", "booking.released", "booking.expired", "booking.no_show" ->
        bookingId?.ifBlank { null }?.let(Routes::booking)
    // Licence and vehicle papers say why they were turned down. ID opens the page that picks upload or the hosted check.
    "check.nin_approved", "check.nin_rejected" -> Routes.DRIVER_IDENTITY
    "check.licence_approved", "check.licence_rejected" -> Routes.DRIVER_LICENCE
    "check.vehicle_approved", "check.vehicle_rejected" -> Routes.DRIVER_VEHICLE_PAPERS
    "withdrawal.sent", "withdrawal.sent_back" -> Routes.MONEY_HISTORY
    else -> null
}

/**
 * Asks to show notifications at the moment they become useful: someone is waiting
 * for an answer. Android itself stops asking after two refusals.
 */
@Composable
fun AskToNotify() {
    val context = LocalContext.current
    var asked by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (asked || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !pushAvailable(context)) return@LaunchedEffect
        asked = true
        val permission = Manifest.permission.POST_NOTIFICATIONS
        if (ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED) ask.launch(permission)
    }
}
