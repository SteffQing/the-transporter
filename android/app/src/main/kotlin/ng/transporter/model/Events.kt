package ng.transporter.model

import java.time.Instant

/** Events pushed over the WebSocket, already decoded. See docs/api.md. */
sealed interface ServerEvent {
    data class Offer(val offer: TripOffer) : ServerEvent
    data class OfferExpired(val tripId: String) : ServerEvent
    /** Any trip status change (matched, arrived, started, completed, cancelled, no drivers). */
    data class TripUpdated(val type: String, val trip: TripView) : ServerEvent
    /** Something changed on a planned trip; fetch it again over REST for the details. */
    data class PlannedTripChanged(val type: String, val tripId: String) : ServerEvent
    /** A booking answer (approved, declined, released, expired, ...) that names the booking but not its trip. */
    data class BookingChanged(val type: String, val bookingId: String) : ServerEvent
    /** There is something new behind the bell. */
    data object NotificationArrived : ServerEvent
    data class DriverLocation(val location: LatLng) : ServerEvent
    /** trip.location: where the driver of a trip in progress is. [at] is the server's time; null from an older server. */
    data class TripLocation(val tripId: String, val position: LatLng, val at: Instant?) : ServerEvent
    /**
     * Sent by [ng.transporter.network.RealtimeClient] itself, not the server: the socket is
     * back after being down. Events missed meanwhile are not replayed, so anything that
     * shows trips or bookings looks again over REST when it sees this.
     */
    data object Reconnected : ServerEvent
}
