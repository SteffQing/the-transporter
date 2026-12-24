package ng.transporter.network

import kotlinx.serialization.json.Json
import ng.transporter.model.LatLng
import ng.transporter.model.ServerEvent
import ng.transporter.model.TripStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class RealtimeParsingTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    @Test
    fun parsesDriverLocation() {
        val e = parseServerEvent("""{"type":"driver.location","data":{"lat":7.8,"lng":6.74}}""", json)
        assertEquals(ServerEvent.DriverLocation(LatLng(7.8, 6.74)), e)
    }

    @Test
    fun parsesTripLocation_withWhenItWasTaken() {
        val e = parseServerEvent("""{"type":"trip.location","data":{"trip_id":"t1","lat":7.8,"lng":6.74,"at":"2026-12-25T10:00:00.123456789Z"}}""", json)
        assertEquals(ServerEvent.TripLocation("t1", LatLng(7.8, 6.74), Instant.parse("2026-12-25T10:00:00.123456789Z")), e)
    }

    @Test
    fun parsesTripLocation_fromAnOlderServer_withoutATime() {
        val e = parseServerEvent("""{"type":"trip.location","data":{"trip_id":"t1","lat":7.8,"lng":6.74}}""", json)
        assertEquals(ServerEvent.TripLocation("t1", LatLng(7.8, 6.74), null), e)
    }

    @Test
    fun parsesOfferExpired() {
        val e = parseServerEvent("""{"type":"trip.offer_expired","data":{"trip_id":"t1"}}""", json)
        assertEquals(ServerEvent.OfferExpired("t1"), e)
    }

    @Test
    fun parsesOffer() {
        val text = """{"type":"trip.offer","data":{
            "trip":{"id":"t1","rider_id":"u1","pickup_point_id":1,"dropoff_point_id":2,"seats":2,
                    "status":"requested","fare_kobo":85000,"payment_method":"wallet"},
            "pickup_name":"Ganaja","dropoff_name":"Felele","distance_to_pickup_m":1200,"expires_in_s":15}}"""
        val e = parseServerEvent(text, json) as ServerEvent.Offer
        assertEquals("t1", e.offer.trip.id)
        assertEquals("Ganaja", e.offer.pickupName)
        assertEquals("Felele", e.offer.dropoffName)
        assertEquals(1200, e.offer.distanceToPickupM)
        assertEquals(15, e.offer.expiresInS)
    }

    @Test
    fun parsesAnyTripEventAsTripUpdated() {
        val text = """{"type":"trip.started","data":{
            "id":"t1","rider_id":"u1","pickup_point_id":1,"dropoff_point_id":2,"seats":1,
            "status":"in_progress","fare_kobo":85000,"payment_method":"cash","extra":"ignored"}}"""
        val e = parseServerEvent(text, json) as ServerEvent.TripUpdated
        assertEquals("trip.started", e.type)
        assertEquals(TripStatus.IN_PROGRESS, e.trip.status)
    }

    @Test
    fun plannedTripEvents_onlySayWhichTripChanged() {
        assertEquals(
            ServerEvent.PlannedTripChanged("booking.requested", "t1"),
            parseServerEvent("""{"type":"booking.requested","data":{"trip_id":"t1","booking_id":"b1"}}""", json),
        )
        assertEquals(
            ServerEvent.PlannedTripChanged("trip.cancelled", "t1"),
            parseServerEvent("""{"type":"trip.cancelled","data":{"trip_id":"t1","reason":"not started in time"}}""", json),
        )
        assertNull(parseServerEvent("""{"type":"booking.approved","data":{"pay_by":"2026-12-24T07:00:00Z"}}""", json))
        // trip.location is the live position, not a change to fetch.
        assertEquals(
            ServerEvent.TripLocation("t1", LatLng(7.8, 6.7), null),
            parseServerEvent("""{"type":"trip.location","data":{"trip_id":"t1","lat":7.8,"lng":6.7}}""", json),
        )
    }

    @Test
    fun bookingAnswers_nameTheBookingBecauseTheServerSendsNoTrip() {
        // booking.approved carries pay_by; declined, released and expired only the booking id (docs/api.md).
        assertEquals(
            ServerEvent.BookingChanged("booking.approved", "b1"),
            parseServerEvent("""{"type":"booking.approved","data":{"booking_id":"b1","pay_by":"2026-12-24T07:00:00Z"}}""", json),
        )
        for (type in listOf("booking.declined", "booking.released", "booking.expired")) {
            assertEquals(ServerEvent.BookingChanged(type, "b2"), parseServerEvent("""{"type":"$type","data":{"booking_id":"b2"}}""", json))
        }
        // With a trip as well, the trip event stays as it was.
        assertEquals(
            ServerEvent.PlannedTripChanged("booking.confirmed", "t1"),
            parseServerEvent("""{"type":"booking.confirmed","data":{"trip_id":"t1","booking_id":"b1"}}""", json),
        )
    }

    @Test
    fun ignoresUnknownTypesMalformedJsonAndIncompleteEvents() {
        assertNull(parseServerEvent("""{"type":"heartbeat","data":{}}""", json))
        assertNull(parseServerEvent("not json", json))
        assertNull(parseServerEvent("""{"type":"trip.offer","data":{}}""", json))
        assertNull(parseServerEvent("""{"data":{}}""", json))
    }
}
