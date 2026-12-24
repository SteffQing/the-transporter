package ng.transporter.network

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import ng.transporter.testing.FakeTransporterApi
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.IOException
import javax.inject.Provider

@OptIn(ExperimentalCoroutinesApi::class)
class MapChoiceTest {
    private val api = FakeTransporterApi()

    private fun TestScope.choice(preferGoogle: Boolean = true) =
        MapChoice(Provider { api }, preferGoogle, backgroundScope)

    private fun answer(map: String) {
        api.onMapConfig = { MapConfigResponse(map) }
    }

    @Test
    fun startsOnGoogle_whenTheBuildPrefersIt_elseOnTheOpenMap() = runTest {
        assertEquals(MapKind.GOOGLE, choice(preferGoogle = true).current.value)
        assertEquals(MapKind.OPEN, choice(preferGoogle = false).current.value)
    }

    @Test
    fun mapConfig_decidesTheMap() = runTest {
        val choice = choice()
        answer("open")
        choice.refreshNow()
        assertEquals(MapKind.OPEN, choice.current.value)
        answer("google")
        choice.refreshNow()
        assertEquals(MapKind.GOOGLE, choice.current.value)
    }

    @Test
    fun mapConfig_neverTurnsGoogleOn_whenTheBuildHasNoKey() = runTest {
        val choice = choice(preferGoogle = false)
        answer("google")
        choice.refreshNow()
        assertEquals(MapKind.OPEN, choice.current.value)
    }

    @Test
    fun failedOrUnknownAnswer_keepsTheCurrentChoice() = runTest {
        val choice = choice()
        api.onMapConfig = { throw IOException("offline") }
        choice.refreshNow()
        assertEquals(MapKind.GOOGLE, choice.current.value)

        answer("open")
        choice.refreshNow()
        api.onMapConfig = { throw IOException("offline") }
        choice.refreshNow()
        assertEquals(MapKind.OPEN, choice.current.value)

        answer("somethingnew")
        choice.refreshNow()
        assertEquals(MapKind.OPEN, choice.current.value)
    }

    @Test
    fun googleThatNeverLoads_switchesToOpenAfterEightSeconds() = runTest {
        val choice = choice()
        launch { choice.watchGoogleLoad { false } }
        advanceTimeBy(GOOGLE_LOAD_TIMEOUT_MS - 1)
        runCurrent()
        assertEquals(MapKind.GOOGLE, choice.current.value)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(MapKind.OPEN, choice.current.value)
    }

    @Test
    fun loadTimeout_is8Seconds() {
        assertEquals(8_000L, GOOGLE_LOAD_TIMEOUT_MS)
    }

    @Test
    fun loadFailure_sticksForTheSession_evenWhenTheServerSaysGoogle() = runTest {
        val choice = choice()
        launch { choice.watchGoogleLoad { false } }
        advanceTimeBy(GOOGLE_LOAD_TIMEOUT_MS)
        runCurrent()
        assertEquals(MapKind.OPEN, choice.current.value)

        answer("google")
        choice.refreshNow()
        assertEquals(MapKind.OPEN, choice.current.value)
    }

    @Test
    fun googleThatLoadsInTime_staysOnGoogle_andALaterSlowMapIsNotAFailure() = runTest {
        val choice = choice()
        launch { choice.watchGoogleLoad { true } }
        advanceTimeBy(GOOGLE_LOAD_TIMEOUT_MS)
        runCurrent()
        assertEquals(MapKind.GOOGLE, choice.current.value)

        // Google has worked on this phone, so a later slow map (a weak signal) is left alone.
        launch { choice.watchGoogleLoad { false } }
        advanceTimeBy(GOOGLE_LOAD_TIMEOUT_MS * 2)
        runCurrent()
        assertEquals(MapKind.GOOGLE, choice.current.value)
    }

    @Test
    fun aMapThatLeavesTheScreen_isNotJudged() = runTest {
        val choice = choice()
        val watching = launch { choice.watchGoogleLoad { false } }
        advanceTimeBy(GOOGLE_LOAD_TIMEOUT_MS - 1)
        watching.cancel()
        advanceTimeBy(GOOGLE_LOAD_TIMEOUT_MS)
        runCurrent()
        assertEquals(MapKind.GOOGLE, choice.current.value)
    }

    @Test
    fun start_asksNow_thenEveryFiveMinutes_untilStop() = runTest {
        val choice = choice()
        choice.start()
        choice.start() // a second start does not run a second loop
        runCurrent()
        assertEquals(1, api.mapConfigCalls)

        advanceTimeBy(MAP_CONFIG_REFRESH_MS - 1)
        runCurrent()
        assertEquals(1, api.mapConfigCalls)

        answer("open")
        advanceTimeBy(1)
        runCurrent()
        assertEquals(2, api.mapConfigCalls)
        assertEquals(MapKind.OPEN, choice.current.value)

        advanceTimeBy(MAP_CONFIG_REFRESH_MS)
        runCurrent()
        assertEquals(3, api.mapConfigCalls)

        choice.stop()
        advanceTimeBy(MAP_CONFIG_REFRESH_MS * 3)
        runCurrent()
        assertEquals(3, api.mapConfigCalls)

        // Back in the foreground: asks again straight away.
        choice.start()
        runCurrent()
        assertEquals(4, api.mapConfigCalls)
    }

    @Test
    fun refreshEveryFiveMinutes_isFiveMinutes() {
        assertEquals(300_000L, MAP_CONFIG_REFRESH_MS)
    }
}

class MapHeaderInterceptorTest {
    private lateinit var server: MockWebServer
    private val api = FakeTransporterApi()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun choice() = MapChoice(Provider { api }, preferGoogle = true, scope = CoroutineScope(Job()))

    private fun send(client: OkHttpClient, path: String): String? {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        client.newCall(Request.Builder().url(server.url(path)).build()).execute().close()
        return server.takeRequest().getHeader("X-Map")
    }

    @Test
    fun sendsNothing_whileGoogleIsShowing() {
        val client = OkHttpClient.Builder().addInterceptor(MapHeaderInterceptor(choice())).build()
        assertNull(send(client, "/v1/places/search?q=lokoja"))
        assertNull(send(client, "/v1/routes?from_lat=1"))
    }

    @Test
    fun sendsXMapOpen_whileTheOpenMapIsShowing() {
        val choice = choice()
        choice.googleFailed()
        val client = OkHttpClient.Builder().addInterceptor(MapHeaderInterceptor(choice)).build()
        assertEquals("open", send(client, "/v1/places/search?q=lokoja"))
        assertEquals("open", send(client, "/v1/places/reverse?lat=1&lng=2"))
        assertEquals("open", send(client, "/v1/routes?from_lat=1"))
        assertEquals("open", send(client, "/v1/routes/alternatives?from_lat=1"))
    }

    @Test
    fun followsTheChoice_asItChanges() {
        val choice = choice()
        val client = OkHttpClient.Builder().addInterceptor(MapHeaderInterceptor(choice)).build()
        assertNull(send(client, "/v1/places/search?q=a"))
        choice.googleFailed()
        assertEquals("open", send(client, "/v1/places/search?q=a"))
    }
}
