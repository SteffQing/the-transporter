package ng.transporter.network

import kotlinx.coroutines.runBlocking
import ng.transporter.model.TripStatus
import ng.transporter.testing.testJson
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** Request shape and response decoding for the Retrofit API, against a local mock server. */
class TransporterApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: TransporterApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        api = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .addConverterFactory(testJson().asConverterFactory("application/json".toMediaType()))
            .build()
            .create(TransporterApi::class.java)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun jsonResponse(body: String): MockResponse =
        MockResponse().setResponseCode(200).setBody(body).addHeader("Content-Type", "application/json")

    @Test
    fun verifyOtp_postsJsonBody_andParsesSession() = runBlocking {
        server.enqueue(jsonResponse("""{"access_token":"a","refresh_token":"r","user_id":"u1","role":"driver"}"""))

        val session = api.verifyOtp(VerifyBody("ada@example.com", "123456"))

        assertEquals("a", session.accessToken)
        assertEquals("r", session.refreshToken)
        assertEquals("driver", session.role)
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/v1/auth/otp/verify", req.path)
        assertEquals("""{"email":"ada@example.com","code":"123456"}""", req.body.readUtf8())
        assertEquals("application/json", req.getHeader("Content-Type")?.substringBefore(";"))
    }

    @Test
    fun mapConfig_getsThePublicMapChoice() = runBlocking {
        server.enqueue(jsonResponse("""{"map":"open"}"""))

        assertEquals("open", api.mapConfig().map)

        val req = server.takeRequest()
        assertEquals("GET", req.method)
        assertEquals("/v1/map-config", req.path)
    }

    @Test
    fun route_readsWhoDrewTheRoad() = runBlocking {
        server.enqueue(jsonResponse("""{"id":"r1","provider":"google","distance_m":1000,"duration_s":60}"""))

        assertEquals("google", api.route(1.0, 2.0, 3.0, 4.0).provider)
    }

    @Test
    fun trip_getParsesTripViewWithDriverAndLocation() = runBlocking {
        server.enqueue(
            jsonResponse(
                """{"id":"t1","rider_id":"u1","driver_id":"d1","pickup_point_id":1,"dropoff_point_id":2,
                    "seats":2,"status":"matched","fare_kobo":85000,"payment_method":"cash",
                    "driver":{"user_id":"d1","full_name":"Musa Bello","vehicle_make":"Toyota",
                              "vehicle_model":"Corolla","vehicle_color":"Silver","plate_number":"ABC123"},
                    "driver_location":{"lat":7.8,"lng":6.74}}"""
            )
        )

        val view = api.trip("t1")

        assertEquals("t1", view.id)
        assertEquals(TripStatus.MATCHED, view.status)
        assertEquals("Musa Bello", view.driver?.fullName)
        assertEquals(7.8, view.driverLocation?.lat ?: 0.0, 0.0001)
        val req = server.takeRequest()
        assertEquals("GET", req.method)
        assertEquals("/v1/trips/t1", req.path)
    }

    @Test
    fun nearbyTrips_sendsThePlaceAndRadius_andParsesResults() = runBlocking {
        server.enqueue(
            jsonResponse(
                """{"results":[{"trip_id":"t1","approval":"auto","from":{"name":"Jabi Park","city":"Abuja","lat":9.06,"lng":7.42},
                    "to":{"name":"Lokoja","city":"Lokoja","lat":7.8,"lng":6.74},"departure_at":"2026-12-24T07:30:00+01:00",
                    "distance_from_user_m":3200,"seats_left":3,"contribution_kobo":750000,"driver":{"name":"Musa B."}}]}"""
            )
        )

        val trip = api.nearbyTrips(7.8, 6.7, 50).results.single()

        assertEquals("Abuja", trip.from.label)
        assertEquals(3200, trip.distanceFromUserM)
        assertEquals(750000L, trip.contributionKobo)
        assertEquals("Musa B.", trip.driver.name)
        assertEquals("/v1/trips/nearby?lat=7.8&lng=6.7&radius_km=50&days=7&limit=10", server.takeRequest().path)
    }

    @Test
    fun driverMe_parsesTheResponseWithoutAnOnlineFlag() = runBlocking {
        server.enqueue(
            jsonResponse(
                """{"driver":{"user_id":"d1","status":"approved","vehicle_make":"Toyota","vehicle_model":"Sienna",
                    "vehicle_color":"Blue","plate_number":"ABC123","seats":6}}"""
            )
        )
        assertEquals(6, api.driverMe().driver.seats)
    }

    @Test
    fun boardPassenger_sendsTheCode_andStartReturnsThePlannedTrip() = runBlocking {
        server.enqueue(jsonResponse("""{"id":"b1","status":"confirmed","boarded_at":"2026-12-24T07:31:00+01:00"}"""))
        api.boardPassenger("b1", BoardBody("0042"))
        val board = server.takeRequest()
        assertEquals("/v1/bookings/b1/board", board.path)
        assertEquals("""{"code":"0042"}""", board.body.readUtf8())

        server.enqueue(jsonResponse("""{"id":"t1","driver_id":"d1","status":"in_progress","departure_at":"2026-12-24T07:30:00+01:00","stops":[]}"""))
        assertEquals("in_progress", api.startTrip("t1").status)
        assertEquals("/v1/trips/t1/start", server.takeRequest().path)
    }

    @Test
    fun papers_goAsOnePartPerFile_andMoneyCallsMatchTheServer() = runBlocking {
        server.enqueue(jsonResponse("""{"id":4,"user_id":"u1","kind":"licence","status":"submitted","details":{},"files":["licence_photo.jpg"],"note":""}"""))
        val check = api.submitLicence(
            listOf(
                MultipartBody.Part.createFormData("licence_number", "AAA00000AA00"),
                MultipartBody.Part.createFormData("licence_photo", "licence.jpg", ByteArray(3).toRequestBody("image/jpeg".toMediaType())),
            ),
        )
        assertEquals("submitted", check.status)
        val sent = server.takeRequest()
        assertEquals("/v1/verification/licence", sent.path)
        val body = sent.body.readUtf8()
        assertTrue(body.contains("name=\"licence_number\""))
        assertTrue(body.contains("name=\"licence_photo\"; filename=\"licence.jpg\""))

        server.enqueue(jsonResponse("""{"bank_account":null}"""))
        assertNull(api.bankAccount().bankAccount)
        server.takeRequest()

        server.enqueue(jsonResponse("""{"bank_account":{"bank_code":"090267","bank_name":"Kuda","last4":"4321","account_name":"ADA OBI"}}"""))
        assertEquals("4321", api.saveBankAccount(BankAccountBody("090267", "0123454321")).bankAccount?.last4)
        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        assertEquals("""{"bank_code":"090267","account_number":"0123454321"}""", put.body.readUtf8())

        server.enqueue(jsonResponse("""{"transfers":[{"id":1,"kind":"payout","booking_id":null,"trip_id":"t1","amount_kobo":950000,"status":"ready","created_at":"2026-12-21T09:00:00Z","sent_at":null}]}"""))
        assertEquals(950000L, api.transfers().transfers.single().amountKobo)
    }

    @Test
    fun requestTrip_serializesSnakeCaseFields() = runBlocking {
        server.enqueue(jsonResponse("""{"id":"t9","rider_id":"u1","pickup_point_id":1,"dropoff_point_id":2,"seats":2,"status":"requested","fare_kobo":170000,"payment_method":"wallet"}"""))

        val trip = api.requestTrip(RequestTripBody(1, 2, 2, "wallet"))

        assertEquals("t9", trip.id)
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/v1/trips", req.path)
        assertEquals(
            """{"pickup_point_id":1,"dropoff_point_id":2,"seats":2,"payment_method":"wallet"}""",
            req.body.readUtf8(),
        )
    }

    @Test
    fun pickupPoints_parsesList_withOptionalCityQuery() = runBlocking {
        server.enqueue(
            jsonResponse(
                """{"points":[{"id":1,"name":"Ganaja","area":"Lokoja","city":"Lokoja","lat":7.8,"lng":6.74,"active":true}]}"""
            )
        )

        val points = api.pickupPoints("Lokoja").points

        assertEquals(1, points.size)
        assertEquals("Ganaja", points[0].name)
        assertEquals("/v1/pickup-points?city=Lokoja", server.takeRequest().path)
    }

    @Test
    fun updateMe_sendsOnlyProvidedFields() = runBlocking {
        server.enqueue(jsonResponse("""{"id":"u1","email":"ada@example.com","full_name":"Ada Obi","role":"rider"}"""))

        api.updateMe(UpdateMeBody(fullName = "Ada Obi"))

        val req = server.takeRequest()
        assertEquals("PATCH", req.method)
        assertEquals("/v1/me", req.path)
        val body = req.body.readUtf8()
        assertEquals("""{"full_name":"Ada Obi"}""", body)
        assertNull(req.getHeader("X-Anything-Unexpected"))
    }

    @Test
    fun emailChange_asksForACode_thenConfirmsIt() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(202).setBody("""{"status":"code sent"}""").addHeader("Content-Type", "application/json"))
        server.enqueue(jsonResponse("""{"email":"new@example.com"}"""))

        api.requestEmailChange(EmailBody("new@example.com")).orThrow()
        val done = api.confirmEmailChange(VerifyBody("new@example.com", "482913"))

        val ask = server.takeRequest()
        assertEquals("POST", ask.method)
        assertEquals("/v1/me/email", ask.path)
        assertEquals("""{"email":"new@example.com"}""", ask.body.readUtf8())
        val confirm = server.takeRequest()
        assertEquals("/v1/me/email/confirm", confirm.path)
        assertEquals("""{"email":"new@example.com","code":"482913"}""", confirm.body.readUtf8())
        assertEquals("new@example.com", done.email)
    }

    @Test
    fun me_readsTheDriverStatus_whenThereIsOne() = runBlocking {
        server.enqueue(jsonResponse("""{"id":"u1","email":"d@example.com","full_name":"Dele","role":"driver","driver_status":"pending","admin_role":null}"""))
        assertEquals("pending", api.me().driverStatus)
    }
}
