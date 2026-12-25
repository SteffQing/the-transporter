package ng.transporter.driver

import org.junit.Assert.assertEquals
import org.junit.Test

class RequestLabelTest {
    @Test
    fun requestsAreInTheDriversWords_neverTheServers() {
        assertEquals("Wants a seat", requestLabel("pending"))
        assertEquals("Accepted, not paid yet", requestLabel("approved"))
        assertEquals("Didn't show up", requestLabel("no_show"))
        assertEquals("Something new", requestLabel("something_new"))
    }
}
