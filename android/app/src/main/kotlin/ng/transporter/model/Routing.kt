package ng.transporter.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A point snapped onto the nearest highway (GET /v1/routes `from` / `to`):
 * where the rider stands to wait for the driver, or gets off.
 */
@Serializable
data class RouteStand(
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val highway: String = "", // OSM road name or class: "Primary road", "Okene Road"
    val ref: String = "", // road number: "F119", "A123"
    @SerialName("distance_m") val distanceM: Int = 0, // how far the picked point is from the road
) {
    val hasCoords: Boolean get() = lat != 0.0 || lng != 0.0

    /** "Primary road · F119" (road name or class, then road number); empty when nothing was snapped. */
    val label: String
        get() = listOf(highway, ref)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
            .joinToString(" · ")
}

@Serializable
data class RoutePoint(val lat: Double = 0.0, val lng: Double = 0.0)

/** GET /v1/routes: driving route plus the snapped highway points at both ends. */
@Serializable
data class RouteResponse(
    val id: String = "",
    /** Who drew this road: "google", "ors", ... */
    val provider: String = "",
    @SerialName("distance_m") val distanceM: Int = 0,
    @SerialName("duration_s") val durationS: Int = 0,
    /** The main roads, e.g. "A2 and F126"; empty when the router named none. */
    val via: String = "",
    /** Extra time today's traffic adds. Null when the route came from a fallback that knows no traffic. */
    @SerialName("traffic_delay_s") val trafficDelayS: Int? = null,
    val geometry: List<RoutePoint> = emptyList(),
    val from: RouteStand = RouteStand(),
    val to: RouteStand = RouteStand(),
)

/** Alternatives returned when a driver is publishing a journey. */
@Serializable
data class RouteAlternativesResponse(val routes: List<RouteResponse> = emptyList())

/** "45m", "1h", "4h 47m", "< 1m" for a drive duration in seconds. */
fun formatDuration(seconds: Int): String {
    val minutes = ((seconds + 30) / 60).coerceAtLeast(0)
    if (minutes < 1) return "< 1m"
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        hours == 0 -> "${rest}m"
        rest == 0 -> "${hours}h"
        else -> "${hours}h ${rest}m"
    }
}

/** "850 m", "12.4 km", "322 km" for a distance in metres. */
fun formatDistance(meters: Int): String {
    if (meters < 1000) return "$meters m"
    val tenths = (meters + 50) / 100
    return if (tenths % 10 == 0) "${tenths / 10} km" else "${tenths / 10}.${tenths % 10} km"
}
