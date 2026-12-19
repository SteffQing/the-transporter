package ng.transporter.rider

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.model.Quote
import ng.transporter.model.TripStatus
import ng.transporter.model.Wallet
import ng.transporter.network.PointsResponse
import ng.transporter.network.RequestTripBody
import ng.transporter.network.TripsResponse
import ng.transporter.network.UpdateMeBody
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.testPoint
import ng.transporter.testing.testTrip
import ng.transporter.testing.testUser
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: FakeTransporterApi

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = FakeTransporterApi()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val ganaja = testPoint(1, "Ganaja")
    private val felele = testPoint(2, "Felele")

    @Test
    fun refresh_loadsPointsNameAndWalletBalance() = runTest(dispatcher) {
        api.onPickupPoints = { PointsResponse(listOf(ganaja, felele)) }
        api.onMe = { testUser(fullName = "Ada Obi") }
        api.onWallet = { Wallet(12500) }

        val vm = HomeViewModel(api)
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(listOf(ganaja, felele), s.points)
        assertEquals("Ada Obi", s.fullName)
        assertEquals(12500L, s.balanceKobo)
        assertNull(s.error)
        assertFalse(s.loading)
    }

    @Test
    fun refresh_resumesOpenTrip() = runTest(dispatcher) {
        api.onTrips = { TripsResponse(listOf(testTrip(id = "open-trip", status = TripStatus.MATCHED))) }

        val vm = HomeViewModel(api)
        advanceUntilIdle()

        assertEquals("open-trip", vm.openTrip.first())
    }

    @Test
    fun refresh_failure_showsMessage() = runTest(dispatcher) {
        api.onPickupPoints = { throw IOException("offline") }

        val vm = HomeViewModel(api)
        advanceUntilIdle()

        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertTrue(vm.state.value.points.isEmpty())
    }

    @Test
    fun choosingPickupAndDropoff_requestsQuote() = runTest(dispatcher) {
        api.onPickupPoints = { PointsResponse(listOf(ganaja, felele)) }
        val vm = HomeViewModel(api)
        advanceUntilIdle()
        var quoteArgs: Triple<Long, Long, Int>? = null
        api.onQuote = { from, to, seats ->
            quoteArgs = Triple(from, to, seats)
            Quote(fareKobo = 85000, distanceM = 12000, durationS = 900, seats = seats, estimated = false)
        }

        vm.selectPickup(ganaja)
        advanceUntilIdle()
        assertNull(quoteArgs)

        vm.selectDropoff(felele)
        advanceUntilIdle()

        assertEquals(Triple(1L, 2L, 1), quoteArgs)
        assertEquals(85000L, vm.state.value.quote?.fareKobo)
        assertNull(vm.state.value.error)
    }

    @Test
    fun choosingSamePointAsPickupAndDropoff_showsErrorAndClearsQuote() = runTest(dispatcher) {
        api.onPickupPoints = { PointsResponse(listOf(ganaja, felele)) }
        val vm = HomeViewModel(api)
        advanceUntilIdle()
        vm.selectPickup(ganaja)
        vm.selectDropoff(felele)
        advanceUntilIdle()
        assertNotNull(vm.state.value.quote)

        vm.selectPickup(felele)
        advanceUntilIdle()

        assertNull(vm.state.value.quote)
        assertEquals("Pickup and drop-off must differ", vm.state.value.error)
    }

    @Test
    fun setSeats_clampsToOneThroughFour() = runTest(dispatcher) {
        val vm = HomeViewModel(api)
        advanceUntilIdle()

        vm.setSeats(9)
        assertEquals(4, vm.state.value.seats)

        vm.setSeats(0)
        assertEquals(1, vm.state.value.seats)
    }

    @Test
    fun setSeats_requotes_whenStopsAreChosen() = runTest(dispatcher) {
        api.onPickupPoints = { PointsResponse(listOf(ganaja, felele)) }
        val vm = HomeViewModel(api)
        advanceUntilIdle()
        var seatsAsked = 0
        api.onQuote = { _, _, seats -> seatsAsked = seats; Quote(85000, 12000, 900, seats, false) }
        vm.selectPickup(ganaja)
        vm.selectDropoff(felele)
        advanceUntilIdle()

        vm.setSeats(3)
        advanceUntilIdle()

        assertEquals(3, seatsAsked)
        assertEquals(3, vm.state.value.quote?.seats)
    }

    @Test
    fun setPayWithWallet_togglesPaymentMethod() = runTest(dispatcher) {
        val vm = HomeViewModel(api)
        advanceUntilIdle()
        assertTrue(vm.state.value.payWithWallet)

        vm.setPayWithWallet(false)

        assertFalse(vm.state.value.payWithWallet)
    }

    @Test
    fun onName_updatesFullName() = runTest(dispatcher) {
        val vm = HomeViewModel(api)
        advanceUntilIdle()

        vm.onName("Ada Obi")

        assertEquals("Ada Obi", vm.state.value.fullName)
    }

    @Test
    fun requestTrip_sendsWalletRequest_andOpensTheTrip() = runTest(dispatcher) {
        api.onPickupPoints = { PointsResponse(listOf(ganaja, felele)) }
        val vm = HomeViewModel(api)
        advanceUntilIdle()
        vm.selectPickup(ganaja)
        vm.selectDropoff(felele)
        advanceUntilIdle()
        var sent: RequestTripBody? = null
        api.onRequestTrip = { sent = it; testTrip(id = "new-trip") }

        vm.requestTrip()
        advanceUntilIdle()

        assertEquals(RequestTripBody(pickupPointId = 1, dropoffPointId = 2, seats = 1, paymentMethod = "wallet"), sent)
        assertEquals("new-trip", vm.openTrip.first())
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun requestTrip_withCashSelected_sendsCashPaymentMethod() = runTest(dispatcher) {
        api.onPickupPoints = { PointsResponse(listOf(ganaja, felele)) }
        val vm = HomeViewModel(api)
        advanceUntilIdle()
        vm.selectPickup(ganaja)
        vm.selectDropoff(felele)
        advanceUntilIdle()
        vm.setPayWithWallet(false)
        var sent: RequestTripBody? = null
        api.onRequestTrip = { sent = it; testTrip(id = "cash-trip") }

        vm.requestTrip()
        advanceUntilIdle()

        assertEquals("cash", sent?.paymentMethod)
        assertEquals("cash-trip", vm.openTrip.first())
    }

    @Test
    fun requestTrip_failure_showsMessage() = runTest(dispatcher) {
        api.onPickupPoints = { PointsResponse(listOf(ganaja, felele)) }
        val vm = HomeViewModel(api)
        advanceUntilIdle()
        vm.selectPickup(ganaja)
        vm.selectDropoff(felele)
        advanceUntilIdle()
        api.onRequestTrip = { throw IOException("offline") }

        vm.requestTrip()
        advanceUntilIdle()

        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun showTopUp_withAName_savesTheNameAndLoadsTheAccount() = runTest(dispatcher) {
        api.onMe = { testUser(fullName = "Ada Obi") }
        val vm = HomeViewModel(api)
        advanceUntilIdle()
        var updatedName: UpdateMeBody? = null
        api.onUpdateMe = { updatedName = it; testUser() }

        vm.showTopUp()
        advanceUntilIdle()

        assertEquals(UpdateMeBody(fullName = "Ada Obi"), updatedName)
        assertEquals("0123456789", vm.state.value.topUpAccount?.accountNumber)
    }

    @Test
    fun showTopUp_withBlankName_skipsProfileUpdate_andStillLoadsTheAccount() = runTest(dispatcher) {
        api.onMe = { testUser(fullName = "") }
        val vm = HomeViewModel(api)
        advanceUntilIdle()
        var updated = false
        api.onUpdateMe = { updated = true; testUser() }

        vm.showTopUp()
        advanceUntilIdle()

        assertFalse(updated)
        assertNotNull(vm.state.value.topUpAccount)
        assertEquals("Kuda MFB", vm.state.value.topUpAccount?.bankName)
    }
}
