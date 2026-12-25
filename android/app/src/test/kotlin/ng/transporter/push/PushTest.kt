package ng.transporter.push

import kotlinx.coroutines.test.runTest
import ng.transporter.onboarding.Routes
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class PushTest {
    private val api = FakeTransporterApi()

    private class Tokens(var token: String?, var broken: Boolean = false) : PushTokens {
        var discarded = false
        override suspend fun current() = if (broken) throw IOException("no Play services") else token
        override suspend fun discard() { discarded = true }
    }

    @Test
    fun signedIn_thePhoneIsRegistered_andForgottenBeforeSigningOut() = runTest {
        val tokens = Tokens("phone-1")
        val push = ServerPushRegistrar(api, InMemorySessionStore(testSession()), tokens)
        push.register()
        assertEquals(listOf("phone-1"), api.devices)
        push.forget()
        assertTrue(api.devices.isEmpty())
        assertTrue(tokens.discarded)
    }

    @Test
    fun signedOut_orWithoutFirebase_nothingIsSent() = runTest {
        ServerPushRegistrar(api, InMemorySessionStore(null), Tokens("phone-1")).register()
        ServerPushRegistrar(api, InMemorySessionStore(testSession()), Tokens(null)).register()
        assertTrue(api.devices.isEmpty())
    }

    @Test
    fun aBrokenPhone_neverStopsAnyone() = runTest {
        val tokens = Tokens("x", broken = true)
        val push = ServerPushRegistrar(api, InMemorySessionStore(testSession()), tokens)
        push.register()
        push.forget()
        assertTrue("the token is thrown away all the same", tokens.discarded)
    }

    @Test
    fun aTap_opensTheScreenItIsAbout() {
        assertEquals(Routes.driverRequests("t1"), routeFor("booking.requested", "b1", "t1"))
        assertEquals(Routes.booking("b1"), routeFor("booking.approved", "b1", null))
        assertEquals(Routes.MONEY_HISTORY, routeFor("withdrawal.sent_back", null, null))
        assertEquals(Routes.DRIVER_IDENTITY, routeFor("check.nin_rejected", null, null))
        assertEquals(Routes.DRIVER_LICENCE, routeFor("check.licence_rejected", null, null))
        assertEquals(Routes.DRIVER_VEHICLE_PAPERS, routeFor("check.vehicle_rejected", null, null))
        assertNull("approved to drive opens Home, where publishing starts", routeFor("driver.approved", null, null))
        assertNull(routeFor("booking.confirmed", "b1", "t1"))
        assertNull(routeFor("booking.approved", " ", null))
        assertNull(routeFor(null, null, null))
    }
}
