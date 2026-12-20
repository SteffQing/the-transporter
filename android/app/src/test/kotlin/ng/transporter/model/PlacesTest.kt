package ng.transporter.model

import org.junit.Assert.assertEquals
import org.junit.Test

class PlacesTest {
    @Test
    fun subtitle_joinsAreaAndState_skippingBlanksAndTheNameItself() {
        assertEquals("Lokoja, Kogi", PlaceResult(name = "Ganaja", area = "Lokoja", state = "Kogi").subtitle)
        assertEquals("Kogi", PlaceResult(name = "Lokoja", area = "Lokoja", state = "Kogi").subtitle)
        assertEquals("FCT", PlaceResult(name = "Abuja", state = "FCT").subtitle)
        assertEquals("", PlaceResult(name = "Lokoja").subtitle)
    }

    @Test
    fun subtitle_startsWithTheKind_whenThePlaceHasOne() {
        assertEquals(
            "Junction · Lokoja, Kogi",
            PlaceResult(name = "Ganaja Junction", area = "Lokoja", state = "Kogi", kind = "Junction").subtitle,
        )
        assertEquals("Town · Kogi", PlaceResult(name = "Lokoja", state = "Kogi", kind = "Town").subtitle)
        assertEquals("Town", PlaceResult(name = "Lokoja", kind = "Town").subtitle)
    }

    @Test
    fun searchResult_instantApproval_onlyForAuto() {
        assertEquals(true, SearchResult(approval = "auto").instantApproval)
        assertEquals(false, SearchResult(approval = "manual").instantApproval)
        assertEquals(false, SearchResult().instantApproval)
    }
}
