package ng.transporter.rider

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.location.LocationManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import ng.transporter.model.LatLng
import kotlin.coroutines.resume

/** Why we can or can't use the phone's location right now. */
enum class LocationStatus {
    /** Permission not given yet: we can still ask. */
    NEEDS_PERMISSION,

    /** Android no longer shows the question: only the app's settings page can change it. */
    BLOCKED,

    /** Allowed, but location is switched off for the whole phone. */
    DEVICE_OFF,

    /** Allowed and on; waiting for the first position. */
    LOCATING,

    /** Allowed and on, but the phone could not find itself. */
    NOT_FOUND,

    READY,
}

/** The location state plus the one thing that fixes it ([resolve]). */
data class LocationAccess(
    val status: LocationStatus,
    val fix: LatLng? = null,
    val resolve: () -> Unit = {},
) {
    val isOff: Boolean
        get() = status == LocationStatus.NEEDS_PERMISSION || status == LocationStatus.BLOCKED || status == LocationStatus.DEVICE_OFF
}

/**
 * Watches permission, the phone's location switch and the current position. It
 * never asks by itself: [LocationAccess.resolve] asks, opens the app's settings
 * when Android stopped asking, or opens the phone's location settings. Coming
 * back from settings refreshes everything.
 */
@Composable
fun rememberLocationAccess(): LocationAccess {
    val context = LocalContext.current
    var blocked by rememberSaveable { mutableStateOf(false) }
    var check by remember { mutableIntStateOf(0) }
    var access by remember { mutableStateOf(statusNow(context, blocked) to null as LatLng?) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // Refused and Android won't explain again: asking once more would do
        // nothing visible, so the button has to lead to settings instead.
        blocked = !hasLocationPermission(context) && !canAskAgain(context)
        check++
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { check++ }
    LaunchedEffect(check, blocked) {
        val status = statusNow(context, blocked)
        if (status != LocationStatus.LOCATING) {
            access = status to null
            return@LaunchedEffect
        }
        val known = lastKnownLocation(context)
        if (known != null) {
            access = LocationStatus.READY to known
            return@LaunchedEffect
        }
        access = LocationStatus.LOCATING to null
        val fresh = withTimeoutOrNull(FIX_TIMEOUT_MS) { currentLocation(context) }
        access = (if (fresh != null) LocationStatus.READY else LocationStatus.NOT_FOUND) to fresh
    }
    val (status, fix) = access
    return LocationAccess(status, fix) {
        when (status) {
            LocationStatus.NEEDS_PERMISSION ->
                launcher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            LocationStatus.BLOCKED -> context.openSettings(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
            )
            LocationStatus.DEVICE_OFF -> context.openSettings(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            else -> check++
        }
    }
}

private const val FIX_TIMEOUT_MS = 20_000L

private fun statusNow(context: Context, blocked: Boolean): LocationStatus {
    if (!hasLocationPermission(context)) return if (blocked) LocationStatus.BLOCKED else LocationStatus.NEEDS_PERMISSION
    val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    if (manager == null || !LocationManagerCompat.isLocationEnabled(manager)) return LocationStatus.DEVICE_OFF
    return LocationStatus.LOCATING
}

private fun canAskAgain(context: Context): Boolean {
    val activity = context.findActivity() ?: return false
    return ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_FINE_LOCATION) ||
        ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_COARSE_LOCATION)
}

private suspend fun currentLocation(context: Context): LatLng? {
    val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    // Network first: it answers in a second or two indoors, which is close enough here.
    val provider = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
        .firstOrNull { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) } ?: return null
    return suspendCancellableCoroutine { continuation ->
        val signal = androidx.core.os.CancellationSignal()
        continuation.invokeOnCancellation { signal.cancel() }
        try {
            LocationManagerCompat.getCurrentLocation(manager, provider, signal, ContextCompat.getMainExecutor(context)) { found ->
                if (continuation.isActive) continuation.resume(found?.let { LatLng(it.latitude, it.longitude) })
            }
        } catch (e: SecurityException) {
            // Permission was taken away between the check and the call.
            if (continuation.isActive) continuation.resume(null)
        }
    }
}

private fun Context.openSettings(intent: Intent) {
    runCatching { startActivity(intent) }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
