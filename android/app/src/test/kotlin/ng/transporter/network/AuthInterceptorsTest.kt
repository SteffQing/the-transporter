package ng.transporter.network

import kotlinx.coroutines.runBlocking
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testJson
import ng.transporter.testing.testSession
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import javax.inject.Provider

class AuthInterceptorsTest {
    private lateinit var server: MockWebServer
    private lateinit var store: InMemorySessionStore

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        store = InMemorySessionStore()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun jsonResponse(body: String): MockResponse =
        MockResponse().setResponseCode(200).setBody(body).addHeader("Content-Type", "application/json")

    private fun userJson() =
        """{"id":"u1","email":"ada@example.com","full_name":"Ada Obi","role":"rider"}"""

    private fun apiFor(client: OkHttpClient): TransporterApi =
        Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(client)
            .addConverterFactory(testJson().asConverterFactory("application/json".toMediaType()))
            .build()
            .create(TransporterApi::class.java)

    @Test
    fun authHeader_addsBearerToken_whenSignedIn() = runBlocking {
        store.save(testSession(access = "token-abc"))
        server.enqueue(jsonResponse(userJson()))
        val api = apiFor(OkHttpClient.Builder().addInterceptor(AuthHeaderInterceptor(store)).build())

        val user = api.me()

        assertEquals("Ada Obi", user.fullName)
        assertEquals("Bearer token-abc", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun authHeader_sendsNoHeader_whenSignedOut() = runBlocking {
        server.enqueue(jsonResponse(userJson()))
        val api = apiFor(OkHttpClient.Builder().addInterceptor(AuthHeaderInterceptor(store)).build())

        api.me()

        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun refresher_on401_refreshesRetriesAndSavesTheNewSession() = runBlocking {
        store.save(testSession(access = "old-access", refresh = "old-refresh"))
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path == "/v1/auth/refresh" -> jsonResponse(
                    """{"access_token":"new-access","refresh_token":"new-refresh","user_id":"u1","role":"rider"}"""
                )
                request.getHeader("Authorization") == "Bearer new-access" -> jsonResponse(userJson())
                else -> MockResponse().setResponseCode(401)
            }
        }
        val holder = arrayOfNulls<TransporterApi>(1)
        val client = OkHttpClient.Builder()
            .addInterceptor(AuthHeaderInterceptor(store))
            .authenticator(TokenRefresher(store, Provider { holder[0]!! }))
            .build()
        holder[0] = apiFor(client)

        val user = holder[0]!!.me()

        assertEquals("Ada Obi", user.fullName)
        assertEquals("new-access", store.current()?.accessToken)
        assertEquals("new-refresh", store.current()?.refreshToken)
    }

    @Test
    fun refresher_whenRefreshFails_clearsSessionAndLetsTheCallFail() = runBlocking {
        store.save(testSession(access = "old-access", refresh = "old-refresh"))
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.path == "/v1/auth/refresh") MockResponse().setResponseCode(500)
                else MockResponse().setResponseCode(401)
        }
        val holder = arrayOfNulls<TransporterApi>(1)
        val client = OkHttpClient.Builder()
            .addInterceptor(AuthHeaderInterceptor(store))
            .authenticator(TokenRefresher(store, Provider { holder[0]!! }))
            .build()
        holder[0] = apiFor(client)

        val result = runCatching { holder[0]!!.me() }

        assertTrue(result.isFailure)
        assertNull(store.current())
    }
}
