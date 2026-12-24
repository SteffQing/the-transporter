package ng.transporter.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Money is always kobo (100 kobo = N1). Use formatNaira() to display it.

@Serializable
data class Session(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("user_id") val userId: String,
    val role: String,
)

@Serializable
data class User(
    val id: String,
    val email: String,
    val phone: String? = null,
    @SerialName("full_name") val fullName: String,
    val role: String,
    /** Names a file on our server; null shows initials. */
    val photo: String? = null,
    /** "pending", "approved" or "suspended" for a driver; null for everyone else and from older servers. */
    @SerialName("driver_status") val driverStatus: String? = null,
)

@Serializable
data class PickupPoint(
    val id: Long,
    val name: String,
    val area: String,
    val city: String,
    val lat: Double,
    val lng: Double,
    val active: Boolean = true,
)

@Serializable
data class Quote(
    @SerialName("fare_kobo") val fareKobo: Long,
    @SerialName("distance_m") val distanceM: Int,
    @SerialName("duration_s") val durationS: Int,
    val seats: Int,
    val estimated: Boolean,
)

@Serializable
enum class TripStatus {
    @SerialName("requested") REQUESTED,
    @SerialName("matched") MATCHED,
    @SerialName("driver_arrived") DRIVER_ARRIVED,
    @SerialName("in_progress") IN_PROGRESS,
    @SerialName("completed") COMPLETED,
    @SerialName("cancelled") CANCELLED;

    val isOpen get() = this != COMPLETED && this != CANCELLED
}

@Serializable
data class Trip(
    val id: String,
    @SerialName("rider_id") val riderId: String,
    @SerialName("driver_id") val driverId: String? = null,
    @SerialName("pickup_point_id") val pickupPointId: Long,
    @SerialName("dropoff_point_id") val dropoffPointId: Long,
    val seats: Int,
    val status: TripStatus,
    @SerialName("fare_kobo") val fareKobo: Long,
    @SerialName("payment_method") val paymentMethod: String,
    @SerialName("cancel_reason") val cancelReason: String? = null,
)

@Serializable
data class DriverInfo(
    @SerialName("user_id") val userId: String,
    @SerialName("full_name") val fullName: String,
    val phone: String? = null,
    @SerialName("vehicle_make") val vehicleMake: String,
    @SerialName("vehicle_model") val vehicleModel: String,
    @SerialName("vehicle_color") val vehicleColor: String,
    @SerialName("plate_number") val plateNumber: String,
)

@Serializable
data class LatLng(val lat: Double, val lng: Double)

/** GET /v1/trips/{id}: the trip plus driver details once matched. */
@Serializable
data class TripView(
    val id: String,
    @SerialName("rider_id") val riderId: String,
    @SerialName("driver_id") val driverId: String? = null,
    @SerialName("pickup_point_id") val pickupPointId: Long,
    @SerialName("dropoff_point_id") val dropoffPointId: Long,
    val seats: Int,
    val status: TripStatus,
    @SerialName("fare_kobo") val fareKobo: Long,
    @SerialName("payment_method") val paymentMethod: String,
    @SerialName("cancel_reason") val cancelReason: String? = null,
    val driver: DriverInfo? = null,
    @SerialName("driver_location") val driverLocation: LatLng? = null,
)

@Serializable
data class DriverProfile(
    @SerialName("user_id") val userId: String,
    val status: String, // pending | approved | suspended
    @SerialName("vehicle_make") val vehicleMake: String,
    @SerialName("vehicle_model") val vehicleModel: String,
    @SerialName("vehicle_color") val vehicleColor: String,
    @SerialName("plate_number") val plateNumber: String,
    val seats: Int,
    @SerialName("vehicle_type") val vehicleType: String? = null,
    @SerialName("id_verified") val idVerified: Boolean = false,
    @SerialName("licence_verified") val licenceVerified: Boolean = false,
    @SerialName("vehicle_verified") val vehicleVerified: Boolean = false,
)

@Serializable
data class DriverMe(val driver: DriverProfile, val online: Boolean = false) // the API no longer sends online

/** One of a driver's vehicles. The first in the list is the one trips use. */
@Serializable
data class Vehicle(
    val id: String,
    @SerialName("vehicle_make") val vehicleMake: String,
    @SerialName("vehicle_model") val vehicleModel: String,
    @SerialName("vehicle_color") val vehicleColor: String = "",
    @SerialName("plate_number") val plateNumber: String,
    val seats: Int,
    @SerialName("vehicle_type") val vehicleType: String? = null,
)

@Serializable data class VehiclesResponse(val vehicles: List<Vehicle> = emptyList())

@Serializable data class VehicleResponse(val vehicle: Vehicle)

@Serializable
data class TripOffer(
    val trip: Trip,
    @SerialName("pickup_name") val pickupName: String,
    @SerialName("dropoff_name") val dropoffName: String,
    @SerialName("distance_to_pickup_m") val distanceToPickupM: Int,
    @SerialName("expires_in_s") val expiresInS: Int,
)

@Serializable
data class Wallet(@SerialName("balance_kobo") val balanceKobo: Long)

@Serializable
data class VirtualAccount(
    val provider: String,
    @SerialName("account_number") val accountNumber: String,
    @SerialName("account_name") val accountName: String,
    @SerialName("bank_name") val bankName: String,
)

fun formatNaira(kobo: Long): String = "₦" + "%,d".format(kobo / 100)
