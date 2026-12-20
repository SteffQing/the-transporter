package ng.transporter.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingTest {
    @Test
    fun formatDuration_readsAsHoursAndMinutes() {
        assertEquals("< 1m", formatDuration(0))
        assertEquals("< 1m", formatDuration(20))
        assertEquals("1m", formatDuration(45))
        assertEquals("45m", formatDuration(45 * 60))
        assertEquals("1h", formatDuration(3600))
        assertEquals("1h 30m", formatDuration(90 * 60))
        assertEquals("4h 47m", formatDuration(287 * 60))
        assertEquals("4h 47m", formatDuration(287 * 60 + 20))
    }

    @Test
    fun formatDistance_switchesToKilometresAtAThousandMetres() {
        assertEquals("0 m", formatDistance(0))
        assertEquals("850 m", formatDistance(850))
        assertEquals("1 km", formatDistance(1000))
        assertEquals("1 km", formatDistance(1040))
        assertEquals("12.4 km", formatDistance(12400))
        assertEquals("322.1 km", formatDistance(322100))
        assertEquals("322 km", formatDistance(322000))
    }

    @Test
    fun standLabel_joinsHighwayAndRef_withoutDuplicates() {
        assertEquals(
            "Primary road · F119",
            RouteStand(lat = 7.82, lng = 6.74, highway = "Primary road", ref = "F119").label,
        )
        assertEquals("Okene Road", RouteStand(highway = "Okene Road").label)
        assertEquals("A123", RouteStand(ref = "A123").label)
        assertEquals("", RouteStand(lat = 7.8, lng = 6.7).label)
        assertEquals("Trunk road", RouteStand(highway = "Trunk road", ref = "Trunk road").label)
    }

    @Test
    fun standCoords_areSetOnlyWhenAPointWasReturned() {
        assertFalse(RouteStand().hasCoords)
        assertTrue(RouteStand(lat = 7.82, lng = 6.74).hasCoords)
        assertTrue(RouteStand(lat = 0.0, lng = 6.74).hasCoords)
    }

    @Test
    fun routeResponse_parsesTheBackendJson() {
        val json = """
            {"distance_m":322100,"duration_s":17220,
             "geometry":[{"lat":7.82,"lng":6.74},{"lat":9.06,"lng":7.49}],
             "from":{"lat":7.8289,"lng":6.0727,"highway":"Primary road","ref":"F119","distance_m":47},
             "to":{"lat":9.6109,"lng":6.5512,"highway":"Primary road","ref":"F126","distance_m":707}}
        """.trimIndent()
        val route = Json { ignoreUnknownKeys = true }.decodeFromString<RouteResponse>(json)
        assertEquals(322100, route.distanceM)
        assertEquals(17220, route.durationS)
        assertEquals(2, route.geometry.size)
        assertEquals(9.06, route.geometry[1].lat, 0.0001)
        assertEquals("Wait on Primary road · F119", "Wait on ${route.from.label}")
        assertEquals("Primary road · F126", route.to.label)
        assertEquals(707, route.to.distanceM)
    }
}
