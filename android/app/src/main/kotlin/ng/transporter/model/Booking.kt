package ng.transporter.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Duration

/** GET /v1/trips/{id}: a published journey, its driver, and the rider's own stretch of it. */
@Serializable
data class TripDetail(
    val id: String = "",
    @SerialName("driver_id") val driverId: String = "",
    val status: String = "",
    val approval: String = "manual",
    @SerialName("departure_at") val departureAt: String = "",
    @SerialName("total_distance_m") val totalDistanceM: Int = 0,
    val notes: String = "",
    val stops: List<PlannedStop> = emptyList(),
    val driver: PlannedDriverCard = PlannedDriverCard(),
    val segment: TripSegment? = null,
    /** Where the driver is, only while the trip is in progress and only for people on it. */
    val location: LiveLocation? = null,
) {
    val origin: PlannedStop? get() = stops.minByOrNull { it.seq }
    val destination: PlannedStop? get() = stops.maxByOrNull { it.seq }

    /** When the car passes a point on its road, by distance, as the server works it out. */
    fun timeAt(metres: Int): String {
        val start = parseStopTime(origin?.at.orEmpty()) ?: return ""
        val end = parseStopTime(destination?.at.orEmpty()) ?: return ""
        if (totalDistanceM <= 0) return start.toString()
        val share = metres.coerceIn(0, totalDistanceM).toDouble() / totalDistanceM
        return start.plusSeconds((Duration.between(start, end).seconds * share).toLong()).toString()
    }
}

@Serializable
data class TripSegment(
    @SerialName("board_m") val boardM: Int = 0,
    @SerialName("alight_m") val alightM: Int = 0,
    @SerialName("seats_left") val seatsLeft: Int = 0,
    /** Per seat, for this stretch only. */
    @SerialName("price_kobo") val priceKobo: Long = 0,
)

/** The bank account made for one booking. */
@Serializable
data class PayTo(
    @SerialName("account_number") val accountNumber: String,
    @SerialName("account_name") val accountName: String = "",
    @SerialName("bank_name") val bankName: String = "",
    @SerialName("amount_kobo") val amountKobo: Long,
    @SerialName("received_kobo") val receivedKobo: Long = 0,
    @SerialName("expires_at") val expiresAt: String = "",
) {
    val missingKobo: Long get() = (amountKobo - receivedKobo).coerceAtLeast(0)
}

@Serializable data class PayResponse(@SerialName("pay_to") val payTo: PayTo)
