package ng.transporter.ui

import ng.transporter.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.cos

class ReachRingTest {
    @Test
    fun theRingIsClosed_andItsRadiusAway() {
        val center = LatLng(9.06, 7.49)
        val ring = reachRing(MapReach(center, 10_000), steps = 8)
        assertEquals(9, ring.size)
        assertEquals(ring.first(), ring.last())
        for (p in ring) {
            val north = (p.lat - center.lat) * 111_320.0
            val east = (p.lng - center.lng) * 111_320.0 * cos(Math.toRadians(center.lat))
            assertEquals(10_000.0, kotlin.math.hypot(north, east), 50.0)
        }
    }
}
