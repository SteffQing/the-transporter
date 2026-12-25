package ng.transporter.model

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.util.TimeZone

class PlannedTripsTest {
    private lateinit var originalZone: TimeZone

    @Before
    fun setUp() {
        originalZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(originalZone)
    }

    @Test
    fun tripDateBadge_showsUppercaseWeekdayAndDayOfMonth() {
        val iso = "2026-12-21T07:30:00+01:00" // 06:30 UTC, Monday 21 Dec 2026
        assertEquals("MON", formatWeekday(iso))
        assertEquals("21", formatDayOfMonth(iso))
        assertEquals("", formatWeekday("not-a-date"))
        assertEquals("", formatDayOfMonth("not-a-date"))
    }

    @Test
    fun tripWhen_saysTodayTomorrowOrTheDay() {
        val today = LocalDate.of(2026, 12, 21)
        assertEquals("Today, 06:30", formatTripWhen("2026-12-21T07:30:00+01:00", today))
        assertEquals("Tomorrow, 06:30", formatTripWhen("2026-12-22T07:30:00+01:00", today))
        assertEquals("Thu 24 Dec, 06:30", formatTripWhen("2026-12-24T07:30:00+01:00", today))
        assertEquals("", formatTripWhen("soon", today))
        assertEquals("Jabi Park", TripPlace(name = "Jabi Park").label)
    }

    @Test
    fun departure_countsDownInWords() {
        val now = Instant.parse("2026-12-21T06:00:00Z")
        assertEquals("Leaves in 40 minutes, at 06:40", formatDeparture("2026-12-21T06:40:00Z", now))
        assertEquals("Leaves in 1 minute, at 06:01", formatDeparture("2026-12-21T06:01:00Z", now))
        assertEquals("Leaves in 1 hour 30 min, at 07:30", formatDeparture("2026-12-21T07:30:00Z", now))
        assertEquals("Leaves in 2 hours, at 08:00", formatDeparture("2026-12-21T08:00:00Z", now))
        assertEquals("Today at 14:00", formatDeparture("2026-12-21T14:00:00Z", now))
        assertEquals("Tomorrow at 07:30", formatDeparture("2026-12-22T07:30:00Z", now))
        assertEquals("Thursday at 07:30, in 3 days", formatDeparture("2026-12-24T07:30:00Z", now))
        assertEquals("Mon 4 Jan at 07:30, in 14 days", formatDeparture("2027-01-04T07:30:00Z", now))
        assertEquals("Was due to leave at 05:50", formatDeparture("2026-12-21T05:50:00Z", now))
        assertEquals("", formatDeparture("soon", now))
    }

    @Test
    fun driverBooking_knowsWhereItsRiderIs() {
        val b = DriverBookingRequest(id = "b", status = "confirmed", passengerName = "Ada Musa Obi")
        assertEquals("AM", b.initials)
        assertEquals("Ada", b.firstName)
        assertTrue(b.isWaiting)
        assertTrue(b.copy(boardedAt = "x").onBoard)
        assertFalse(b.copy(noShowAt = "x").isWaiting)
        assertFalse(b.copy(status = "approved").isWaiting)
    }

    @Test
    fun rideRowFormats_showDayMonthTimeAndMonthHeading() {
        val iso = "2026-12-21T07:30:00+01:00" // 06:30 UTC
        assertEquals("21 Dec, 06:30", formatRideWhen(iso))
        assertEquals("December 2026", formatRideMonth(iso))
        assertEquals("", formatRideWhen(""))
        assertEquals("", formatRideMonth("not-a-date"))
    }

    @Test
    fun formatTripDay_saysTodayTomorrowOrTheDaysAhead() {
        val today = LocalDate.of(2026, 12, 20)
        assertEquals("Today", formatTripDay("2026-12-20T10:00:00Z", today))
        assertEquals("Tomorrow", formatTripDay("2026-12-21T10:00:00Z", today))
        assertEquals("Tue 22 Dec · in 2 days", formatTripDay("2026-12-22T10:00:00Z", today))
        assertEquals("", formatTripDay("", today))
    }

    @Test
    fun driverCard_vehicle_joinsColourAndModel() {
        assertEquals("Silver Camry", PlannedDriverCard(vehicleColor = "Silver", vehicleModel = "Camry").vehicle)
        assertEquals("Toyota", PlannedDriverCard(vehicleMake = "Toyota").vehicle)
        assertEquals("", PlannedDriverCard(vehicleColor = " ", vehicleModel = "").vehicle)
    }

    @Test
    fun booking_isUpcoming_onlyWhilePendingApprovedOrConfirmed_onALiveTrip() {
        fun b(status: String, trip: String = "published") = PassengerBooking(id = "b", status = status, tripStatus = trip)
        assertTrue(b("pending").isUpcoming)
        assertTrue(b("approved").isUpcoming)
        assertTrue(b("confirmed").isUpcoming)
        assertTrue(b("confirmed", "in_progress").isUpcoming)
        assertFalse(b("completed", "completed").isUpcoming)
        assertFalse(b("declined").isUpcoming)
        assertFalse(b("confirmed", "cancelled").isUpcoming)
    }

    @Test
    fun payBy_namesTheDayOnlyWhenItIsNotToday() {
        val today = LocalDate.of(2026, 12, 21)
        assertEquals("Pay by 14:20", formatPayBy("2026-12-21T14:20:00Z", today))
        assertEquals("Pay by 22 Dec, 14:20", formatPayBy("2026-12-22T14:20:00Z", today))
        assertEquals("", formatPayBy("soon", today))
    }

    @Test
    fun refund_isOnlyKnownWhenTheApiSaysSo() {
        val b = PassengerBooking(id = "b", amountKobo = 750000)
        assertEquals(450000L, b.copy(status = "no_show", noShowFeeKobo = 300000).refundedKobo)
        assertNull(b.copy(status = "no_show").refundedKobo)
        assertNull(b.copy(status = "cancelled").refundedKobo)
        assertNull(b.copy(status = "completed").refundedKobo)
    }

    @Test
    fun booking_statusLabel_isSentenceCaseWords() {
        assertEquals("Confirmed", PassengerBooking(id = "b", status = "confirmed").statusLabel)
        assertEquals("Missed", PassengerBooking(id = "b", status = "no_show").statusLabel)
        assertEquals("Not paid in time", PassengerBooking(id = "b", status = "released").statusLabel)
        assertEquals("Weird", PassengerBooking(id = "b", status = "weird").statusLabel)
    }
}
