package ng.transporter.rider

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.model.BookingsResponse
import ng.transporter.model.DriverPublishedTrip
import ng.transporter.model.DriverTripsResponse
import ng.transporter.model.PassengerBooking
import ng.transporter.model.User
import ng.transporter.testing.FakeRealtime
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.MemoryResponseCache
import ng.transporter.testing.testSession
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.IOException

/** After a dropped connection the dashboard asks again for what events would have told it. */
@OptIn(ExperimentalCoroutinesApi::class)
class DashboardReconnectTest {
    private val dispatcher = StandardTestDispatcher()
    private val api = FakeTransporterApi()
    private val sessions = InMemorySessionStore(testSession())
    private val realtime = FakeRealtime(sessions)
    private val cache = MemoryResponseCache()
    private var bookingCalls = 0
    private var tripCalls = 0
    private var bookings = listOf(PassengerBooking(id = "b1", status = "confirmed", tripStatus = "published"))
    private var trips = listOf(DriverPublishedTrip(id = "t1", status = "published", departureAt = "2026-12-26T07:00:00+01:00"))

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api.onBookings = { bookingCalls++; BookingsResponse(bookings) }
        api.onDriverTrips = { tripCalls++; DriverTripsResponse(trips) }
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun asDriver() {
        api.onMe = { User("u1", "d@example.com", null, "Dele Driver", "driver") }
    }

    private fun drop() {
        realtime.setConnected(false)
        realtime.setConnected(true)
    }

    @Test
    fun comingBack_asksForBookingsAndTheDriversTrips_once() = runTest(dispatcher) {
        asDriver()
        val vm = DashboardViewModel(api, sessions, realtime, cache)
        runCurrent()
        val before = bookingCalls to tripCalls
        bookings = listOf(PassengerBooking(id = "b1", status = "cancelled", tripStatus = "published"))
        trips = trips.map { it.copy(status = "in_progress") }
        drop()
        runCurrent()
        assertEquals(before.first + 1, bookingCalls)
        assertEquals(before.second + 1, tripCalls)
        assertEquals("cancelled", vm.state.value.bookings.single().status)
        assertEquals("in_progress", vm.state.value.driverTrips.single().status)
    }

    @Test
    fun aRidersDashboard_doesNotAskForDriverTrips() = runTest(dispatcher) {
        DashboardViewModel(api, sessions, realtime, cache)
        runCurrent()
        drop()
        runCurrent()
        assertEquals(0, tripCalls)
        assertEquals(2, bookingCalls)
    }

    @Test
    fun theNewAnswers_areSavedForNextTime() = runTest(dispatcher) {
        DashboardViewModel(api, sessions, realtime, cache)
        runCurrent()
        bookings = listOf(PassengerBooking(id = "b2", status = "pending", tripStatus = "published"))
        drop()
        runCurrent()
        assertEquals(listOf("b2"), cache.get(Saved.BOOKINGS, BookingsResponse.serializer())?.bookings?.map { it.id })
    }

    @Test
    fun aFailedLookAfterComingBack_keepsWhatIsOnScreen_withoutAnError() = runTest(dispatcher) {
        val vm = DashboardViewModel(api, sessions, realtime, cache)
        runCurrent()
        api.onBookings = { throw IOException("offline again") }
        drop()
        runCurrent()
        assertEquals(listOf("b1"), vm.state.value.bookings.map { it.id })
        assertNull(vm.state.value.error)
    }

    @Test
    fun savedAnswersOnScreen_areRefreshedBehind_notReplacedByASkeleton() = runTest(dispatcher) {
        cache.put(Saved.ME, User.serializer(), User("u1", "ada@example.com", null, "Ada", "rider"))
        cache.put(Saved.BOOKINGS, BookingsResponse.serializer(), BookingsResponse(listOf(PassengerBooking(id = "old"))))
        api.onMe = { throw IOException("offline") } // opened offline: only the saved answers show
        val vm = DashboardViewModel(api, sessions, realtime, cache)
        runCurrent()
        assertEquals(listOf("old"), vm.state.value.bookings.map { it.id })
        drop()
        runCurrent()
        assertFalse(vm.state.value.loading)
        assertEquals(listOf("b1"), vm.state.value.bookings.map { it.id })
    }

    @Test
    fun openedOfflineWithNothingSaved_loadsEverythingOnceConnected() = runTest(dispatcher) {
        api.onMe = { throw IOException("offline") }
        val vm = DashboardViewModel(api, sessions, realtime, cache)
        runCurrent()
        assertEquals("", vm.state.value.role)
        api.onMe = { User("u1", "ada@example.com", null, "Ada", "rider") }
        drop()
        runCurrent()
        assertEquals("rider", vm.state.value.role)
        assertEquals(listOf("b1"), vm.state.value.bookings.map { it.id })
        assertNull(vm.state.value.error)
    }
}
