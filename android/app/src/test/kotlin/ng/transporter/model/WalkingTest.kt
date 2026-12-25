package ng.transporter.model

import org.junit.Assert.assertEquals
import org.junit.Test

class WalkingTest {
    @Test
    fun aWalkIsSaidInMinutes_andTooFarSaysSo() {
        assertEquals("Right by your start", walkWords(40, "your start"))
        assertEquals("1.2 km from your start, about 19 min on foot", walkWords(1_200, "your start"))
        assertEquals("3 km from where you're going, too far to walk", walkWords(3_000, "where you're going"))
    }
}
