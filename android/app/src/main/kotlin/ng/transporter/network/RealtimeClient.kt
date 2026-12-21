package ng.transporter.network

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import ng.transporter.model.LatLng
import ng.transporter.model.ServerEvent
import ng.transporter.model.TripOffer
import ng.transporter.model.TripView
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One WebSocket to /v1/ws for the whole app. Reconnects with backoff while
 * started. After a reconnect, screens should re-fetch state over REST
 * because missed events are not replayed.
 */
@Singleton
open class RealtimeClient @Inject constructor(
    private val client: OkHttpClient,
    private val config: ApiConfig,
    private val sessions: SessionStore,
    private val json: Json,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _events = MutableSharedFlow<ServerEvent>(extraBufferCapacity = 32)
    // open so tests can substitute a fake event stream
    open val events: SharedFlow<ServerEvent> = _events

    @Volatile private var socket: WebSocket? = null
    private var loop: Job? = null

    fun start() {
        if (loop?.isActive == true) return
        loop = scope.launch {
            var backoffMs = 1_000L
            while (true) {
                val token = sessions.current()?.accessToken
                if (token != null) {
                    val closed = kotlinx.coroutines.CompletableDeferred<Unit>()
                    val url = config.baseUrl.replaceFirst("http", "ws") + "v1/ws"
                    val req = Request.Builder().url(url).header("Authorization", "Bearer $token").build()
                    socket = client.newWebSocket(req, listener(onOpen = { backoffMs = 1_000L }, onClosed = { closed.complete(Unit) }))
                    closed.await()
                    socket = null
                }
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
            }
        }
    }

    fun stop() {
        loop?.cancel()
        socket?.close(1000, "bye")
        socket = null
    }

    /** Drivers: report location. Dropped silently if not connected. */
    fun sendLocation(lat: Double, lng: Double) {
        socket?.send("""{"type":"location","lat":$lat,"lng":$lng}""")
    }

    private fun listener(onOpen: () -> Unit, onClosed: () -> Unit) = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) = onOpen()
        override fun onMessage(webSocket: WebSocket, text: String) {
            parse(text)?.let { _events.tryEmit(it) }
        }
        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = onClosed()
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = onClosed()
    }

    private fun parse(text: String): ServerEvent? = parseServerEvent(text, json)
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
        // Planned trips only say which trip changed: booking.requested, trip.cancelled, ...
        (type.startsWith("booking.") || type.startsWith("trip.")) && type != "trip.location" && "trip_id" in data.jsonObject ->
            ServerEvent.PlannedTripChanged(type, data.jsonObject["trip_id"]!!.jsonPrimitive.content)
        // booking.approved, declined, released and expired name the booking, not the trip.
        type.startsWith("booking.") && "booking_id" in data.jsonObject ->
            ServerEvent.BookingChanged(type, data.jsonObject["booking_id"]!!.jsonPrimitive.content)
        type.startsWith("trip.") -> ServerEvent.TripUpdated(type, json.decodeFromJsonElement(TripView.serializer(), data))
        else -> null
    }
}.getOrNull()
