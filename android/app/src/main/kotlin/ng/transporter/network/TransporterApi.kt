package ng.transporter.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import ng.transporter.model.BankAccountResponse
import ng.transporter.model.BanksResponse
import ng.transporter.model.BookingsResponse
import ng.transporter.model.DriverMe
import ng.transporter.model.DriverPublishedTrip
import ng.transporter.model.DriverBookingRequestsResponse
import ng.transporter.model.DriverTripsResponse
import ng.transporter.model.NearbyTripsResponse
import ng.transporter.model.PassengerBooking
import ng.transporter.model.PayResponse
import ng.transporter.model.PickupPoint
import ng.transporter.model.PlaceSearchResponse
import ng.transporter.model.Quote
import ng.transporter.model.ReversePlaceResponse
import ng.transporter.model.RouteResponse
import ng.transporter.model.RouteAlternativesResponse
import ng.transporter.model.SearchResultsResponse
import ng.transporter.model.Session
import ng.transporter.model.Trip
import ng.transporter.model.TransfersResponse
import ng.transporter.model.TripDetail
import ng.transporter.model.TripView
import ng.transporter.model.User
import ng.transporter.model.VirtualAccount
import ng.transporter.model.Wallet
import ng.transporter.model.WithdrawResponse
import kotlinx.serialization.json.JsonObject
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

/** Every endpoint the apps use. Keep in sync with docs/api.md. */
interface TransporterApi {
    // ---- auth ----
    @POST("v1/auth/otp/request") suspend fun requestOtp(@Body body: EmailBody)
    @POST("v1/auth/otp/verify") suspend fun verifyOtp(@Body body: VerifyBody): Session
    @POST("v1/auth/refresh") suspend fun refresh(@Body body: RefreshBody): Session
    @POST("v1/auth/logout") suspend fun logout(@Body body: RefreshBody)

    // ---- passkeys: finish bodies are the platform's JSON, passed through untouched ----
    @POST("v1/auth/passkeys/login/begin") suspend fun passkeyLoginBegin(): PasskeyLoginBegin
    @POST("v1/auth/passkeys/login/finish")
    suspend fun passkeyLoginFinish(@Query("ceremony_id") ceremonyId: String, @Body credential: RequestBody): Session
    @POST("v1/auth/passkeys/register/begin") suspend fun passkeyRegisterBegin(): PasskeyRegisterBegin
    @POST("v1/auth/passkeys/register/finish")
    suspend fun passkeyRegisterFinish(@Query("name") name: String, @Body credential: RequestBody): PasskeyInfo
    @GET("v1/auth/passkeys") suspend fun passkeys(): PasskeysResponse
    @DELETE("v1/auth/passkeys/{id}") suspend fun removePasskey(@Path("id") id: Long): Response<Unit>

    // ---- profile ----
    @GET("v1/me") suspend fun me(): User
    @PATCH("v1/me") suspend fun updateMe(@Body body: UpdateMeBody): User

    // ---- legal + consent ----
    @GET("v1/legal/{document}") suspend fun legalDocument(@Path("document") document: String): LegalDocument
    @POST("v1/me/consents") suspend fun acceptConsent(@Body body: ConsentBody)

    // ---- places ----
    @GET("v1/pickup-points") suspend fun pickupPoints(@Query("city") city: String? = null): PointsResponse
    @GET("v1/quote") suspend fun quote(@Query("from") from: Long, @Query("to") to: Long, @Query("seats") seats: Int): Quote

    // ---- places + planned trips: bookings + search ----
    @GET("v1/places/search")
    suspend fun searchPlaces(
        @Query("q") q: String,
        @Query("lat") lat: Double? = null,
        @Query("lng") lng: Double? = null,
    ): PlaceSearchResponse

    @GET("v1/places/reverse")
    suspend fun reversePlace(@Query("lat") lat: Double, @Query("lng") lng: Double): ReversePlaceResponse

    // Driving route with both ends snapped to the nearest highway.
    @GET("v1/routes/alternatives")
    suspend fun routeAlternatives(
        @Query("from_lat") fromLat: Double,
        @Query("from_lng") fromLng: Double,
        @Query("to_lat") toLat: Double,
        @Query("to_lng") toLng: Double,
    ): RouteAlternativesResponse

    @GET("v1/routes")
    suspend fun route(
        @Query("from_lat") fromLat: Double,
        @Query("from_lng") fromLng: Double,
        @Query("to_lat") toLat: Double,
        @Query("to_lng") toLng: Double,
    ): RouteResponse

    // One stretch of a published trip: metres along its road, from a search result.
    @GET("v1/trips/{id}")
    suspend fun tripDetail(@Path("id") id: String, @Query("board_m") boardM: Int, @Query("alight_m") alightM: Int): TripDetail
    @POST("v1/trips/{id}/bookings") suspend fun book(@Path("id") tripId: String, @Body body: BookBody): PassengerBooking
    @POST("v1/bookings/{id}/rating") suspend fun rate(@Path("id") bookingId: String, @Body body: RateBody): JsonObject
    // 204s: Retrofit needs Response<Unit> to accept an empty body.
    @POST("v1/me/devices") suspend fun addDevice(@Body body: DeviceBody): Response<Unit>
    @DELETE("v1/me/devices/{token}") suspend fun removeDevice(@Path("token") token: String): Response<Unit>
    @GET("v1/me/notifications") suspend fun notifications(): NotificationsResponse
    @POST("v1/me/notifications/read") suspend fun readNotifications(): Response<Unit>
    @POST("v1/me/notifications/test") suspend fun testNotification(): Response<Unit>
    @GET("v1/me/impact") suspend fun impact(): Impact
    @DELETE("v1/me") suspend fun deleteAccount(): Response<Unit>
    @Multipart @PUT("v1/me/photo") suspend fun setPhoto(@Part photo: MultipartBody.Part): User
    @DELETE("v1/me/photo") suspend fun removePhoto(): User
    @GET("v1/photos/{name}") suspend fun photo(@Path("name") name: String): ResponseBody
    @GET("v1/me/cases") suspend fun cases(): CasesResponse
    @GET("v1/me/cases/{id}") suspend fun case(@Path("id") id: Long): CaseThread
    @POST("v1/me/cases") suspend fun openCase(@Body body: OpenCaseBody): CaseThread
    @POST("v1/me/cases/{id}/messages") suspend fun writeToCase(@Path("id") id: Long, @Body body: CaseMessageBody): CaseThread
    @GET("v1/support") suspend fun support(): SupportContacts
    @GET("v1/bookings") suspend fun bookings(): BookingsResponse
    @GET("v1/bookings/{id}") suspend fun booking(@Path("id") id: String): PassengerBooking
    @POST("v1/bookings/{id}/pay") suspend fun payBooking(@Path("id") id: String): PayResponse
    @POST("v1/bookings/{id}/cancel") suspend fun cancelBooking(@Path("id") id: String, @Body body: CancelBody): JsonObject
    @POST("v1/trips") suspend fun publishTrip(@Body body: PublishTripBody): DriverPublishedTrip
    @GET("v1/driver/trips") suspend fun driverTrips(): DriverTripsResponse
    @GET("v1/trips/{id}/bookings") suspend fun driverTripBookings(@Path("id") id: String): DriverBookingRequestsResponse
    @POST("v1/bookings/{id}/approve") suspend fun approveBooking(@Path("id") id: String): JsonObject
    @POST("v1/bookings/{id}/decline") suspend fun declineBooking(@Path("id") id: String): JsonObject
    @POST("v1/trips/{id}/start") suspend fun startTrip(@Path("id") id: String): DriverPublishedTrip
    @POST("v1/trips/{id}/complete") suspend fun completeTrip(@Path("id") id: String): DriverPublishedTrip
    @POST("v1/bookings/{id}/board") suspend fun boardPassenger(@Path("id") id: String, @Body body: BoardBody): JsonObject
    @POST("v1/bookings/{id}/no-show") suspend fun reportNoShow(@Path("id") id: String): JsonObject
    @GET("v1/trips/search")
    suspend fun searchTrips(
        @Query("from_city") fromCity: String,
        @Query("to_city") toCity: String,
        @Query("date") date: String,
        @Query("seats") seats: Int,
        @Query("from_lat") fromLat: Double? = null,
        @Query("from_lng") fromLng: Double? = null,
        @Query("to_lat") toLat: Double? = null,
        @Query("to_lng") toLng: Double? = null,
        @Query("search_radius_km") searchRadiusKm: Int = 25,
    ): SearchResultsResponse

    // Upcoming journeys whose road passes near the rider; no destination needed.
    @GET("v1/trips/nearby")
    suspend fun nearbyTrips(
        @Query("lat") lat: Double,
        @Query("lng") lng: Double,
        @Query("radius_km") radiusKm: Int,
        @Query("days") days: Int = 7,
        @Query("limit") limit: Int = 10,
    ): NearbyTripsResponse

    // ---- trips (old on-demand placeholders; replaced as screens are rebuilt) ----
    @POST("v1/trips") suspend fun requestTrip(@Body body: RequestTripBody): Trip
    @GET("v1/trips") suspend fun trips(): TripsResponse
    @GET("v1/trips/{id}") suspend fun trip(@Path("id") id: String): TripView
    @POST("v1/trips/{id}/cancel") suspend fun cancelTrip(@Path("id") id: String, @Body body: CancelBody): Trip
    @POST("v1/trips/{id}/accept") suspend fun acceptTrip(@Path("id") id: String): TripView
    @POST("v1/trips/{id}/decline") suspend fun declineTrip(@Path("id") id: String)
    @POST("v1/trips/{id}/arrived") suspend fun arrived(@Path("id") id: String): Trip

    // ---- driver ----
    @POST("v1/driver/apply") suspend fun applyAsDriver(@Body body: ApplyBody)
    @GET("v1/driver/me") suspend fun driverMe(): DriverMe
    @POST("v1/driver/online") suspend fun goOnline(@Body body: LatLngBody)
    @POST("v1/driver/offline") suspend fun goOffline()

    // ---- identity verification ----
    @GET("v1/verification") suspend fun verification(): VerificationStatus
    @POST("v1/verification/nin/start") suspend fun startNin(): NinLink

    // One part per file, plus text fields. Files are JPG, PNG, WebP or PDF, at most 5 MB each.
    @Multipart @POST("v1/verification/nin")
    suspend fun submitNin(@Part parts: List<MultipartBody.Part>): VerificationCheck
    @Multipart @POST("v1/verification/licence")
    suspend fun submitLicence(@Part parts: List<MultipartBody.Part>): VerificationCheck
    @Multipart @POST("v1/verification/vehicle")
    suspend fun submitVehiclePapers(@Part parts: List<MultipartBody.Part>): VerificationCheck

    // ---- bank account, refunds and payouts ----
    @GET("v1/banks") suspend fun banks(): BanksResponse
    @GET("v1/me/bank-account") suspend fun bankAccount(): BankAccountResponse
    @PUT("v1/me/bank-account") suspend fun saveBankAccount(@Body body: BankAccountBody): BankAccountResponse
    @GET("v1/me/transfers") suspend fun transfers(): TransfersResponse
    // Sends everything that is ready to the saved account. Nothing is ever sent without it.
    @POST("v1/me/transfers/withdraw") suspend fun withdraw(): WithdrawResponse

    // ---- wallet ----
    @GET("v1/wallet") suspend fun wallet(): Wallet
    @POST("v1/wallet/virtual-account") suspend fun virtualAccount(): VirtualAccount
}

@Serializable data class EmailBody(val email: String)
@Serializable data class VerifyBody(val email: String, val code: String)
@Serializable data class RefreshBody(@SerialName("refresh_token") val refreshToken: String)
@Serializable data class UpdateMeBody(@SerialName("full_name") val fullName: String? = null, val phone: String? = null)
@Serializable data class PointsResponse(val points: List<PickupPoint>)
@Serializable data class TripsResponse(val trips: List<Trip>)
@Serializable data class PublishPlace(val name: String, val area: String = "", val city: String = "", val lat: Double, val lng: Double)
@Serializable data class PublishTripBody(
    val from: PublishPlace,
    val to: PublishPlace,
    @SerialName("departure_at") val departureAt: String,
    val seats: Int,
    @SerialName("contribution_kobo") val contributionKobo: Long,
    val notes: String = "",
    val approval: String = "manual",
    @SerialName("route_index") val routeIndex: Int = 0,
    @SerialName("route_id") val routeId: String = "",
)
@Serializable data class RateBody(val stars: Int)
@Serializable data class AppNotification(
    val id: Long,
    val type: String = "",
    val title: String = "",
    val body: String = "",
    @SerialName("booking_id") val bookingId: String? = null,
    @SerialName("trip_id") val tripId: String? = null,
    val read: Boolean = false,
    @SerialName("created_at") val createdAt: String = "",
)
@Serializable data class NotificationsResponse(val notifications: List<AppNotification> = emptyList(), val unread: Int = 0)
@Serializable data class Impact(@SerialName("shared_rides") val sharedRides: Int = 0, @SerialName("co2_saved_grams") val co2SavedGrams: Long = 0)
@Serializable data class SupportContacts(val email: String = "", val whatsapp: String = "")
@Serializable data class SupportCase(
    val id: Long,
    val status: String = "open",
    /** The route, when it is about a ride. */
    val about: String? = null,
    @SerialName("last_message") val lastMessage: String = "",
    @SerialName("last_from_us") val lastFromUs: Boolean = false,
    @SerialName("updated_at") val updatedAt: String = "",
)
@Serializable data class CaseMessage(val id: Long, @SerialName("from_us") val fromUs: Boolean = false, val body: String = "", @SerialName("created_at") val createdAt: String = "")
@Serializable data class CasesResponse(val cases: List<SupportCase> = emptyList())
@Serializable data class CaseThread(val case: SupportCase, val messages: List<CaseMessage> = emptyList())
@Serializable data class OpenCaseBody(val text: String, @SerialName("booking_id") val bookingId: String = "", @SerialName("trip_id") val tripId: String = "")
@Serializable data class CaseMessageBody(val text: String)
@Serializable data class DeviceBody(val token: String, val platform: String)
@Serializable data class BookBody(
    @SerialName("board_m") val boardM: Int,
    @SerialName("alight_m") val alightM: Int,
    @SerialName("board_name") val boardName: String,
    @SerialName("alight_name") val alightName: String,
    val seats: Int,
)
@Serializable data class BoardBody(val code: String)
@Serializable data class CancelBody(
    val reason: String = "",
    /** The refund we showed them. The server refuses if it would now be less. */
    @SerialName("refund_kobo") val refundKobo: Long? = null,
)
@Serializable data class LatLngBody(val lat: Double, val lng: Double)

@Serializable
data class RequestTripBody(
    @SerialName("pickup_point_id") val pickupPointId: Long,
    @SerialName("dropoff_point_id") val dropoffPointId: Long,
    val seats: Int,
    @SerialName("payment_method") val paymentMethod: String, // "wallet" | "cash"
)

@Serializable
data class ApplyBody(
    @SerialName("vehicle_make") val vehicleMake: String,
    @SerialName("vehicle_model") val vehicleModel: String,
    @SerialName("vehicle_color") val vehicleColor: String,
    @SerialName("plate_number") val plateNumber: String,
    val seats: Int,
    @SerialName("vehicle_type") val vehicleType: String, // car | suv | minibus | bus
)

@Serializable data class BankAccountBody(
    @SerialName("bank_code") val bankCode: String,
    @SerialName("account_number") val accountNumber: String,
)

@Serializable data class PasskeyLoginBegin(@SerialName("ceremony_id") val ceremonyId: String, val options: JsonObject)
@Serializable data class PasskeyRegisterBegin(val options: JsonObject)
@Serializable data class PasskeyInfo(val id: Long, val name: String)
@Serializable data class PasskeysResponse(val passkeys: List<PasskeyInfo> = emptyList())

@Serializable data class LegalDocument(val document: String, val version: String, val title: String, val text: String)
@Serializable data class ConsentBody(val document: String, val version: String)

@Serializable data class NinLink(val url: String, @SerialName("expires_at") val expiresAt: String? = null)
@Serializable data class VerificationCheck(
    val id: Long = 0,
    val kind: String,
    val status: String,
    val note: String = "",
)
@Serializable data class VerificationStatus(
    val checks: List<VerificationCheck> = emptyList(),
    @SerialName("nin_method") val ninMethod: String = "hosted",
)
