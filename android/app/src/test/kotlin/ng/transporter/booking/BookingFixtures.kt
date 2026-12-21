package ng.transporter.booking

import ng.transporter.model.PassengerBooking
import ng.transporter.model.PayTo
import ng.transporter.model.PlannedDriverCard
import ng.transporter.model.PlannedStop
import ng.transporter.model.TripDetail
import ng.transporter.model.TripSegment
import java.time.Instant

internal val NOW: Instant = Instant.parse("2026-12-21T08:00:00Z")
internal const val PAY_BY = "2026-12-21T08:28:14Z"

private val driver = PlannedDriverCard(
    userId = "d1", name = "Adebayo O.", initials = "AO", rating = 4.9, idVerified = true, vehicleChecked = true,
    vehicleModel = "Corolla", vehicleColor = "Silver", plateNumber = "ABC 123 XY", vehicleType = "car",
)

internal fun booking(status: String, seats: Int = 2, trip: String = "published") = PassengerBooking(
    id = "b1", tripId = "t1", seats = seats, amountKobo = 1_500_000, status = status, tripStatus = trip,
    boardingCode = if (status == "confirmed") "4729" else null,
    payBy = if (status == "approved") PAY_BY else null,
    board = PlannedStop(seq = 1, name = "Jabi Park", city = "Abuja", at = "2026-12-24T07:30:00+01:00"),
    alight = PlannedStop(seq = 2, name = "Lokoja Market", city = "Lokoja", at = "2026-12-24T10:45:00+01:00"),
    driver = driver, boardM = 0, alightM = 200_000,
)

internal fun account(received: Long = 0) =
    PayTo("0123456789", "Transporter", "Kuda Bank", 1_500_000, received, PAY_BY)

internal fun trip(approval: String = "manual", left: Int = 3, status: String = "published", driverId: String = "d1") = TripDetail(
    id = "t1", driverId = driverId, status = status, approval = approval, departureAt = "2026-12-24T07:00:00+01:00", totalDistanceM = 400_000,
    stops = listOf(
        PlannedStop(seq = 1, name = "Kubwa", city = "Kubwa", at = "2026-12-24T07:00:00+01:00"),
        PlannedStop(seq = 2, name = "Lagos", city = "Lagos", at = "2026-12-24T15:00:00+01:00"),
    ),
    driver = driver, segment = TripSegment(50_000, 200_000, left, 750_000),
)
