package ng.transporter.network

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.HttpException
import java.io.IOException

class NetworkUtilsTest {
    private fun httpError(code: Int, body: String): HttpException =
        HttpException(retrofit2.Response.error<Any>(code, body.toResponseBody("application/json".toMediaType())))

    @Test
    fun userMessage_noConnection_forIOException() {
        assertEquals("No connection. Check your internet and try again.", IOException("boom").userMessage())
    }

    @Test
    fun userMessage_generic_forUnknownThrowable() {
        assertEquals("Something went wrong", IllegalStateException("boom").userMessage())
    }

    @Test
    fun userMessage_usesServerMessage_whenPresent() {
        val e = httpError(409, """{"error":{"code":"conflict","message":"Seat already taken"}}""")
        assertEquals("Seat already taken", e.userMessage())
    }

    @Test
    fun userMessage_fallsBackToStatusCode_whenNoMessage() {
        assertEquals("Something went wrong (404)", httpError(404, "{}").userMessage())
    }
}
