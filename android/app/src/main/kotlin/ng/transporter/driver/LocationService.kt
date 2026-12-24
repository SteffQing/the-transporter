package ng.transporter.driver

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import dagger.hilt.android.AndroidEntryPoint
import ng.transporter.network.RealtimeClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import ng.transporter.app.MainActivity
import ng.transporter.model.LatLng
import ng.transporter.model.LiveFix
import javax.inject.Inject

/**
 * Runs while the driver has a trip in progress. A foreground service (with its permanent
 * notification) is what keeps Android from killing location updates when the
 * screen is off. This was the reason for going native.
 *
 * Note: some phones (Tecno, Infinix, itel, Xiaomi) also kill foreground
 * services under aggressive battery saving. The home screen asks drivers to
 * exempt the app from battery optimisation for that reason.
 */
@AndroidEntryPoint
class LocationService : LifecycleService() {
    @Inject lateinit var realtime: RealtimeClient

    private val fused by lazy { LocationServices.getFusedLocationProviderClient(this) }

    private var lastSent: Location? = null
    private var lastSentAt = 0L

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val at = result.lastLocation ?: return
            // How old the fix is, from the steady clock: right even when the phone's clock is set wrong.
            val ageMs = (SystemClock.elapsedRealtimeNanos() - at.elapsedRealtimeNanos).coerceAtLeast(0) / NANOS_PER_MS
            _position.value = LiveFix(LatLng(at.latitude, at.longitude), System.currentTimeMillis() - ageMs)
            // Moving: report it. Parked: still say so twice a minute, because the server
            // ignores a position older than two minutes when a driver reports a no-show.
            val moved = lastSent?.distanceTo(at)?.let { it >= MIN_MOVE_M } ?: true
            if (moved || SystemClock.elapsedRealtime() - lastSentAt >= PARKED_INTERVAL_MS) {
                realtime.sendLocation(at.latitude, at.longitude)
                lastSent = at
                lastSentAt = SystemClock.elapsedRealtime()
            }
        }
    }

    @SuppressLint("MissingPermission") // checked by the screen before starting the service
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0,
        )
        running = true
        realtime.start()
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, INTERVAL_MS)
            .setMinUpdateIntervalMillis(INTERVAL_MS / 2)
            .build()
        fused.requestLocationUpdates(request, callback, Looper.getMainLooper())
        return START_STICKY
    }

    override fun onDestroy() {
        fused.removeLocationUpdates(callback)
        running = false
        _position.value = null
        super.onDestroy()
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("You're on the road")
            .setContentText("Your riders can see where you are")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true)
            .setContentIntent(open)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "online"
        private const val NOTIFICATION_ID = 1
        private const val INTERVAL_MS = 5_000L

        private const val MIN_MOVE_M = 10f
        private const val PARKED_INTERVAL_MS = 30_000L
        private const val NANOS_PER_MS = 1_000_000L

        private val _position = MutableStateFlow<LiveFix?>(null)

        /** Where the driver is, and since when, while the service runs; null otherwise. */
        val position: StateFlow<LiveFix?> = _position

        /** True while online; the activity keeps the socket open if so. */
        @Volatile var running = false
            private set

        fun createChannel(context: Context) {
            val channel = NotificationChannel(CHANNEL_ID, "Online status", NotificationManager.IMPORTANCE_LOW)
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, LocationService::class.java))

        fun stop(context: Context) = context.stopService(Intent(context, LocationService::class.java))
    }
}
