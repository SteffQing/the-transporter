package ng.transporter.ui

import kotlinx.coroutines.test.runTest
import ng.transporter.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LivingMapTest {
    private val road = listOf(LatLng(0.0, 0.0), LatLng(0.0, 1.0), LatLng(0.0, 4.0))

    @Test
    fun routePath_walksByDistanceNotByPoint() {
        val path = RoutePath(road)
        assertEquals(LatLng(0.0, 0.0), path.at(0f))
        assertEquals(2.0, path.at(0.5f)!!.lng, 1e-6)
        assertEquals(4.0, path.at(1f)!!.lng, 1e-6)
        assertEquals(4.0, path.at(3f)!!.lng, 1e-6)
    }

    @Test
    fun routePath_survivesShortAndFlatRoads() {
        assertNull(RoutePath(emptyList()).at(0.5f))
        assertEquals(LatLng(1.0, 1.0), RoutePath(listOf(LatLng(1.0, 1.0))).at(0.5f))
        assertEquals(LatLng(1.0, 1.0), RoutePath(listOf(LatLng(1.0, 1.0), LatLng(1.0, 1.0))).at(0.5f))
    }

    @Test
    fun reducedMotion_parksTheCarPartWay() = runTest {
        val shown = mutableListOf<LatLng>()
        driveAlong(road, reduced = true) { shown += it }
        assertEquals(1.8, shown.single().lng, 1e-4)
    }

    @Test
    fun googleStyles_areValidColours_andDifferAtNight() {
        val day = googleMapStyle(night = false)
        val night = googleMapStyle(night = true)
        assertTrue(Regex("#[0-9A-F]{6}").findAll(day).count() == 4)
        assertFalse(day == night)
        kotlinx.serialization.json.Json.parseToJsonElement(day)
        kotlinx.serialization.json.Json.parseToJsonElement(night)
    }

    @Test
    fun numberedPins_standApart_butFarOnesStayWhereTheyAre() {
        val places = listOf(LatLng(9.07, 7.42), LatLng(9.06, 7.44), LatLng(9.06, 7.44), LatLng(6.5, 3.4))
        val world = 256.0 * 128 // zoom 7: all of Nigeria
        val at = spreadPins(places, world, 40.0)
        fun x(p: LatLng) = (p.lng + 180) / 360 * world
        fun y(p: LatLng) = -Math.toDegrees(kotlin.math.asinh(kotlin.math.tan(Math.toRadians(p.lat)))) / 360 * world
        for (i in at.indices) for (j in 0 until i) {
            assertTrue("$i and $j", kotlin.math.hypot(x(at[i]) - x(at[j]), y(at[i]) - y(at[j])) >= 39.5)
        }
        assertEquals(6.5, at[3].lat, 1e-6)
        assertEquals(3.4, at[3].lng, 1e-6)
    }

    @Test
    fun numberedPins_zoomedIn_areExactlyOnTheirPlaces() {
        val places = listOf(LatLng(9.07, 7.42), LatLng(9.06, 7.44))
        spreadPins(places, 256.0 * (1 shl 16), 40.0).zip(places) { a, b ->
            assertEquals(b.lat, a.lat, 1e-6)
            assertEquals(b.lng, a.lng, 1e-6)
        }
    }

    @Test
    fun art_followsTheKindOfPlace() {
        assertEquals(Art.Station, Art.forPlace("Jabi Park", "Bus station"))
        assertEquals(Art.Market, Art.forPlace("Zuba", "Market"))
        assertEquals(Art.Junction, Art.forPlace("Ganaja", "Junction"))
        assertEquals(Art.Lokoja, Art.forPlace("Lokoja", "City"))
        assertEquals(Art.Town, Art.forPlace("Abaji", ""))
    }
}
