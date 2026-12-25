package ng.transporter.testing

import android.app.Activity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import ng.transporter.auth.Passkeys
import ng.transporter.model.BankAccountResponse
import ng.transporter.model.BanksResponse
import ng.transporter.model.BookingsResponse
import ng.transporter.model.DriverInfo
import ng.transporter.model.DriverPublishedTrip
import ng.transporter.model.DriverTripsResponse
import ng.transporter.model.DriverBookingRequestsResponse
import ng.transporter.model.RouteAlternativesResponse
import ng.transporter.model.DriverFees
import ng.transporter.model.DriverMe
import ng.transporter.model.DriverProfile
import ng.transporter.model.LatLng
import ng.transporter.model.NearbyTripsResponse
import ng.transporter.model.PassengerBooking
import ng.transporter.model.ShareLink
import ng.transporter.model.PayResponse
import ng.transporter.model.PayTo
import ng.transporter.model.PickupPoint
import ng.transporter.model.PlaceResult
import ng.transporter.model.PlaceSearchResponse
import ng.transporter.model.Quote
import ng.transporter.model.ReversePlaceResponse
import ng.transporter.model.RouteResponse
import ng.transporter.model.SearchResultsResponse
import ng.transporter.model.ServerEvent
import ng.transporter.model.Session
import ng.transporter.model.Trip
import ng.transporter.model.TransfersResponse
import ng.transporter.model.TripOffer
import ng.transporter.model.TripStatus
import ng.transporter.model.TripDetail
import ng.transporter.model.TripView
import ng.transporter.model.User
import ng.transporter.model.VirtualAccount
import ng.transporter.model.Wallet
import ng.transporter.model.WithdrawResponse
import ng.transporter.network.Impact
import ng.transporter.network.NotificationsResponse
import ng.transporter.network.SupportContacts
import ng.transporter.network.ApplyBody
import ng.transporter.network.BankAccountBody
import ng.transporter.network.BoardBody
import ng.transporter.network.BookBody
import ng.transporter.network.CancelBody
import ng.transporter.network.DeviceBody
import ng.transporter.network.RateBody
import ng.transporter.network.ConsentBody
import ng.transporter.network.EmailBody
import ng.transporter.network.EmailChanged
import ng.transporter.network.LatLngBody
import ng.transporter.network.LegalDocument
import ng.transporter.network.MapConfigResponse
import ng.transporter.network.NinLink
import ng.transporter.network.PasskeyInfo
import ng.transporter.network.PasskeyLoginBegin
import ng.transporter.network.PasskeyRegisterBegin
import ng.transporter.network.PasskeysResponse
import ng.transporter.network.PointsResponse
import ng.transporter.network.PublishTripBody
import ng.transporter.network.RealtimeClient
import ng.transporter.network.Backoff
import ng.transporter.network.NetworkSignal
import ng.transporter.network.RefreshBody
import ng.transporter.network.RequestTripBody
import ng.transporter.network.SessionState
import ng.transporter.network.SessionStore
import ng.transporter.network.TransporterApi
import ng.transporter.network.TripsResponse
import ng.transporter.network.UpdateMeBody
import ng.transporter.network.VerificationCheck
import ng.transporter.network.VerificationStatus
import ng.transporter.network.VerifyBody
import ng.transporter.rider.CurrentPlaceCache
import retrofit2.Response
import okhttp3.MultipartBody
import okhttp3.ResponseBody
import okhttp3.RequestBody

// ---- helpers -----------------------------------------------------------------

fun testJson(): Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

fun testSession(
    access: String = "access-1",
    refresh: String = "refresh-1",
    userId: String = "u1",
    role: String = "rider",
): Session = Session(access, refresh, userId, role)

fun testUser(
    id: String = "u1",
    email: String = "ada@example.com",
    fullName: String = "Ada Obi",
    role: String = "rider",
): User = User(id = id, email = email, fullName = fullName, role = role)

fun testPoint(
    id: Long = 1,
    name: String = "Ganaja",
    area: String = "Lokoja",
    city: String = "Lokoja",
    lat: Double = 7.8,
    lng: Double = 6.74,
): PickupPoint = PickupPoint(id = id, name = name, area = area, city = city, lat = lat, lng = lng)

fun testTrip(
    id: String = "t1",
    riderId: String = "u1",
    driverId: String? = null,
    pickupPointId: Long = 1,
    dropoffPointId: Long = 2,
    seats: Int = 1,
    status: TripStatus = TripStatus.REQUESTED,
    fareKobo: Long = 85000,
    paymentMethod: String = "wallet",
    cancelReason: String? = null,
): Trip = Trip(
    id = id, riderId = riderId, driverId = driverId, pickupPointId = pickupPointId,
    dropoffPointId = dropoffPointId, seats = seats, status = status, fareKobo = fareKobo,
    paymentMethod = paymentMethod, cancelReason = cancelReason,
)

fun testDriverInfo(
    userId: String = "d1",
    fullName: String = "Musa Bello",
    vehicleMake: String = "Toyota",
    vehicleModel: String = "Corolla",
    vehicleColor: String = "Silver",
    plateNumber: String = "ABC123",
): DriverInfo = DriverInfo(
    userId = userId, fullName = fullName, vehicleMake = vehicleMake, vehicleModel = vehicleModel,
    vehicleColor = vehicleColor, plateNumber = plateNumber,
)

fun testTripView(
    id: String = "t1",
    riderId: String = "u1",
    driverId: String? = null,
    pickupPointId: Long = 1,
    dropoffPointId: Long = 2,
    seats: Int = 1,
    status: TripStatus = TripStatus.MATCHED,
    fareKobo: Long = 85000,
    paymentMethod: String = "wallet",
    cancelReason: String? = null,
    driver: DriverInfo? = null,
    driverLocation: LatLng? = null,
): TripView = TripView(
    id = id, riderId = riderId, driverId = driverId, pickupPointId = pickupPointId,
    dropoffPointId = dropoffPointId, seats = seats, status = status, fareKobo = fareKobo,
    paymentMethod = paymentMethod, cancelReason = cancelReason, driver = driver,
    driverLocation = driverLocation,
)

fun testDriverMe(
    status: String = "approved",
    online: Boolean = false,
    verified: Boolean = true,
): DriverMe = DriverMe(
    driver = DriverProfile(
        userId = "u1", status = status, vehicleMake = "Toyota", vehicleModel = "Corolla",
        vehicleColor = "Silver", plateNumber = "ABC123", seats = 4,
        idVerified = verified, licenceVerified = verified, vehicleVerified = verified,
    ),
    online = online,
)

fun testOffer(
    trip: Trip = testTrip(status = TripStatus.REQUESTED),
    expiresInS: Int = 15,
): TripOffer = TripOffer(
    trip = trip, pickupName = "Ganaja", dropoffName = "Felele",
    distanceToPickupM = 1200, expiresInS = expiresInS,
)

fun testLegalDocument(
    document: String = "privacy_notice",
    version: String = "2026-11-14",
    title: String = "Privacy notice",
    text: String = "We keep your data safe.",
): LegalDocument = LegalDocument(document = document, version = version, title = title, text = text)

fun testCheck(
    kind: String = "nin",
    status: String = "submitted",
    note: String = "",
): VerificationCheck = VerificationCheck(kind = kind, status = status, note = note)

/** An API refusal with the server's own words, as Retrofit throws it. */
fun apiError(code: Int, message: String, errorCode: String = "x"): retrofit2.HttpException = retrofit2.HttpException(
    retrofit2.Response.error<Any>(code, okhttp3.ResponseBody.create(null, """{"error":{"code":"$errorCode","message":"$message"}}""")),
)

// ---- fakes -------------------------------------------------------------------

/** In-memory SessionStore: no Android, no disk, instant. */
class InMemorySessionStore(initial: Session? = null) : SessionStore {
    private val _session = MutableStateFlow(initial)
    override val session: Flow<Session?> = _session
    override val state: Flow<SessionState> = _session.map { SessionState.Ready(it) }
    override suspend fun current(): Session? = _session.value
    override suspend fun save(s: Session) { _session.value = s }
    override suspend fun clear() { _session.value = null }
}

/** RealtimeClient with a test-controlled event stream and connection. Nothing ever connects. */
class FakeRealtime(sessions: SessionStore) : RealtimeClient(
    sessions = sessions,
    json = testJson(),
    opener = { _, _ -> error("FakeRealtime never connects") },
    network = NetworkSignal.None,
    backoff = Backoff(),
    context = Dispatchers.Unconfined,
    clock = { 0L },
) {
    private val flow = MutableSharedFlow<ServerEvent>(extraBufferCapacity = 32)
    override val events: SharedFlow<ServerEvent> = flow
    private val link = MutableStateFlow(true)
    override val connected: StateFlow<Boolean> = link
    fun emit(event: ServerEvent) { flow.tryEmit(event) }

    /** The socket dropped (false) or came back (true). Coming back also says [ServerEvent.Reconnected], as the real one does. */
    fun setConnected(up: Boolean) {
        val was = link.value
        link.value = up
        if (up && !was) emit(ServerEvent.Reconnected)
    }
}

/** Intro-seen flag without SharedPreferences. */
class FakeIntroStore(var wasSeen: Boolean = false) : ng.transporter.onboarding.IntroStore {
    override fun seen(): Boolean = wasSeen
    override fun markSeen() { wasSeen = true }
}

/** Current-place cache without SharedPreferences. */
class InMemoryCurrentPlaceCache(initial: PlaceResult? = null) : CurrentPlaceCache {
    var saved: PlaceResult? = initial
    override fun load(): PlaceResult? = saved
    override fun save(place: PlaceResult) { saved = place }
}

/** Passkeys without the system sheet. */
class FakePasskeys(api: TransporterApi) : Passkeys(api) {
    var onSignIn: suspend (Activity) -> Session? = { null }
    var onCreate: suspend (Activity) -> Boolean = { true }
    override suspend fun signIn(activity: Activity): Session? = onSignIn(activity)
    override suspend fun create(activity: Activity): Boolean = onCreate(activity)
}

/**
 * TransporterApi whose every call is a replaceable lambda. Nothing touches the
 * network. Defaults are harmless successes so a test only sets what it asserts.
 */
class FakeTransporterApi : TransporterApi {
    var onRequestOtp: suspend (EmailBody) -> Unit = {}
    var onVerifyOtp: suspend (VerifyBody) -> Session = { testSession() }
    var onRefresh: suspend (RefreshBody) -> Session = { testSession() }
    var onLogout: suspend (RefreshBody) -> Unit = {}
    var onPasskeyLoginBegin: suspend () -> PasskeyLoginBegin = {
        PasskeyLoginBegin("ceremony-1", JsonObject(emptyMap()))
    }
    var onPasskeyLoginFinish: suspend (String, RequestBody) -> Session = { _, _ -> testSession() }
    var onPasskeyRegisterBegin: suspend () -> PasskeyRegisterBegin = {
        PasskeyRegisterBegin(JsonObject(emptyMap()))
    }
    var onPasskeyRegisterFinish: suspend (String, RequestBody) -> PasskeyInfo = { _, _ ->
        PasskeyInfo(1, "phone")
    }
    var onPasskeys: suspend () -> PasskeysResponse = { PasskeysResponse(emptyList()) }
    var onLegalDocument: suspend (String) -> LegalDocument = { doc ->
        testLegalDocument(
            document = doc,
            title = if (doc == "identity_check") "Identity check" else "Privacy notice",
        )
    }
    var onAcceptConsent: suspend (ConsentBody) -> Unit = {}
    var onVerification: suspend () -> VerificationStatus = { VerificationStatus(emptyList(), "hosted") }
    var onStartNin: suspend () -> NinLink = { NinLink("https://kyc.example/check", "2026-12-19T12:00:00Z") }
    var onMe: suspend () -> User = { testUser() }
    var onUpdateMe: suspend (UpdateMeBody) -> User = { testUser() }
    var onRequestEmailChange: suspend (EmailBody) -> Unit = {}
    var onConfirmEmailChange: suspend (VerifyBody) -> EmailChanged = { EmailChanged(it.email) }
    var onSearchPlaces: suspend (String, Double?, Double?) -> PlaceSearchResponse = { _, _, _ ->
        PlaceSearchResponse()
    }
    var onReversePlace: suspend (Double, Double) -> ReversePlaceResponse = { _, _ -> ReversePlaceResponse() }
    var mapConfigCalls = 0
    var onMapConfig: suspend () -> MapConfigResponse = { MapConfigResponse("google") }
    override suspend fun mapConfig(): MapConfigResponse { mapConfigCalls++; return onMapConfig() }
    var onRoute: suspend (Double, Double, Double, Double) -> RouteResponse = { _, _, _, _ -> RouteResponse() }
    var onRouteAlternatives: suspend (Double, Double, Double, Double) -> RouteAlternativesResponse = { _, _, _, _ -> RouteAlternativesResponse() }
    var onPublishTrip: suspend (PublishTripBody) -> DriverPublishedTrip = { DriverPublishedTrip(id = "published-1") }
    var onDriverTrips: suspend () -> DriverTripsResponse = { DriverTripsResponse() }
    var onDriverTripBookings: suspend (String) -> DriverBookingRequestsResponse = { DriverBookingRequestsResponse() }
    var onTripDetail: suspend (String, Int, Int) -> TripDetail = { id, _, _ -> TripDetail(id = id) }
    var onLiveTrip: suspend (String) -> TripDetail = { id -> TripDetail(id = id) }
    var onBook: suspend (String, BookBody) -> PassengerBooking = { trip, _ -> PassengerBooking(id = "b1", tripId = trip, status = "pending") }
    var onBooking: suspend (String) -> PassengerBooking = { PassengerBooking(id = it, status = "pending", tripStatus = "published") }
    var onPayBooking: suspend (String) -> PayResponse = { PayResponse(PayTo("0123456789", "Transporter", "Kuda Bank", 1_500_000)) }
    var onCancelBooking: suspend (String) -> Unit = {}
    var onShareTrip: suspend (String) -> ShareLink = { ShareLink("tok", "https://example.test/share#tok") }
    var onStopSharing: suspend (String) -> Unit = {}
    var onBookings: suspend () -> BookingsResponse = { BookingsResponse() }
    var onSearchTrips: suspend (String, String, String, Int, Double?, Double?, Double?, Double?, Int) -> SearchResultsResponse = { _, _, _, _, _, _, _, _, _ ->
        SearchResultsResponse()
    }
    var onNearbyTrips: suspend (Double, Double, Int) -> NearbyTripsResponse = { _, _, _ -> NearbyTripsResponse() }
    var onPickupPoints: suspend (String?) -> PointsResponse = { PointsResponse(emptyList()) }
    var onQuote: suspend (Long, Long, Int) -> Quote = { _, _, seats ->
        Quote(fareKobo = 85000, distanceM = 12000, durationS = 900, seats = seats, estimated = false)
    }
    var onRequestTrip: suspend (RequestTripBody) -> Trip = { testTrip() }
    var onTrips: suspend () -> TripsResponse = { TripsResponse(emptyList()) }
    var onTrip: suspend (String) -> TripView = { testTripView() }
    var onCancelTrip: suspend (String, CancelBody) -> Trip = { id, _ ->
        testTrip(id = id, status = TripStatus.CANCELLED)
    }
    var onAcceptTrip: suspend (String) -> TripView = { testTripView(status = TripStatus.IN_PROGRESS) }
    var onDeclineTrip: suspend (String) -> Unit = {}
    var onArrived: suspend (String) -> Trip = { id -> testTrip(id = id, status = TripStatus.DRIVER_ARRIVED) }
    var onStartTrip: suspend (String) -> DriverPublishedTrip = { id -> DriverPublishedTrip(id = id, status = "in_progress") }
    var onCompleteTrip: suspend (String) -> DriverPublishedTrip = { id -> DriverPublishedTrip(id = id, status = "completed") }
    var onApproveBooking: suspend (String) -> Unit = {}
    var onDeclineBooking: suspend (String) -> Unit = {}
    var onBoardPassenger: suspend (String, String) -> Unit = { _, _ -> }
    var onReportNoShow: suspend (String) -> Unit = {}
    var onApplyAsDriver: suspend (ApplyBody) -> Unit = {}
    var onDriverMe: suspend () -> DriverMe = { testDriverMe() }
    var onDriverFees: suspend () -> DriverFees = { DriverFees(15) }
    var onGoOnline: suspend (LatLngBody) -> Unit = {}
    var onGoOffline: suspend () -> Unit = {}
    var onSubmitNin: suspend (List<MultipartBody.Part>) -> VerificationCheck = { testCheck(kind = "nin") }
    override suspend fun submitNin(parts: List<MultipartBody.Part>): VerificationCheck = onSubmitNin(parts)
    var onSubmitLicence: suspend (List<MultipartBody.Part>) -> VerificationCheck = { testCheck(kind = "licence") }
    var onSubmitVehiclePapers: suspend (List<MultipartBody.Part>) -> VerificationCheck = { testCheck(kind = "vehicle") }
    var onBanks: suspend () -> BanksResponse = { BanksResponse() }
    var onBankAccount: suspend () -> BankAccountResponse = { BankAccountResponse() }
    var onSaveBankAccount: suspend (BankAccountBody) -> BankAccountResponse = { BankAccountResponse() }
    var onTransfers: suspend () -> TransfersResponse = { TransfersResponse() }
    var onWithdraw: suspend () -> WithdrawResponse = { WithdrawResponse() }
    var onWallet: suspend () -> Wallet = { Wallet(0) }
    var onVirtualAccount: suspend () -> VirtualAccount = {
        VirtualAccount("kuda", "0123456789", "Transporter/Ada Obi", "Kuda MFB")
    }

    override suspend fun requestOtp(body: EmailBody) = onRequestOtp(body)
    override suspend fun verifyOtp(body: VerifyBody): Session = onVerifyOtp(body)
    override suspend fun refresh(body: RefreshBody): Session = onRefresh(body)
    override suspend fun logout(body: RefreshBody) = onLogout(body)
    override suspend fun passkeyLoginBegin(): PasskeyLoginBegin = onPasskeyLoginBegin()
    override suspend fun passkeyLoginFinish(ceremonyId: String, credential: RequestBody): Session =
        onPasskeyLoginFinish(ceremonyId, credential)
    override suspend fun passkeyRegisterBegin(): PasskeyRegisterBegin = onPasskeyRegisterBegin()
    override suspend fun passkeyRegisterFinish(name: String, credential: RequestBody): PasskeyInfo =
        onPasskeyRegisterFinish(name, credential)
    override suspend fun passkeys(): PasskeysResponse = onPasskeys()
    var onRemovePasskey: suspend (Long) -> Unit = {}
    override suspend fun removePasskey(id: Long): Response<Unit> { onRemovePasskey(id); return Response.success(Unit) }
    override suspend fun legalDocument(document: String): LegalDocument = onLegalDocument(document)
    override suspend fun acceptConsent(body: ConsentBody) = onAcceptConsent(body)
    override suspend fun me(): User = onMe()
    override suspend fun updateMe(body: UpdateMeBody): User = onUpdateMe(body)
    override suspend fun requestEmailChange(body: EmailBody): Response<Unit> { onRequestEmailChange(body); return Response.success(Unit) }
    override suspend fun confirmEmailChange(body: VerifyBody): EmailChanged = onConfirmEmailChange(body)
    override suspend fun searchPlaces(q: String, lat: Double?, lng: Double?): PlaceSearchResponse =
        onSearchPlaces(q, lat, lng)
    override suspend fun reversePlace(lat: Double, lng: Double): ReversePlaceResponse = onReversePlace(lat, lng)
    override suspend fun route(
        fromLat: Double, fromLng: Double, toLat: Double, toLng: Double,
    ): RouteResponse = onRoute(fromLat, fromLng, toLat, toLng)
    override suspend fun routeAlternatives(fromLat: Double, fromLng: Double, toLat: Double, toLng: Double): RouteAlternativesResponse =
        onRouteAlternatives(fromLat, fromLng, toLat, toLng)
    override suspend fun publishTrip(body: PublishTripBody): DriverPublishedTrip = onPublishTrip(body)
    override suspend fun driverTrips(): DriverTripsResponse = onDriverTrips()
    override suspend fun driverTripBookings(id: String): DriverBookingRequestsResponse = onDriverTripBookings(id)
    override suspend fun approveBooking(id: String): JsonObject { onApproveBooking(id); return JsonObject(emptyMap()) }
    override suspend fun declineBooking(id: String): JsonObject { onDeclineBooking(id); return JsonObject(emptyMap()) }
    override suspend fun boardPassenger(id: String, body: BoardBody): JsonObject {
        onBoardPassenger(id, body.code)
        return JsonObject(emptyMap())
    }
    override suspend fun reportNoShow(id: String): JsonObject { onReportNoShow(id); return JsonObject(emptyMap()) }
    override suspend fun tripDetail(id: String, boardM: Int, alightM: Int): TripDetail = onTripDetail(id, boardM, alightM)
    override suspend fun liveTrip(id: String): TripDetail = onLiveTrip(id)
    override suspend fun book(tripId: String, body: BookBody): PassengerBooking = onBook(tripId, body)
    override suspend fun booking(id: String): PassengerBooking = onBooking(id)
    override suspend fun payBooking(id: String): PayResponse = onPayBooking(id)
    override suspend fun cancelBooking(id: String, body: CancelBody): JsonObject { onCancelBooking(id); return JsonObject(emptyMap()) }
    override suspend fun shareTrip(id: String): ShareLink = onShareTrip(id)
    override suspend fun stopSharing(id: String): JsonObject { onStopSharing(id); return JsonObject(emptyMap()) }
    val rated = mutableListOf<Pair<String, Int>>()
    var onRate: suspend (String, Int) -> Unit = { id, stars -> rated += id to stars }
    val devices = mutableListOf<String>()
    override suspend fun rate(bookingId: String, body: RateBody): JsonObject { onRate(bookingId, body.stars); return JsonObject(emptyMap()) }
    override suspend fun addDevice(body: DeviceBody): Response<Unit> { devices += body.token; return Response.success(Unit) }
    override suspend fun removeDevice(token: String): Response<Unit> { devices -= token; return Response.success(Unit) }
    var onNotifications: suspend () -> NotificationsResponse = { NotificationsResponse() }
    var readCalls = 0
    var onTestNotification: suspend () -> Response<Unit> = { Response.success(Unit) }
    var onImpact: suspend () -> Impact = { Impact() }
    var onSupport: suspend () -> SupportContacts = { SupportContacts() }
    override suspend fun notifications(): NotificationsResponse = onNotifications()
    override suspend fun readNotifications(): Response<Unit> { readCalls++; return Response.success(Unit) }
    override suspend fun testNotification(): Response<Unit> = onTestNotification()
    override suspend fun impact(): Impact = onImpact()
    override suspend fun support(): SupportContacts = onSupport()
    var onDeleteAccount: suspend () -> Response<Unit> = { Response.success(Unit) }
    override suspend fun deleteAccount(): Response<Unit> = onDeleteAccount()
    var photoUploads = 0
    var photoRemovals = 0
    override suspend fun setPhoto(photo: MultipartBody.Part): User { photoUploads++; return onMe().copy(photo = "p1") }
    override suspend fun removePhoto(): User { photoRemovals++; return onMe().copy(photo = null) }
    var onPhoto: suspend (String) -> ResponseBody = { throw java.io.IOException("no photos in tests") }
    override suspend fun photo(name: String): ResponseBody = onPhoto(name)
    override suspend fun bookings(): BookingsResponse = onBookings()
    override suspend fun searchTrips(
        fromCity: String, toCity: String, date: String, seats: Int,
        fromLat: Double?, fromLng: Double?, toLat: Double?, toLng: Double?, searchRadiusKm: Int,
    ): SearchResultsResponse = onSearchTrips(fromCity, toCity, date, seats, fromLat, fromLng, toLat, toLng, searchRadiusKm)
    override suspend fun nearbyTrips(lat: Double, lng: Double, radiusKm: Int, days: Int, limit: Int): NearbyTripsResponse =
        onNearbyTrips(lat, lng, radiusKm)
    override suspend fun pickupPoints(city: String?): PointsResponse = onPickupPoints(city)
    override suspend fun quote(from: Long, to: Long, seats: Int): Quote = onQuote(from, to, seats)
    override suspend fun requestTrip(body: RequestTripBody): Trip = onRequestTrip(body)
    override suspend fun trips(): TripsResponse = onTrips()
    override suspend fun trip(id: String): TripView = onTrip(id)
    override suspend fun cancelTrip(id: String, body: CancelBody): Trip = onCancelTrip(id, body)
    override suspend fun acceptTrip(id: String): TripView = onAcceptTrip(id)
    override suspend fun declineTrip(id: String) = onDeclineTrip(id)
    override suspend fun arrived(id: String): Trip = onArrived(id)
    override suspend fun startTrip(id: String): DriverPublishedTrip = onStartTrip(id)
    override suspend fun completeTrip(id: String): DriverPublishedTrip = onCompleteTrip(id)
    override suspend fun applyAsDriver(body: ApplyBody) = onApplyAsDriver(body)
    override suspend fun driverMe(): DriverMe = onDriverMe()
    override suspend fun driverFees(): DriverFees = onDriverFees()
    var onDeleteVehicle: suspend () -> Unit = {}
    override suspend fun deleteVehicle(): Response<Unit> { onDeleteVehicle(); return Response.success(Unit) }
    override suspend fun goOnline(body: LatLngBody) = onGoOnline(body)
    override suspend fun goOffline() = onGoOffline()
    override suspend fun verification(): VerificationStatus = onVerification()
    override suspend fun startNin(): NinLink = onStartNin()
    override suspend fun submitLicence(parts: List<MultipartBody.Part>): VerificationCheck = onSubmitLicence(parts)
    override suspend fun submitVehiclePapers(parts: List<MultipartBody.Part>): VerificationCheck = onSubmitVehiclePapers(parts)
    override suspend fun banks(): BanksResponse = onBanks()
    override suspend fun bankAccount(): BankAccountResponse = onBankAccount()
    override suspend fun saveBankAccount(body: BankAccountBody): BankAccountResponse = onSaveBankAccount(body)
    override suspend fun transfers(): TransfersResponse = onTransfers()
    override suspend fun withdraw(): WithdrawResponse = onWithdraw()
    override suspend fun wallet(): Wallet = onWallet()
    override suspend fun virtualAccount(): VirtualAccount = onVirtualAccount()
}

/** The phone's saved answers, in memory, keyed as [ng.transporter.network.DiskResponseCache] keys them per person. */
class MemoryResponseCache(private val json: kotlinx.serialization.json.Json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }) :
    ng.transporter.network.ResponseCache {
    val saved = mutableMapOf<String, String>()
    var clears = 0
    override suspend fun <T> get(key: String, serializer: kotlinx.serialization.KSerializer<T>): T? =
        saved[key]?.let { json.decodeFromString(serializer, it) }
    override suspend fun <T> put(key: String, serializer: kotlinx.serialization.KSerializer<T>, value: T) {
        saved[key] = json.encodeToString(serializer, value)
    }
    override suspend fun clear() {
        saved.clear()
        clears++
    }
}
