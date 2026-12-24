package ng.transporter.network

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import ng.transporter.model.LatLng
import ng.transporter.model.ServerEvent
import ng.transporter.model.TripOffer
import ng.transporter.model.TripView
import ng.transporter.model.parseStopTime
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.CoroutineContext

/** Opens one socket to /v1/ws. An interface so tests can open fake ones. */
fun interface SocketOpener {
    fun open(token: String, listener: WebSocketListener): WebSocket
}

/** The real opener. The client's [TokenRefresher] also runs on the handshake, see [RealtimeClient]. */
class OkHttpSocketOpener(private val client: OkHttpClient, private val config: ApiConfig) : SocketOpener {
    override fun open(token: String, listener: WebSocketListener): WebSocket {
        val url = config.baseUrl.replaceFirst("http", "ws") + "v1/ws"
        return client.newWebSocket(Request.Builder().url(url).header("Authorization", "Bearer $token").build(), listener)
    }
}

/**
 * One WebSocket to /v1/ws for the whole app, kept open while started.
 *
 * - **Never two at once.** One loop owns the socket. A new socket is opened only after the
 *   last one is gone, and calls from an old socket are ignored.
 * - **Backoff with jitter** between tries ([Backoff]), reset once a socket has stayed up
 *   for [STABLE_MS]. A network coming back, or [start] while it waits (the app back in
 *   front), tries again at once.
 * - **Token refresh on the handshake.** An expired token gets a 401 on `/v1/ws`; OkHttp's
 *   authenticator ([TokenRefresher]) refreshes it and retries the handshake by itself, so
 *   that is normal. If the 401 still comes back: signed out means wait for a session, a
 *   token changed meanwhile means try again at once, anything else backs off.
 * - **[ServerEvent.Reconnected]** is put on [events] each time a socket opens after an
 *   earlier one ended or a try failed (not on a first try that works), because events missed meanwhile are not replayed. Screens that show trips
 *   or bookings look again over REST when they see it.
 */
@Singleton
open class RealtimeClient internal constructor(
    private val sessions: SessionStore,
    private val json: Json,
    private val opener: SocketOpener,
    private val network: NetworkSignal,
    private val backoff: Backoff,
    context: CoroutineContext,
    /** A steady clock in ms, for how long a socket stayed up. */
    private val clock: () -> Long,
) {
    @Inject constructor(client: OkHttpClient, config: ApiConfig, sessions: SessionStore, json: Json, network: NetworkSignal) :
        this(sessions, json, OkHttpSocketOpener(client, config), network, Backoff(), Dispatchers.IO, { System.nanoTime() / NANOS_PER_MS })

    private val scope = CoroutineScope(SupervisorJob() + context)
    private val _events = MutableSharedFlow<ServerEvent>(extraBufferCapacity = 64)
    // open so tests can substitute a fake event stream
    open val events: SharedFlow<ServerEvent> = _events

    private val _connected = MutableStateFlow(false)
    /** True while a socket is open. While false, nothing live (like a driver's position) is arriving. */
    open val connected: StateFlow<Boolean> = _connected

    private val lock = Any()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var socket: WebSocket? = null
    private var loop: Job? = null
    private var unwatch: (() -> Unit)? = null
    @Volatile private var everEnded = false

    /** Connects, or if already running, stops waiting and tries again now (the app came back to the front). */
    fun start() {
        synchronized(lock) {
            if (loop?.isActive == true) {
                retryNow()
                return
            }
            if (unwatch == null) unwatch = network.watch(::networkChanged)
            val previous = loop
            loop = scope.launch {
                // The old socket is closed before a new one can open.
                previous?.cancelAndJoin()
                run()
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            unwatch?.invoke()
            unwatch = null
            loop?.cancel()
            socket?.cancel()
            socket = null
            _connected.value = false
        }
    }

    /** Skips the rest of the wait before the next try. Nothing happens while connected. */
    fun retryNow() {
        backoff.reset()
        wake.trySend(Unit)
    }

    /** Drivers: report location. Dropped silently if not connected. */
    fun sendLocation(lat: Double, lng: Double) {
        if (_connected.value) socket?.send("""{"type":"location","lat":$lat,"lng":$lng}""")
    }

    private fun networkChanged(change: NetworkChange) {
        when (change) {
            // A socket on the old network is dead even if it hasn't noticed yet.
            NetworkChange.BACK -> {
                socket?.cancel()
                retryNow()
            }
            NetworkChange.LOST -> socket?.cancel()
        }
    }

    private suspend fun run(): Unit = coroutineScope {
        // Signing out drops the socket: it belongs to the person who opened it.
        launch { sessions.session.collect { if (it == null) socket?.cancel() } }
        while (true) {
            val token = sessions.session.first { it != null }!!.accessToken
            val end = connectOnce(token)
            if (end.upForMs != null && end.upForMs >= STABLE_MS) backoff.reset()
            if (end.code == UNAUTHORIZED) {
                val now = sessions.current()
                // Signed out: the loop waits at the top for the next session.
                // A new token (refreshed by a REST call meanwhile): use it now.
                if (now == null || now.accessToken != token) continue
            }
            val wait = backoff.next()
            withTimeoutOrNull(wait) { wake.receive() }
        }
    }

    private class Ending(val code: Int?, val upForMs: Long?)

    /** Opens one socket and suspends until it is gone. */
    private suspend fun connectOnce(token: String): Ending {
        val ended = CompletableDeferred<Ending>()
        val listener = object : WebSocketListener() {
            @Volatile var openedAt: Long? = null
            private fun end(code: Int?) {
                ended.complete(Ending(code, openedAt?.let { clock() - it }))
            }

            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (ended.isCompleted) return
                openedAt = clock()
                wake.tryReceive() // a wake-up from before this socket is old news
                _connected.value = true
                // Up after being down (a drop, a failed try, or a stop): events may have been missed.
                if (everEnded) _events.tryEmit(ServerEvent.Reconnected)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (!ended.isCompleted) parseServerEvent(text, json)?.let { _events.tryEmit(it) }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = end(null)
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = end(null)
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = end(response?.code)
        }
        val ws = try {
            opener.open(token, listener)
        } catch (e: Exception) {
            everEnded = true
            return Ending(null, null) // a bad base URL: back off rather than crash
        }
        socket = ws
        try {
            return ended.await()
        } finally {
            ended.complete(Ending(null, null)) // late calls from this socket are ignored
            if (socket === ws) socket = null
            _connected.value = false
            everEnded = true
            ws.cancel()
        }
    }

    internal companion object {
        /** A socket up this long was a real connection: the next drop starts the backoff again. */
        const val STABLE_MS = 30_000L
        const val UNAUTHORIZED = 401
        private const val NANOS_PER_MS = 1_000_000L
    }
}

/** Decodes one WebSocket text frame into an event; null if it isn't one we handle. */
internal fun parseServerEvent(text: String, json: Json): ServerEvent? = runCatching {
    val obj = json.parseToJsonElement(text).jsonObject
    val type = obj["type"]!!.jsonPrimitive.content
    val data = obj["data"] ?: JsonObject(emptyMap())
    when {
        type == "trip.offer" -> ServerEvent.Offer(json.decodeFromJsonElement(TripOffer.serializer(), data))
        type == "trip.offer_expired" -> ServerEvent.OfferExpired(data.jsonObject["trip_id"]!!.jsonPrimitive.content)
        type == "notification.new" -> ServerEvent.NotificationArrived
        type == "driver.location" -> ServerEvent.DriverLocation(json.decodeFromJsonElement(LatLng.serializer(), data))
        type == "trip.location" -> {
            val d = data.jsonObject
            ServerEvent.TripLocation(
                tripId = d["trip_id"]!!.jsonPrimitive.content,
                position = LatLng(d["lat"]!!.jsonPrimitive.double, d["lng"]!!.jsonPrimitive.double),
                at = d["at"]?.jsonPrimitive?.content?.let { parseStopTime(it)?.toInstant() },
            )
        }
        // Planned trips only say which trip changed: booking.requested, trip.cancelled, ...
        (type.startsWith("booking.") || type.startsWith("trip.")) && "trip_id" in data.jsonObject ->
            ServerEvent.PlannedTripChanged(type, data.jsonObject["trip_id"]!!.jsonPrimitive.content)
        // booking.approved, declined, released and expired name the booking, not the trip.
        type.startsWith("booking.") && "booking_id" in data.jsonObject ->
            ServerEvent.BookingChanged(type, data.jsonObject["booking_id"]!!.jsonPrimitive.content)
        type.startsWith("trip.") -> ServerEvent.TripUpdated(type, json.decodeFromJsonElement(TripView.serializer(), data))
        else -> null
    }
}.getOrNull()
