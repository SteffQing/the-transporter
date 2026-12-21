package ng.transporter.money

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.model.BankAccount
import ng.transporter.model.BankAccountResponse
import ng.transporter.model.Transfer
import ng.transporter.model.TransfersResponse
import ng.transporter.testing.FakeTransporterApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class MoneyHistoryViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: FakeTransporterApi

    private fun transfer(id: Long, status: String, kobo: Long, kind: String = "refund") =
        Transfer(id, kind, if (kind == "refund") "b$id" else null, if (kind == "payout") "t$id" else null, kobo, status, "2026-12-18T10:00:00Z")

    private val account = BankAccount("057", "Zenith Bank", "4321", "TUNDE ADEYEMI")

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = FakeTransporterApi()
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun startsLoading_thenShowsTheTransfers() = runTest(dispatcher) {
        api.onTransfers = { TransfersResponse(listOf(transfer(2, "sent", 500000), transfer(1, "queued", 100000, "payout"))) }
        val vm = MoneyHistoryViewModel(api)
        assertTrue(vm.state.value.loading)
        runCurrent()
        assertFalse(vm.state.value.loading)
        assertEquals(listOf(2L, 1L), vm.state.value.transfers.map { it.id })
    }

    @Test
    fun nothingYet_isAnEmptyList() = runTest(dispatcher) {
        val vm = MoneyHistoryViewModel(api)
        runCurrent()
        assertTrue(vm.state.value.transfers.isEmpty())
        assertNull(vm.state.value.error)
        assertFalse(vm.state.value.needsBank)
    }

    @Test
    fun waitingMoney_withNoBank_asksForBankDetails_withTheSum() = runTest(dispatcher) {
        api.onTransfers = {
            TransfersResponse(listOf(transfer(1, "needs_account", 150000), transfer(2, "needs_account", 100000, "payout"), transfer(3, "sent", 900000)))
        }
        val vm = MoneyHistoryViewModel(api)
        runCurrent()
        assertEquals(250000L, vm.state.value.waitingKobo)
        assertTrue(vm.state.value.needsBank)
    }

    @Test
    fun waitingMoney_withABank_asksForNothing() = runTest(dispatcher) {
        api.onTransfers = { TransfersResponse(listOf(transfer(1, "needs_account", 150000))) }
        api.onBankAccount = { BankAccountResponse(account) }
        val vm = MoneyHistoryViewModel(api)
        runCurrent()
        assertTrue(vm.state.value.hasBankAccount)
        assertFalse(vm.state.value.needsBank)
    }

    @Test
    fun noWaitingMoney_asksForNothing() = runTest(dispatcher) {
        api.onTransfers = { TransfersResponse(listOf(transfer(1, "queued", 150000), transfer(2, "sent", 20000))) }
        val vm = MoneyHistoryViewModel(api)
        runCurrent()
        assertEquals(0L, vm.state.value.waitingKobo)
        assertFalse(vm.state.value.needsBank)
    }

    @Test
    fun aFailure_isShown_andTryAgainLoads() = runTest(dispatcher) {
        api.onTransfers = { throw IOException("offline") }
        val vm = MoneyHistoryViewModel(api)
        runCurrent()
        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertFalse(vm.state.value.loading)
        api.onTransfers = { TransfersResponse(listOf(transfer(1, "sent", 1000))) }
        vm.load()
        runCurrent()
        assertNull(vm.state.value.error)
        assertEquals(1, vm.state.value.transfers.size)
    }

    @Test
    fun reloading_afterAddingABank_removesTheCard_withoutBlankingTheList() = runTest(dispatcher) {
        api.onTransfers = { TransfersResponse(listOf(transfer(1, "needs_account", 150000))) }
        val vm = MoneyHistoryViewModel(api)
        runCurrent()
        assertTrue(vm.state.value.needsBank)

        val gate = CompletableDeferred<TransfersResponse>()
        api.onTransfers = { gate.await() }
        api.onBankAccount = { BankAccountResponse(account) }
        vm.load()
        runCurrent()
        assertFalse("the list stays while it reloads", vm.state.value.loading)
        assertEquals(1, vm.state.value.transfers.size)
        gate.complete(TransfersResponse(listOf(transfer(1, "queued", 150000))))
        runCurrent()
        assertFalse(vm.state.value.needsBank)
        assertEquals("queued", vm.state.value.transfers.single().status)
    }

    @Test
    fun aFailedReload_keepsTheListThatWasShown() = runTest(dispatcher) {
        api.onTransfers = { TransfersResponse(listOf(transfer(1, "sent", 1000))) }
        val vm = MoneyHistoryViewModel(api)
        runCurrent()
        api.onTransfers = { throw IOException("offline") }
        vm.load()
        runCurrent()
        assertEquals(1, vm.state.value.transfers.size)
    }

    @Test
    fun loadingTwiceAtOnce_asksOnce() = runTest(dispatcher) {
        var calls = 0
        api.onTransfers = { calls++; TransfersResponse() }
        val vm = MoneyHistoryViewModel(api)
        vm.load()
        vm.load()
        runCurrent()
        assertEquals(1, calls)
    }

    @Test
    fun tappingWithdrawTwice_asksOnce_andAFailureReadsTheListAgain() = runTest(dispatcher) {
        var status = "ready"
        api.onTransfers = { TransfersResponse(listOf(transfer(1, status, 150000))) }
        api.onBankAccount = { BankAccountResponse(account) }
        var asked = 0
        // The server got it, but the answer never came back.
        api.onWithdraw = { asked++; status = "queued"; throw IOException("offline") }
        val vm = MoneyHistoryViewModel(api)
        runCurrent()
        assertTrue(vm.state.value.canWithdraw)
        vm.withdraw()
        vm.withdraw()
        runCurrent()
        assertEquals(1, asked)
        assertEquals("No connection. Check your internet and try again.", vm.state.value.withdrawError)
        assertFalse("the money already left, so it isn't offered again", vm.state.value.canWithdraw)
    }
}
