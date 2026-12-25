package ng.transporter.onboarding

import java.net.URLEncoder

/** Every route in the app's single navigation graph. */
object Routes {
    const val SPLASH = "splash"
    const val INTRO_PATTERN = "intro?page={page}"
    fun intro(page: Int = 0) = "intro?page=$page"
    const val LOGIN = "login"
    const val SIGNUP = "signup"
    const val PRIVACY = "privacy"
    const val CODE_PATTERN = "code/{mode}"
    fun code(mode: String) = "code/$mode"
    const val MODE_SIGNUP = "signup"
    const val MODE_LOGIN = "login"
    const val PASSKEY_OFFER_PATTERN = "passkey-offer/{next}"
    fun passkeyOffer(next: String) = "passkey-offer/$next"
    const val DRIVER_ID = "driver/id"
    const val DRIVER_CAR = "driver/car"
    const val WELCOME = "welcome"
    // Driver setup started from the dashboard by an existing signed-in rider
    // (the same two screens, which then return to Home).
    const val DRIVER_SETUP_ID = "driver/setup/id"
    const val DRIVER_SETUP_CAR = "driver/setup/car"
    /** Where "Become a driver" starts: someone whose ID is already verified goes straight to their car. */
    fun becomeDriver(idVerified: Boolean) = if (idVerified) DRIVER_SETUP_CAR else DRIVER_SETUP_ID
    const val RIDER_HOME = "rider/home"
    // Place search, shared by riders and drivers. It hands both places back to Home.
    const val PLACES_PATTERN =
        "rider/places/{field}?from={from}&fromLat={fromLat}&fromLng={fromLng}&to={to}&toLat={toLat}&toLng={toLng}&drive={drive}"
    fun places(
        field: String,
        from: String = "",
        fromLat: Double? = null,
        fromLng: Double? = null,
        to: String = "",
        toLat: Double? = null,
        toLng: Double? = null,
        drive: Boolean = false,
    ): String =
        "rider/places/$field?from=${enc(from)}&fromLat=${fromLat ?: ""}&fromLng=${fromLng ?: ""}" +
            "&to=${enc(to)}&toLat=${toLat ?: ""}&toLng=${toLng ?: ""}&drive=$drive"
    const val RIDER_SEARCH_PATTERN =
        "rider/search?from={from}&to={to}&date={date}&seats={seats}" +
            "&fromLat={fromLat}&fromLng={fromLng}&toLat={toLat}&toLng={toLng}"
    fun riderSearch(
        from: String,
        to: String,
        date: String,
        seats: Int,
        fromLat: Double? = null,
        fromLng: Double? = null,
        toLat: Double? = null,
        toLng: Double? = null,
    ): String =
        "rider/search?from=${enc(from)}&to=${enc(to)}&date=$date&seats=$seats" +
            "&fromLat=${fromLat ?: ""}&fromLng=${fromLng ?: ""}&toLat=${toLat ?: ""}&toLng=${toLng ?: ""}"
    // One ride before asking for it, then the booking it becomes.
    const val RIDE_PATTERN = "rider/ride/{id}?boardM={boardM}&alightM={alightM}&board={board}&alight={alight}&seats={seats}&walkTo={walkTo}&walkFrom={walkFrom}"
    // walkTo / walkFrom: straight-line metres from the chosen places to the pick-up and drop-off, -1 when unknown.
    fun ride(id: String, boardM: Int, alightM: Int, board: String, alight: String, seats: Int, walkTo: Int? = null, walkFrom: Int? = null) =
        "rider/ride/${enc(id)}?boardM=$boardM&alightM=$alightM&board=${enc(board)}&alight=${enc(alight)}&seats=$seats" +
            "&walkTo=${walkTo ?: -1}&walkFrom=${walkFrom ?: -1}"
    const val BOOKING_PATTERN = "rider/booking/{id}"
    fun booking(id: String) = "rider/booking/${enc(id)}"
    const val DRIVER_PUBLISH_ROUTE_PATTERN =
        "driver/publish/route?from={from}&to={to}&fromLat={fromLat}&fromLng={fromLng}&toLat={toLat}&toLng={toLng}&date={date}&seats={seats}"
    const val DRIVER_REQUESTS_PATTERN = "driver/trips/{id}/requests"
    fun driverRequests(id: String) = "driver/trips/${enc(id)}/requests"
    fun driverPublishRoute(
        from: String, to: String, fromLat: Double, fromLng: Double, toLat: Double, toLng: Double,
        date: String = "", seats: Int = 0,
    ) = "driver/publish/route?from=${enc(from)}&to=${enc(to)}&fromLat=$fromLat&fromLng=$fromLng&toLat=$toLat&toLng=$toLng" +
        "&date=$date&seats=$seats"

    // Opened from Profile and from the driver's checklist on Home.
    const val DRIVER_IDENTITY = "account/id"
    const val ACCOUNT_DETAILS = "account/details"
    const val ACCOUNT_PAYMENT = "account/payment"
    const val ACCOUNT_SETTINGS = "account/settings"
    const val ACCOUNT_EMAIL = "account/email"
    const val ACCOUNT_PASSKEYS = "account/passkeys"
    /** The driver's own car, filled in to edit. */
    const val ACCOUNT_VEHICLE = "account/vehicle"
    const val ACCOUNT_VEHICLE_ADD = "account/vehicle/add"
    const val ACCOUNT_SUPPORT = "account/support"
    const val ACCOUNT_SAFETY = "account/safety"
    const val EMERGENCY_NUMBERS = "account/emergency"
    const val TRUSTED_CONTACTS = "account/contacts"
    const val NOTIFICATIONS = "notifications"
    const val DRIVER_NIN = "account/id/upload"
    const val DRIVER_LICENCE = "account/licence"
    const val DRIVER_VEHICLE_PAPERS = "account/vehicle-papers"
    const val BANK_ACCOUNT = "account/bank"
    const val MONEY_HISTORY = "account/money"

    const val DRIVER_HOME = RIDER_HOME
    const val DRIVER_TRIP_PATTERN = "driver/trip/{id}"
    fun driverTrip(id: String) = "driver/trip/${enc(id)}"

    // What comes after email verification (and after the optional passkey offer).
    const val NEXT_WELCOME = "welcome"
    const val NEXT_DRIVER_ID = "driver_id"
    const val NEXT_RIDER_HOME = "rider_home"
    const val NEXT_DRIVER_HOME = "driver_home"

    /** Screens that share the road: they fade into each other so the road stays still. */
    val ON_THE_ROAD = setOf(
        SPLASH, INTRO_PATTERN, LOGIN, SIGNUP, CODE_PATTERN, PASSKEY_OFFER_PATTERN, DRIVER_ID, DRIVER_CAR, WELCOME, DRIVER_SETUP_ID, DRIVER_SETUP_CAR,
    )

    /** Final route for a post-auth destination key. */
    fun destination(next: String): String = when (next) {
        NEXT_WELCOME -> WELCOME
        NEXT_DRIVER_ID -> DRIVER_ID
        NEXT_DRIVER_HOME -> DRIVER_HOME
        else -> RIDER_HOME
    }
}

private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
