package ng.transporter.model

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** A driver's position and when it was true, in ms on this phone's clock. */
data class LiveFix(val position: LatLng, val atMs: Long)

/** How far a driver's position can be trusted. */
enum class FixState {
    /** Fresh: the pin looks live and pulses. */
    LIVE,
    /** Older than [FIX_STALE_AFTER_MS], or the connection is down: dimmed, no pulse. */
    STALE,
    /** Older than [FIX_LOST_AFTER_MS]: dimmed, and the words say it is lost. */
    LOST,
    /** No position at all: no pin. */
    NONE,
}

/** A driver's phone reports every 5 to 30 seconds, so a minute without news means it stopped. */
const val FIX_STALE_AFTER_MS = 60_000L

/** Five minutes without news: at road speed the car may be several kilometres away. */
const val FIX_LOST_AFTER_MS = 5 * 60_000L

/** GET /v1/trips/{id} `location`: the latest position, for people on a trip in progress. */
@Serializable
data class LiveLocation(val lat: Double, val lng: Double, val at: String = "")

fun fixState(fix: LiveFix?, nowMs: Long, connected: Boolean = true): FixState {
    if (fix == null) return FixState.NONE
    val age = (nowMs - fix.atMs).coerceAtLeast(0)
    return when {
        age > FIX_LOST_AFTER_MS -> FixState.LOST
        age > FIX_STALE_AFTER_MS || !connected -> FixState.STALE
        else -> FixState.LIVE
    }
}

/** "Updated 20 s ago" while fresh; otherwise plainly since when nothing came. [none] is said when there is no position. */
fun fixWords(fix: LiveFix?, nowMs: Long, none: String, connected: Boolean = true, zone: ZoneId = ZoneId.systemDefault()): String {
    if (fix == null) return none
    val age = (nowMs - fix.atMs).coerceAtLeast(0)
    val since = Instant.ofEpochMilli(fix.atMs).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"))
    return when (fixState(fix, nowMs, connected)) {
        FixState.NONE -> none
        FixState.LIVE -> if (age < JUST_NOW_MS) "Updated just now" else "Updated ${age / SECOND_MS} s ago"
        FixState.STALE ->
            if (!connected && age <= FIX_STALE_AFTER_MS) "Reconnecting. Location hasn't updated since $since."
            else "Location hasn't updated since $since."
        FixState.LOST -> "Location lost. Last seen at $since."
    }
}

private const val SECOND_MS = 1_000L
private const val JUST_NOW_MS = 5_000L

/**
 * Turns positions from the socket and from REST into [LiveFix]es on this phone's clock.
 * A socket position is relayed the moment the driver sends it, so its arrival time is
 * when it was true; the gap between that and the server's `at` is how far this phone's
 * clock is off, and is used to read the `at` of a REST answer. A phone set minutes
 * wrong would otherwise call a fresh position old, or an old one fresh.
 */
class FixClock(private val now: () -> Long) {
    private var skewMs = 0L

    fun fromSocket(e: ServerEvent.TripLocation): LiveFix {
        val got = now()
        e.at?.let { skewMs = got - it.toEpochMilli() }
        return LiveFix(e.position, got)
    }

    /** Null when the server didn't say when: a position of unknown age is not shown as live. */
    fun fromServer(loc: LiveLocation): LiveFix? {
        val at = parseStopTime(loc.at)?.toInstant() ?: return null
        return LiveFix(LatLng(loc.lat, loc.lng), minOf(at.toEpochMilli() + skewMs, now()))
    }
}
