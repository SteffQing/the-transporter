package ng.transporter.model

/** Streets wind: a straight line is about this much shorter than the walk. */
private const val STREET_FACTOR = 1.3
private const val WALK_M_PER_MIN = 80.0
/** Beyond this it's no longer a walk. */
private const val WALKABLE_M = 2_500
private const val RIGHT_THERE_M = 100

/** How far a pick-up or drop-off point is from the place they chose, from the straight-line distance. */
data class RideWalk(val toPickupM: Int? = null, val fromDropoffM: Int? = null)

/**
 * "1.2 km from your start, about 20 min on foot", or that it needs a ride when it's too far to
 * walk. [from] finishes the sentence: "your start", "where you're going".
 */
fun walkWords(straightM: Int, from: String): String = when {
    straightM < RIGHT_THERE_M -> "Right by $from"
    straightM <= WALKABLE_M -> {
        val minutes = (straightM * STREET_FACTOR / WALK_M_PER_MIN).toInt().coerceAtLeast(1)
        "${formatDistance(straightM)} from $from, about $minutes min on foot"
    }
    else -> "${formatDistance(straightM)} from $from, too far to walk"
}
