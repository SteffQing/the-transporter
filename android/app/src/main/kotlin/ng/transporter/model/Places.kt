package ng.transporter.model

import kotlinx.serialization.Serializable

/**
 * A town, area, highway, junction or landmark from GET /v1/places/search.
 * [kind] labels what it is ("City", "Town", "Area", "Highway", "Road",
 * "Junction", "Bus station", "Market", ...); empty for recent pickups and
 * reverse-geocoded current locations.
 */
@Serializable
data class PlaceResult(
    val name: String = "",
    val area: String = "",
    val state: String = "",
    val kind: String = "",
    val lat: Double = 0.0,
    val lng: Double = 0.0,
) {
    val hasCoords: Boolean get() = lat != 0.0 || lng != 0.0

    /** "Lokoja, Kogi" style subtitle, prefixed with the kind: "Junction · Lokoja, Kogi". */
    val subtitle: String
        get() {
            val place = listOf(area, state)
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals(name, ignoreCase = true) }
                .distinctBy { it.lowercase() }
                .joinToString(", ")
            return listOf(kind.trim(), place).filter { it.isNotEmpty() }.joinToString(" · ")
        }
}

@Serializable
data class PlaceSearchResponse(val results: List<PlaceResult> = emptyList())

/** GET /v1/places/reverse: the town or city at the rider's coordinates. */
@Serializable
data class ReversePlaceResponse(val place: PlaceResult? = null)
