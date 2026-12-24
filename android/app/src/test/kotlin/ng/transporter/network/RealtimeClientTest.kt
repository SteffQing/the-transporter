package ng.transporter.network

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import ng.transporter.model.LatLng
import ng.transporter.model.ServerEvent
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testJson
import ng.transporter.testing.testSession
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** A socket that only does what the test says: open, fail, close or deliver a message. */
private class FakeSocket(val token: String, val listener: WebSocketListener) : WebSocket {
    var cancelled = false
    val sent = mutableListOf<String>()
    private val request = Request.Builder().url("http://localhost/v1/ws").build()

    override fun request(): Request = request
    override fun queueSize(): Long = 0
    override fun send(text: String): Boolean = sent.add(text)
    override fun send(bytes: ByteString): Boolean = true
    override fun close(code: Int, reason: String?): Boolean { cancelled = true; return true }
    // Like OkHttp: cancelling a socket that is still going reports a failure.
    override fun cancel() {
        if (cancelled) return
        cancelled = true
        listener.onFailure(this, IOException("Canceled"), null)
    }

    private fun response(code: Int) = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("").build()
    fun open() = listener.onOpen(this, response(SWITCHING))
    fun fail(code: Int? = null) = listener.onFailure(this, IOException("gone"), code?.let { response(it) })
    fun closedByServer() = listener.onClosed(this, NORMAL, "bye")
    fun message(text: String) = listener.onMessage(this, text)

    companion object {
        const val SWITCHING = 101
        const val NORMAL = 1000
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class RealtimeClientTest {
    private val sessions = InMemorySessionStore(testSession(access = "access-1"))
    private val sockets = mutableListOf<FakeSocket>()
    private var network: ((NetworkChange) -> Unit)? = null
    private val signal = object : NetworkSignal {
        override fun watch(onChange: (NetworkChange) -> Unit): () -> Unit {
            network = onChange
            return { network = null }
        }
    }
    private val seen = mutableListOf<ServerEvent>()

    /** Jitter 0 waits exactly half of each step: 500 ms, 1 s, 2 s, ... up to 15 s. */
    private fun TestScope.client(jitter: Double = 0.0): RealtimeClient {
        val c = RealtimeClient(
            sessions = sessions,
            json = testJson(),
            opener = { token, listener -> FakeSocket(token, listener).also { sockets += it } },
            network = signal,
            backoff = Backoff(random = { jitter }),
            context = StandardTestDispatcher(testScheduler),
            clock = { testScheduler.currentTime },
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { c.events.collect { seen += it } }
        return c
    }

    private val last get() = sockets.last()
    private val openSockets get() = sockets.count { !it.cancelled }

    @Test
    fun start_connectsWithTheSessionToken_andSaysConnected() = runTest {
        val c = client()
        c.start()
        runCurrent()
        assertEquals(1, sockets.size)
        assertEquals("access-1", last.token)
        assertFalse(c.connected.value)
        last.open()
        assertTrue(c.connected.value)
        assertTrue("the first connection is not a reconnection", seen.isEmpty())
        c.stop()
    }

    @Test
    fun aDrop_waitsWithBackoff_doublingEachTime() = runTest {
        val c = client(jitter = 0.0)
        c.start()
        runCurrent()
        last.fail()
        runCurrent()
        assertFalse(c.connected.value)
        advanceTimeBy(499)
        runCurrent()
        assertEquals("no new try before the backoff ends", 1, sockets.size)
        advanceTimeBy(2)
        runCurrent()
        assertEquals(2, sockets.size)
        last.fail()
        runCurrent()
        advanceTimeBy(999)
        runCurrent()
        assertEquals("the second wait is twice as long", 2, sockets.size)
        advanceTimeBy(2)
        runCurrent()
        assertEquals(3, sockets.size)
        c.stop()
    }

    @Test
    fun jitter_spreadsTheWaitOverTheUpperHalf() = runTest {
        val c = client(jitter = 0.99)
        c.start()
        runCurrent()
        last.fail()
        runCurrent()
        advanceTimeBy(900)
        runCurrent()
        assertEquals("with full jitter the first wait is almost 1 s", 1, sockets.size)
        advanceTimeBy(100)
        runCurrent()
        assertEquals(2, sockets.size)
        c.stop()
    }

    @Test
    fun theWait_neverPassesTheCap() {
        val b = Backoff(baseMs = 1_000, maxMs = 30_000, random = { 0.999999 })
        val waits = List(12) { b.next() }
        assertTrue(waits.all { it <= 30_000 })
        assertTrue("it reaches the cap", waits.last() >= 29_000)
        b.reset()
        assertTrue("reset starts again at the base", b.next() <= 1_000)
    }

    @Test
    fun comingBack_saysReconnected_once() = runTest {
        val c = client()
        c.start()
        runCurrent()
        last.open()
        last.closedByServer()
        runCurrent()
        assertFalse(c.connected.value)
        advanceTimeBy(1_000)
        runCurrent()
        last.open()
        runCurrent()
        assertTrue(c.connected.value)
        assertEquals(listOf<ServerEvent>(ServerEvent.Reconnected), seen)
        c.stop()
    }

    @Test
    fun aFirstTryThatFails_thenWorks_isAReconnection() = runTest {
        // Opened offline: whatever loaded meanwhile may be missing.
        val c = client()
        c.start()
        runCurrent()
        last.fail()
        runCurrent()
        advanceTimeBy(1_000)
        runCurrent()
        last.open()
        assertEquals(listOf<ServerEvent>(ServerEvent.Reconnected), seen)
        c.stop()
    }

    @Test
    fun theNetworkComingBack_skipsTheWait() = runTest {
        val c = client()
        c.start()
        runCurrent()
        repeat(4) {
            last.fail()
            runCurrent()
            advanceTimeBy(20_000)
            runCurrent()
        }
        val before = sockets.size
        last.fail()
        runCurrent()
        advanceTimeBy(100)
        runCurrent()
        assertEquals("still waiting", before, sockets.size)
        network!!(NetworkChange.BACK)
        runCurrent()
        assertEquals("tried again at once", before + 1, sockets.size)
        c.stop()
    }

    @Test
    fun losingTheNetwork_dropsTheSocketAtOnce() = runTest {
        val c = client()
        c.start()
        runCurrent()
        last.open()
        network!!(NetworkChange.LOST)
        runCurrent()
        assertTrue(last.cancelled)
        assertFalse(c.connected.value)
        c.stop()
    }

    @Test
    fun startAgain_whileWaiting_triesNow_andNeverOpensTwo() = runTest {
        val c = client()
        c.start()
        runCurrent()
        last.fail()
        runCurrent()
        c.start() // the app came back to the front
        runCurrent()
        assertEquals(2, sockets.size)
        c.start()
        c.start()
        runCurrent()
        assertEquals("one socket at a time", 2, sockets.size)
        assertEquals(1, openSockets)
        c.stop()
    }

    @Test
    fun stopThenStart_closesTheOldSocketBeforeTheNewOne() = runTest {
        val c = client()
        c.start()
        runCurrent()
        val first = last
        first.open()
        c.stop()
        c.start()
        runCurrent()
        assertTrue(first.cancelled)
        assertEquals(2, sockets.size)
        assertEquals(1, openSockets)
        last.open()
        assertEquals("events were missed while stopped", listOf<ServerEvent>(ServerEvent.Reconnected), seen)
        c.stop()
        assertEquals(0, openSockets)
    }

    @Test
    fun callsFromAnOldSocket_areIgnored() = runTest {
        val c = client()
        c.start()
        runCurrent()
        val old = last
        old.fail()
        runCurrent()
        advanceTimeBy(1_000)
        runCurrent()
        last.open()
        old.message("""{"type":"notification.new","data":{}}""")
        old.closedByServer()
        runCurrent()
        assertTrue("the new socket is still up", c.connected.value)
        assertEquals(listOf<ServerEvent>(ServerEvent.Reconnected), seen)
        c.stop()
    }

    @Test
    fun a401_afterATokenRefreshElsewhere_triesTheNewTokenAtOnce() = runTest {
        val c = client()
        c.start()
        runCurrent()
        // The handshake's own refresh lost a race; a REST call has saved a new token meanwhile.
        sessions.save(testSession(access = "access-2"))
        last.fail(401)
        runCurrent()
        assertEquals("no backoff", 2, sockets.size)
        assertEquals("access-2", last.token)
        c.stop()
    }

    @Test
    fun a401_withTheSameToken_backsOff() = runTest {
        val c = client()
        c.start()
        runCurrent()
        last.fail(401)
        runCurrent()
        assertEquals(1, sockets.size)
        advanceTimeBy(501)
        runCurrent()
        assertEquals(2, sockets.size)
        c.stop()
    }

    @Test
    fun a401_afterSignOut_waitsForTheNextSignIn() = runTest {
        val c = client()
        c.start()
        runCurrent()
        sessions.clear() // the refresh failed, so the session was cleared
        last.fail(401)
        runCurrent()
        advanceTimeBy(10 * 60_000L)
        runCurrent()
        assertEquals("no tries while signed out", 1, sockets.size)
        sessions.save(testSession(access = "access-9"))
        runCurrent()
        assertEquals(2, sockets.size)
        assertEquals("access-9", last.token)
        c.stop()
    }

    @Test
    fun signingOut_dropsTheOpenSocket() = runTest {
        val c = client()
        c.start()
        runCurrent()
        last.open()
        sessions.clear()
        runCurrent()
        assertTrue(last.cancelled)
        assertFalse(c.connected.value)
        c.stop()
    }

    @Test
    fun aLongConnection_startsTheBackoffAgain() = runTest {
        val c = client()
        c.start()
        runCurrent()
        repeat(3) {
            last.fail()
            runCurrent()
            advanceTimeBy(10_000)
            runCurrent()
        }
        // Waits had grown to 4 s; a socket that stays up a while resets them.
        last.open()
        advanceTimeBy(RealtimeClient.STABLE_MS)
        last.closedByServer()
        runCurrent()
        val before = sockets.size
        advanceTimeBy(501)
        runCurrent()
        assertEquals(before + 1, sockets.size)
        c.stop()
    }

    @Test
    fun messages_becomeEvents_andLocationGoesOutOnlyWhileConnected() = runTest {
        val c = client()
        c.start()
        runCurrent()
        c.sendLocation(7.8, 6.74)
        assertTrue("nothing is sent before the socket opens", last.sent.isEmpty())
        last.open()
        last.message("""{"type":"trip.location","data":{"trip_id":"t1","lat":7.8,"lng":6.74,"at":"2026-12-25T10:00:00Z"}}""")
        runCurrent()
        val e = seen.single() as ServerEvent.TripLocation
        assertEquals(LatLng(7.8, 6.74), e.position)
        c.sendLocation(7.8, 6.74)
        assertEquals(listOf("""{"type":"location","lat":7.8,"lng":6.74}"""), last.sent)
        c.stop()
    }
}
