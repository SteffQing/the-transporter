package ng.transporter.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class LiveFixTest {
    private val lagos = ZoneOffset.ofHours(1)
    private val at = Instant.parse("2026-12-25T09:42:00Z").toEpochMilli() // 10:42 in Lagos
    private val fix = LiveFix(LatLng(7.8, 6.74), at)

    private fun words(ageMs: Long, connected: Boolean = true) =
        fixWords(fix, at + ageMs, none = "No location yet.", connected = connected, zone = lagos)

    @Test
    fun noPosition_isNone_andSaysSo() {
        assertEquals(FixState.NONE, fixState(null, at))
        assertEquals("No location yet.", fixWords(null, at, none = "No location yet."))
    }

    @Test
    fun upToAMinute_isLive_andSaysHowOld() {
        assertEquals(FixState.LIVE, fixState(fix, at))
        assertEquals(FixState.LIVE, fixState(fix, at + FIX_STALE_AFTER_MS))
        assertEquals("Updated just now", words(4_999))
        assertEquals("Updated 20 s ago", words(20_000))
        assertEquals("Updated 60 s ago", words(60_000))
    }

    @Test
    fun overAMinute_isStale_andSaysSinceWhen() {
        assertEquals(FixState.STALE, fixState(fix, at + FIX_STALE_AFTER_MS + 1))
        assertEquals(FixState.STALE, fixState(fix, at + FIX_LOST_AFTER_MS))
        assertEquals("Location hasn't updated since 10:42.", words(61_000))
    }

    @Test
    fun overFiveMinutes_isLost() {
        assertEquals(FixState.LOST, fixState(fix, at + FIX_LOST_AFTER_MS + 1))
        assertEquals("Location lost. Last seen at 10:42.", words(6 * 60_000L))
    }

    @Test
    fun aDroppedConnection_isNeverLive_evenWithAFreshPosition() {
        assertEquals(FixState.STALE, fixState(fix, at + 1_000, connected = false))
        assertEquals("Reconnecting. Location hasn't updated since 10:42.", words(1_000, connected = false))
        assertEquals("past a minute it is just old", "Location hasn't updated since 10:42.", words(90_000, connected = false))
        assertEquals(FixState.LOST, fixState(fix, at + FIX_LOST_AFTER_MS + 1, connected = false))
    }

    @Test
    fun aPositionFromTheFuture_isTakenAsNow() {
        // A phone clock a little behind the server's: never "Updated -3 s ago".
        assertEquals("Updated just now", fixWords(fix, at - 3_000, none = "", zone = lagos))
        assertEquals(FixState.LIVE, fixState(fix, at - 3_000))
    }

    @Test
    fun socketPositions_useTheArrivalTime_andLearnHowFarThePhoneClockIsOff() {
        var now = at + 120_000 // this phone's clock is two minutes fast
        val clock = FixClock { now }
        val live = clock.fromSocket(ServerEvent.TripLocation("t1", LatLng(7.8, 6.74), Instant.ofEpochMilli(at)))
        assertEquals("relayed at once, so it is fresh", now, live.atMs)
        // A REST answer from the same server, 30 s older, is read with the same offset.
        now += 5_000
        val saved = clock.fromServer(LiveLocation(7.7, 6.7, Instant.ofEpochMilli(at - 30_000).toString()))!!
        assertEquals(at + 120_000 - 30_000, saved.atMs)
        assertEquals(FixState.LIVE, fixState(saved, now))
    }

    @Test
    fun restPositions_withAnOffset_areRead_andNeverLaterThanNow() {
        val clock = FixClock { at }
        assertEquals(at - 60_000, clock.fromServer(LiveLocation(7.8, 6.74, "2026-12-25T10:41:00+01:00"))!!.atMs)
        assertEquals(at, clock.fromServer(LiveLocation(7.8, 6.74, "2026-12-25T10:50:00+01:00"))!!.atMs)
    }

    @Test
    fun aRestPositionWithoutATime_isNotShown() {
        assertNull(FixClock { at }.fromServer(LiveLocation(7.8, 6.74, "")))
    }
}
