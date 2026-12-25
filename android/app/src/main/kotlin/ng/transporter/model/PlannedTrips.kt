package ng.transporter.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

// Planned-trips API (docs/api.md): drivers publish a trip, passengers book a
// seat on a segment. These match GET /v1/bookings and GET /v1/trips/search.

@Serializable
data class PlannedStop(
    val seq: Int = 0,
    val name: String = "",
    val area: String = "",
    val city: String = "",
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val at: String = "",
    /** Metres along the trip's road from its start; 0 when the server doesn't say. */
    @SerialName("distance_from_start_m") val distanceFromStartM: Int = 0,
) {
    val place: String get() = city.ifBlank { name }

    /** True when the stop came with coordinates (so it can be put on the map). */
    val hasCoords: Boolean get() = lat != 0.0 || lng != 0.0
}

@Serializable
data class PlannedDriverCard(
    @SerialName("user_id") val userId: String = "",
    val name: String = "",
    val initials: String = "",
    val photo: String? = null,
    val rating: Double? = null,
    val trips: Int = 0,
    @SerialName("id_verified") val idVerified: Boolean = false,
    @SerialName("vehicle_checked") val vehicleChecked: Boolean = false,
    @SerialName("vehicle_make") val vehicleMake: String = "",
    @SerialName("vehicle_model") val vehicleModel: String = "",
    @SerialName("vehicle_color") val vehicleColor: String = "",
    @SerialName("plate_number") val plateNumber: String = "",
    /** "car", "suv", "minibus" or "bus". */
    @SerialName("vehicle_type") val vehicleType: String? = null,
) {
    /** "Silver Camry" for the boarding pass. */
    val vehicle: String
        get() = listOf(vehicleColor, vehicleModel).filter { it.isNotBlank() }.joinToString(" ").ifBlank { vehicleMake }
}

/** Cancel less than [withinMinutes] before pickup and [refundPct] percent comes back. */
@Serializable
data class CancelRule(
    @SerialName("within_minutes") val withinMinutes: Int,
    @SerialName("refund_pct") val refundPct: Int,
)

@Serializable
data class PassengerBooking(
    val id: String,
    @SerialName("trip_id") val tripId: String = "",
    val seats: Int = 1,
    @SerialName("amount_kobo") val amountKobo: Long = 0,
    val status: String = "",
    @SerialName("boarding_code") val boardingCode: String? = null,
    val board: PlannedStop = PlannedStop(),
    val alight: PlannedStop = PlannedStop(),
    @SerialName("trip_status") val tripStatus: String = "",
    val driver: PlannedDriverCard = PlannedDriverCard(),
    /** When an approved seat is given up if it hasn't been paid for. */
    @SerialName("pay_by") val payBy: String? = null,
    /** What was kept after a no-show; the rest went back. */
    @SerialName("no_show_fee_kobo") val noShowFeeKobo: Long? = null,
    /** Metres along the trip's road where the rider gets in and out. */
    @SerialName("board_m") val boardM: Int = 0,
    @SerialName("alight_m") val alightM: Int = 0,
    /** Set once the driver has entered the boarding code. */
    @SerialName("boarded_at") val boardedAt: String? = null,
    /** Set when the driver reported the rider missing at the stop. */
    @SerialName("no_show_at") val noShowAt: String? = null,
    @SerialName("cancel_reason") val cancelReason: String? = null,
    /** What is going back to the rider, or null when nothing is. */
    @SerialName("refund_kobo") val refundKobo: Long? = null,
    /** null, "ready" (theirs to withdraw), "requested" (being checked), "queued", "sent" or "failed". */
    @SerialName("refund_status") val refundStatus: String? = null,
    /** What comes back if they cancel now; null unless it is paid and can still be cancelled. */
    @SerialName("cancel_refund_kobo") val cancelRefundKobo: Long? = null,
    /** Late-cancellation rules, shortest notice first. Empty: everything always comes back. */
    @SerialName("late_cancel") val lateCancel: List<CancelRule> = emptyList(),
    /** Stars the rider gave the driver, if any. */
    @SerialName("my_rating") val myRating: Int? = null,
    /** The live "Share my trip" link, on the booking's own page only. */
    @SerialName("share_url") val shareUrl: String? = null,
) {
    /**
     * What came back to the rider, or null when the API doesn't say. It only does
     * for a no-show: a cancelled booking doesn't tell if it had been paid for.
     */
    val refundedKobo: Long?
        get() = if (status == "no_show" && noShowFeeKobo != null) amountKobo - noShowFeeKobo else null

    /** Still ahead: the driver hasn't answered yet, the seat is held, or it's paid. */
    val isUpcoming: Boolean
        get() = status in setOf("pending", "approved", "confirmed") && tripStatus in setOf("published", "in_progress")

    val statusLabel: String
        get() = when (status) {
            "confirmed" -> "Confirmed"
            "approved" -> "To pay"
            "pending" -> "Waiting for driver"
            "completed" -> "Completed"
            "cancelled" -> "Cancelled"
            "declined" -> "Driver said no"
            "released" -> "Not paid in time"
            "expired" -> "No answer"
            "no_show" -> "Missed"
            else -> status.replaceFirstChar { it.uppercase() }
        }
}

@Serializable
data class BookingsResponse(val bookings: List<PassengerBooking> = emptyList())

/** A link to follow one paid booking, for someone the passenger trusts. */
@Serializable
data class ShareLink(val token: String, val url: String)

/** A driver's own published journey plus request and confirmed-seat counts. */
@Serializable
data class DriverPublishedTrip(
    val id: String,
    val status: String = "published",
    val approval: String = "manual",
    @SerialName("departure_at") val departureAt: String = "",
    @SerialName("seats_total") val seatsTotal: Int = 0,
    @SerialName("contribution_kobo") val contributionKobo: Long = 0,
    @SerialName("total_distance_m") val totalDistanceM: Int = 0,
    val stops: List<PlannedStop> = emptyList(),
    @SerialName("pending_requests") val pendingRequests: Int = 0,
    @SerialName("seats_confirmed") val seatsConfirmed: Int = 0,
) {
    /** Published or under way, so not in the past yet. */
    val isAhead: Boolean get() = status == "published" || status == "in_progress"
    val title: String get() = "${origin?.place.orEmpty()} to ${destination?.place.orEmpty()}"
    val origin: PlannedStop? get() = stops.minByOrNull { it.seq }
    val destination: PlannedStop? get() = stops.maxByOrNull { it.seq }
}

@Serializable
data class DriverTripsResponse(val trips: List<DriverPublishedTrip> = emptyList())

@Serializable
data class DriverBookingRequest(
    val id: String,
    @SerialName("trip_id") val tripId: String = "",
    @SerialName("passenger_id") val passengerId: String = "",
    val seats: Int = 1,
    @SerialName("amount_kobo") val amountKobo: Long = 0,
    val status: String = "",
    @SerialName("passenger_name") val passengerName: String = "",
    @SerialName("passenger_rating") val passengerRating: Double? = null,
    @SerialName("passenger_verified") val passengerVerified: Boolean = false,
    val board: PlannedStop = PlannedStop(),
    val alight: PlannedStop = PlannedStop(),
    @SerialName("boarded_at") val boardedAt: String? = null,
    @SerialName("no_show_at") val noShowAt: String? = null,
    /** Stars the driver gave this rider, if any. */
    @SerialName("my_rating") val myRating: Int? = null,
) {
    val firstName: String get() = passengerName.trim().substringBefore(' ').ifBlank { "This rider" }

    val initials: String
        get() = passengerName.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }

    /** Paid and in the car. */
    val onBoard: Boolean get() = status == "confirmed" && boardedAt != null

    /** Paid, but neither picked up nor reported missing. */
    val isWaiting: Boolean get() = status == "confirmed" && boardedAt == null && noShowAt == null
}

@Serializable
data class DriverBookingRequestsResponse(val bookings: List<DriverBookingRequest> = emptyList())

@Serializable
data class SearchResult(
    @SerialName("trip_id") val tripId: String = "",
    val approval: String = "manual", // "manual" or "auto"
    val board: PlannedStop = PlannedStop(),
    val alight: PlannedStop = PlannedStop(),
    val driver: PlannedDriverCard = PlannedDriverCard(),
    @SerialName("seats_left") val seatsLeft: Int = 0,
    @SerialName("price_kobo") val priceKobo: Long = 0,
) {
    val instantApproval: Boolean get() = approval == "auto"
}

@Serializable
data class SearchResultsResponse(val results: List<SearchResult> = emptyList())

/** Where a published journey starts or ends. */
@Serializable
data class TripPlace(
    val name: String = "",
    val area: String = "",
    val city: String = "",
    val lat: Double = 0.0,
    val lng: Double = 0.0,
) {
    val label: String get() = city.ifBlank { name }
}

/** A journey passing near the rider, from GET /v1/trips/nearby. */
@Serializable
data class NearbyTrip(
    @SerialName("trip_id") val tripId: String = "",
    val approval: String = "manual",
    val from: TripPlace = TripPlace(),
    val to: TripPlace = TripPlace(),
    @SerialName("departure_at") val departureAt: String = "",
    @SerialName("arrival_at") val arrivalAt: String = "",
    @SerialName("distance_from_user_m") val distanceFromUserM: Int = 0,
    @SerialName("seats_left") val seatsLeft: Int = 0,
    @SerialName("contribution_kobo") val contributionKobo: Long = 0,
    val driver: PlannedDriverCard = PlannedDriverCard(),
)

@Serializable
data class NearbyTripsResponse(val results: List<NearbyTrip> = emptyList())

fun parseStopTime(iso: String): OffsetDateTime? = runCatching { OffsetDateTime.parse(iso) }.getOrNull()

/** "07:30" in the device's time zone. */
fun formatStopTime(iso: String): String =
    parseStopTime(iso)?.atZoneSameInstant(ZoneId.systemDefault())?.format(DateTimeFormatter.ofPattern("HH:mm")) ?: ""

/** "THU" for the trip date badge, in the device's time zone. */
fun formatWeekday(iso: String): String =
    parseStopTime(iso)?.atZoneSameInstant(ZoneId.systemDefault())
        ?.format(DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH))?.uppercase(Locale.ENGLISH) ?: ""

/** "10" for the trip date badge, in the device's time zone. */
fun formatDayOfMonth(iso: String): String =
    parseStopTime(iso)?.atZoneSameInstant(ZoneId.systemDefault())
        ?.format(DateTimeFormatter.ofPattern("d", Locale.ENGLISH)) ?: ""

/** "21 Dec, 07:30" for a ride row in My rides, in the device's time zone. */
fun formatRideWhen(iso: String): String =
    parseStopTime(iso)?.atZoneSameInstant(ZoneId.systemDefault())
        ?.format(DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH)) ?: ""

/** "Today, 14:00", "Tomorrow, 08:00" or "Thu 24 Dec, 07:30", in the device's time zone. */
fun formatTripWhen(iso: String, today: LocalDate = LocalDate.now()): String {
    val at = parseStopTime(iso)?.atZoneSameInstant(ZoneId.systemDefault()) ?: return ""
    val day = when (ChronoUnit.DAYS.between(today, at.toLocalDate())) {
        0L -> "Today"
        1L -> "Tomorrow"
        else -> at.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))
    }
    return "$day, " + at.format(DateTimeFormatter.ofPattern("HH:mm"))
}

/** "Pay by 14:20", or "Pay by 22 Dec, 14:20" when that isn't today, in the device's time zone. */
fun formatPayBy(iso: String, today: LocalDate = LocalDate.now()): String {
    val at = parseStopTime(iso)?.atZoneSameInstant(ZoneId.systemDefault()) ?: return ""
    return "Pay by " + if (at.toLocalDate() == today) formatStopTime(iso) else formatRideWhen(iso)
}

/** A driver can start a trip from this long before it leaves (docs/api.md). */
const val START_WINDOW_MINUTES = 120L

/** Minutes until [iso]; negative once it has passed, null when it can't be read. */
fun minutesUntil(iso: String, now: Instant): Long? =
    parseStopTime(iso)?.let { ChronoUnit.MINUTES.between(now, it.toInstant()) }

/** "Leaves in 40 minutes, at 07:30", "Tomorrow at 07:30" or "Thursday at 07:30, in 3 days", in the device's time zone. */
fun formatDeparture(iso: String, now: Instant): String {
    val at = parseStopTime(iso)?.atZoneSameInstant(ZoneId.systemDefault()) ?: return ""
    val time = at.format(DateTimeFormatter.ofPattern("HH:mm"))
    val minutes = ChronoUnit.MINUTES.between(now, at.toInstant())
    val days = ChronoUnit.DAYS.between(now.atZone(ZoneId.systemDefault()).toLocalDate(), at.toLocalDate())
    return when {
        minutes < 0 -> "Was due to leave at $time"
        minutes == 0L -> "Leaves now, at $time"
        minutes < 60 -> "Leaves in $minutes ${if (minutes == 1L) "minute" else "minutes"}, at $time"
        minutes <= START_WINDOW_MINUTES -> {
            val rest = minutes % 60
            val hours = if (minutes / 60 == 1L) "1 hour" else "${minutes / 60} hours"
            "Leaves in $hours" + (if (rest == 0L) "" else " $rest min") + ", at $time"
        }
        days == 0L -> "Today at $time"
        days == 1L -> "Tomorrow at $time"
        days < 7 -> at.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)) + " at $time, in $days days"
        else -> at.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)) + " at $time, in $days days"
    }
}

/** "December 2026" month heading for a ride row, in the device's time zone. */
fun formatRideMonth(iso: String): String =
    parseStopTime(iso)?.atZoneSameInstant(ZoneId.systemDefault())
        ?.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)) ?: ""

/** "Today", "Tomorrow" or "Thu 10 Dec · in 2 days". */
fun formatTripDay(iso: String, today: LocalDate = LocalDate.now()): String {
    val date = parseStopTime(iso)?.atZoneSameInstant(ZoneId.systemDefault())?.toLocalDate() ?: return ""
    val day = date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))
    return when (val days = ChronoUnit.DAYS.between(today, date).toInt()) {
        0 -> "Today"
        1 -> "Tomorrow"
        in 2..99 -> "$day · in $days days"
        else -> day
    }
}
