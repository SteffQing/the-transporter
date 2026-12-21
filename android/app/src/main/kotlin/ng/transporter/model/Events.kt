package ng.transporter.model

/** Events pushed over the WebSocket, already decoded. See docs/api.md. */
sealed interface ServerEvent {
    data class Offer(val offer: TripOffer) : ServerEvent
    data class OfferExpired(val tripId: String) : ServerEvent
    /** Any trip status change (matched, arrived, started, completed, cancelled, no drivers). */
    data class TripUpdated(val type: String, val trip: TripView) : ServerEvent
    /** Something changed on a planned trip; fetch it again over REST for the details. */
    data class PlannedTripChanged(val type: String, val tripId: String) : ServerEvent
    data class DriverLocation(val location: LatLng) : ServerEvent
}
