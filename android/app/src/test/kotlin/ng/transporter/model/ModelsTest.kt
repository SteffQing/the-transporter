package ng.transporter.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelsTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    @Test
    fun formatNaira_formatsKoboAsNairaWithThousandsSeparators() {
        assertEquals("₦0", formatNaira(0))
        assertEquals("₦1", formatNaira(100))
        assertEquals("₦850", formatNaira(85000))
        assertEquals("₦1,234", formatNaira(123400))
        assertEquals("₦12,345", formatNaira(1234567))
    }

    @Test
    fun tripStatus_isOpen_onlyForActiveStatuses() {
        assertTrue(TripStatus.REQUESTED.isOpen)
        assertTrue(TripStatus.MATCHED.isOpen)
        assertTrue(TripStatus.DRIVER_ARRIVED.isOpen)
        assertTrue(TripStatus.IN_PROGRESS.isOpen)
        assertFalse(TripStatus.COMPLETED.isOpen)
        assertFalse(TripStatus.CANCELLED.isOpen)
    }

    @Test
    fun session_decodesFromApiSnakeCaseJson() {
        val s = json.decodeFromString(
            Session.serializer(),
            """{"access_token":"a","refresh_token":"r","user_id":"u1","role":"driver"}""",
        )
        assertEquals("a", s.accessToken)
        assertEquals("r", s.refreshToken)
        assertEquals("u1", s.userId)
        assertEquals("driver", s.role)
    }

    @Test
    fun user_decodesTheDriverStatus_andIgnoresWhatTheAppDoesNotUse() {
        val u = json.decodeFromString(
            User.serializer(),
            """{"id":"u1","email":"a@b.com","full_name":"Ada Obi","role":"driver","driver_status":"approved","admin_role":"support"}""",
        )
        assertEquals("approved", u.driverStatus)
    }

    @Test
    fun user_fromAnOlderServer_hasNoDriverStatus() {
        val u = json.decodeFromString(User.serializer(), """{"id":"u1","email":"a@b.com","full_name":"Ada Obi","role":"rider","driver_status":null}""")
        assertEquals(null, u.driverStatus)
        val older = json.decodeFromString(User.serializer(), """{"id":"u1","email":"a@b.com","full_name":"Ada Obi","role":"rider"}""")
        assertEquals(null, older.driverStatus)
    }

    @Test
    fun tripStatus_decodesFromApiNames() {
        assertEquals(TripStatus.REQUESTED, json.decodeFromString(TripStatus.serializer(), "\"requested\""))
        assertEquals(TripStatus.DRIVER_ARRIVED, json.decodeFromString(TripStatus.serializer(), "\"driver_arrived\""))
        assertEquals(TripStatus.IN_PROGRESS, json.decodeFromString(TripStatus.serializer(), "\"in_progress\""))
        assertEquals(TripStatus.CANCELLED, json.decodeFromString(TripStatus.serializer(), "\"cancelled\""))
    }

    @Test
    fun tripView_decodesNestedDriverAndLocation_andIgnoresUnknownFields() {
        val view = json.decodeFromString(
            TripView.serializer(),
            """{
              "id":"t1","rider_id":"u1","driver_id":"d1","pickup_point_id":1,"dropoff_point_id":2,
              "seats":2,"status":"in_progress","fare_kobo":85000,"payment_method":"cash",
              "driver":{"user_id":"d1","full_name":"Musa Bello","vehicle_make":"Toyota",
                        "vehicle_model":"Corolla","vehicle_color":"Silver","plate_number":"ABC123"},
              "driver_location":{"lat":7.8,"lng":6.74},
              "new_server_field":"ignored"
            }""",
        )
        assertEquals("t1", view.id)
        assertEquals(TripStatus.IN_PROGRESS, view.status)
        assertEquals("Musa Bello", view.driver?.fullName)
        assertEquals("ABC123", view.driver?.plateNumber)
        assertEquals(7.8, view.driverLocation?.lat ?: 0.0, 0.0001)
    }

    @Test
    fun driverMe_decodesStatusAndOnlineFlag() {
        val me = json.decodeFromString(
            DriverMe.serializer(),
            """{"driver":{"user_id":"u1","status":"pending","vehicle_make":"Toyota",
                 "vehicle_model":"Corolla","vehicle_color":"Silver","plate_number":"ABC123","seats":4},
                 "online":true}""",
        )
        assertEquals("pending", me.driver.status)
        assertTrue(me.online)
    }
}
