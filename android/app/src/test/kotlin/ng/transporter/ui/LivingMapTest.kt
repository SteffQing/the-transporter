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
}
