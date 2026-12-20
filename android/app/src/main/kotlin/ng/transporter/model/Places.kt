package ng.transporter.model

import kotlinx.serialization.Serializable

/** A town, city or area from GET /v1/places/search. */
@Serializable
data class PlaceResult(
    val name: String = "",
    val area: String = "",
    val state: String = "",
    val lat: Double = 0.0,
    val lng: Double = 0.0,
) {
    /** "Lokoja, Kogi" style subtitle. */
    val subtitle: String
        get() = listOf(area, state)
            .filter { it.isNotBlank() && !it.equals(name, ignoreCase = true) }
            .distinctBy { it.lowercase() }
            .joinToString(", ")
}

@Serializable
data class PlaceSearchResponse(val results: List<PlaceResult> = emptyList())

/** GET /v1/places/reverse: the town or city at the rider's coordinates. */
@Serializable
data class ReversePlaceResponse(val place: PlaceResult? = null)
