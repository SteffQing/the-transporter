package ng.transporter.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.Interceptor
import okhttp3.Response
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/** The map the app draws right now. */
enum class MapKind { GOOGLE, OPEN }

/**
 * How long a Google map gets to say it has finished loading before the app gives up on it.
 * Not a visual duration (so not in tokens.json): with billing off or a bad key Google
 * just paints grey and never reports back.
 */
const val GOOGLE_LOAD_TIMEOUT_MS = 8_000L

/** How often the server is asked which map to use while the app is open. */
const val MAP_CONFIG_REFRESH_MS = 5 * 60 * 1000L

/**
 * Which map to show: Google first, OpenFreeMap (MapLibre) as the fallback.
 *
 * - Starts on Google when the build prefers it (it has a key), else on OpenFreeMap.
 * - [start] asks `GET /v1/map-config` now and then every [MAP_CONFIG_REFRESH_MS]
 *   until [stop]. A failed call keeps the current choice.
 * - A Google map that does not finish loading in time ([watchGoogleLoad]) switches
 *   to OpenFreeMap for the rest of this app session. The server saying "google"
 *   later never undoes that.
 *
 * While the choice is OPEN, [MapHeaderInterceptor] tells the server with `X-Map: open`,
 * so Google's places and routes are only ever shown on a Google map.
 *
 * It needs the API through a [Provider] because the API's own HTTP client
 * carries the interceptor that reads this class.
 */
class MapChoice(
    private val api: Provider<TransporterApi>,
    private val preferGoogle: Boolean,
    private val scope: CoroutineScope,
    private val loadTimeoutMs: Long = GOOGLE_LOAD_TIMEOUT_MS,
    private val refreshEveryMs: Long = MAP_CONFIG_REFRESH_MS,
) {
    private val _current = MutableStateFlow(if (preferGoogle) MapKind.GOOGLE else MapKind.OPEN)
    val current: StateFlow<MapKind> = _current

    @Volatile private var googleBroke = false
    @Volatile private var googleWorked = false
    private var loop: Job? = null

    /** Ask the server now, and again every few minutes, until [stop]. Safe to call twice. */
    fun start() {
        if (loop?.isActive == true) return
        loop = scope.launch {
            while (true) {
                refreshNow()
                delay(refreshEveryMs)
            }
        }
    }

    fun stop() {
        loop?.cancel()
        loop = null
    }

    /** One ask. Any failure leaves the choice as it was. */
    suspend fun refreshNow() {
        val answer = try {
            api.get().mapConfig().map
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return
        }
        when (answer.trim().lowercase()) {
            "google" -> _current.value = if (preferGoogle && !googleBroke) MapKind.GOOGLE else MapKind.OPEN
            "open" -> _current.value = MapKind.OPEN
            else -> Unit
        }
    }

    /** A Google map finished loading: Google works on this phone, so a slow later map is not a failure. */
    fun googleLoaded() {
        googleWorked = true
    }

    /** Google did not work on this phone. OpenFreeMap from here until the app is closed. */
    fun googleFailed() {
        googleBroke = true
        _current.value = MapKind.OPEN
    }

    /**
     * Run while a Google map is on screen (cancelled when it leaves): waits
     * [loadTimeoutMs], then calls [googleFailed] unless [isLoaded] says it finished.
     */
    suspend fun watchGoogleLoad(isLoaded: () -> Boolean) {
        if (googleWorked || _current.value != MapKind.GOOGLE) return
        delay(loadTimeoutMs)
        if (isLoaded()) googleLoaded() else googleFailed()
    }
}

/** Adds `X-Map: open` to requests while the open map is showing. Sends nothing while Google is. */
@Singleton
class MapHeaderInterceptor @Inject constructor(
    private val choice: MapChoice,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (choice.current.value != MapKind.OPEN) return chain.proceed(request)
        return chain.proceed(request.newBuilder().header("X-Map", "open").build())
    }
}
