package ng.transporter.money

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.model.Bank
import ng.transporter.model.BankAccount
import ng.transporter.model.BankAccountResponse
import ng.transporter.model.BanksResponse
import ng.transporter.model.Transfer
import ng.transporter.model.TransfersResponse
import ng.transporter.network.BankAccountBody
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.apiError
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class BankAccountViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: FakeTransporterApi

    private val access = Bank("044", "Access Bank")
    private val zenith = Bank("057", "Zenith Bank")
    private val saved = BankAccount("057", "Zenith Bank", "4321", "TUNDE ADEYEMI")

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = FakeTransporterApi()
        api.onBanks = { BanksResponse(listOf(access, zenith)) }
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun waiting() = TransfersResponse(listOf(Transfer(1, "refund", "b1", null, 250000, "ready", "2026-12-18T10:00:00Z")))

    private fun kotlinx.coroutines.test.TestScope.ready(): BankAccountViewModel {
        val vm = BankAccountViewModel(api)
        runCurrent()
        vm.pickBank(zenith)
        vm.setNumber("0123456789")
        return vm
    }

    @Test
    fun withNoAccount_theFormShowsAndTheBanksAreLoaded() = runTest(dispatcher) {
        val vm = BankAccountViewModel(api)
        assertTrue(vm.state.value.loading)
        runCurrent()
        assertFalse(vm.state.value.loading)
        assertTrue(vm.state.value.showForm)
        assertEquals(listOf(access, zenith), vm.state.value.banks)
    }

    @Test
    fun withASavedAccount_itShowsFirst_notTheForm() = runTest(dispatcher) {
        api.onBankAccount = { BankAccountResponse(saved) }
        val vm = BankAccountViewModel(api)
        runCurrent()
        assertEquals(saved, vm.state.value.saved)
        assertFalse(vm.state.value.showForm)
    }

    @Test
    fun changingTheAccount_showsAnEmptyForm() = runTest(dispatcher) {
        api.onBankAccount = { BankAccountResponse(saved) }
        val vm = BankAccountViewModel(api)
        runCurrent()
        vm.change()
        assertTrue(vm.state.value.showForm)
        assertEquals("", vm.state.value.number)
        assertNull(vm.state.value.bank)
    }

    @Test
    fun aLoadFailure_isShown_andRetryWorks() = runTest(dispatcher) {
        api.onBanks = { throw IOException("offline") }
        val vm = BankAccountViewModel(api)
        runCurrent()
        assertEquals("No connection. Check your internet and try again.", vm.state.value.loadError)
        assertFalse(vm.state.value.showForm)
        api.onBanks = { BanksResponse(listOf(access)) }
        vm.load()
        runCurrent()
        assertNull(vm.state.value.loadError)
        assertTrue(vm.state.value.showForm)
    }

    @Test
    fun theNumber_takesOnlyTenDigits() = runTest(dispatcher) {
        val vm = BankAccountViewModel(api)
        runCurrent()
        vm.setNumber("01 23-45a67 89012")
        assertEquals("0123456789", vm.state.value.number)
    }

    @Test
    fun saving_needsABankAndTenDigits() = runTest(dispatcher) {
        val vm = BankAccountViewModel(api)
        runCurrent()
        assertFalse(vm.state.value.canSave)
        vm.pickBank(zenith)
        assertFalse(vm.state.value.canSave)
        vm.setNumber("012345678")
        assertFalse(vm.state.value.canSave)
        vm.setNumber("0123456789")
        assertTrue(vm.state.value.canSave)
    }

    @Test
    fun savingWithoutEnoughDigits_sendsNothing() = runTest(dispatcher) {
        var calls = 0
        api.onSaveBankAccount = { calls++; BankAccountResponse(saved) }
        val vm = BankAccountViewModel(api)
        runCurrent()
        vm.pickBank(zenith)
        vm.setNumber("0123")
        vm.save()
        runCurrent()
        assertEquals(0, calls)
    }

    @Test
    fun saving_sendsTheBankCodeAndNumber_showsTheSavedAccount_andForgetsTheNumber() = runTest(dispatcher) {
        var sent: BankAccountBody? = null
        api.onSaveBankAccount = { sent = it; BankAccountResponse(saved) }
        val vm = ready()
        vm.save()
        runCurrent()
        assertEquals(BankAccountBody("057", "0123456789"), sent)
        assertEquals(saved, vm.state.value.saved)
        assertEquals("", vm.state.value.number)
        assertFalse(vm.state.value.showForm)
        assertFalse(vm.state.value.saving)
        assertEquals(MSG_SAVED, vm.state.value.confirmation)
    }

    @Test
    fun whenMoneyWasWaiting_theConfirmationSaysItIsOnItsWay() = runTest(dispatcher) {
        api.onTransfers = { waiting() }
        api.onSaveBankAccount = { BankAccountResponse(saved) }
        val vm = ready()
        vm.save()
        runCurrent()
        assertEquals("Saved. You can withdraw your money from Refunds and payouts.", vm.state.value.confirmation)
    }

    @Test
    fun waitingMoney_isLookedUpBeforeSaving() = runTest(dispatcher) {
        val order = mutableListOf<String>()
        api.onTransfers = { order += "transfers"; waiting() }
        api.onSaveBankAccount = { order += "save"; BankAccountResponse(saved) }
        val vm = ready()
        vm.save()
        runCurrent()
        assertEquals(listOf("transfers", "save"), order)
    }

    @Test
    fun ifTransfersCannotBeRead_savingStillWorks_withTheShortLine() = runTest(dispatcher) {
        api.onTransfers = { throw IOException("offline") }
        api.onSaveBankAccount = { BankAccountResponse(saved) }
        val vm = ready()
        vm.save()
        runCurrent()
        assertEquals("Saved.", vm.state.value.confirmation)
        assertEquals(saved, vm.state.value.saved)
    }

    @Test
    fun whileSaving_theButtonCannotBePressedAgain() = runTest(dispatcher) {
        val gate = CompletableDeferred<BankAccountResponse>()
        var calls = 0
        api.onSaveBankAccount = { calls++; gate.await() }
        val vm = ready()
        vm.save()
        vm.save()
        runCurrent()
        assertTrue(vm.state.value.saving)
        assertFalse(vm.state.value.canSave)
        vm.save()
        runCurrent()
        gate.complete(BankAccountResponse(saved))
        runCurrent()
        assertEquals(1, calls)
        assertFalse(vm.state.value.saving)
    }

    @Test
    fun aNameThatDoesNotMatch_showsUnderTheNumber_andKeepsWhatWasTyped() = runTest(dispatcher) {
        api.onSaveBankAccount = { throw apiError(422, "this account is in the name AMAKA OBI. Use an account in your own name.", "name_mismatch") }
        val vm = ready()
        vm.save()
        runCurrent()
        assertEquals("this account is in the name AMAKA OBI. Use an account in your own name.", vm.state.value.numberError)
        assertNull(vm.state.value.error)
        assertEquals("0123456789", vm.state.value.number)
        assertEquals(zenith, vm.state.value.bank)
        assertTrue(vm.state.value.showForm)
        assertTrue(vm.state.value.canSave)
    }

    @Test
    fun aNumberTheBankDoesNotKnow_showsUnderTheNumber() = runTest(dispatcher) {
        api.onSaveBankAccount = { throw apiError(400, "that account number wasn't found at Zenith Bank", "bad_request") }
        val vm = ready()
        vm.save()
        runCurrent()
        assertEquals("that account number wasn't found at Zenith Bank", vm.state.value.numberError)
        assertNull(vm.state.value.error)
    }

    @Test
    fun otherRefusals_showAsAGeneralError() = runTest(dispatcher) {
        api.onSaveBankAccount = { throw apiError(400, "add your full name first", "bad_request") }
        val vm = ready()
        vm.save()
        runCurrent()
        assertEquals("add your full name first", vm.state.value.error)
        assertNull(vm.state.value.numberError)
    }

    @Test
    fun offline_isAGeneralError_andTheFormStays() = runTest(dispatcher) {
        api.onSaveBankAccount = { throw IOException("offline") }
        val vm = ready()
        vm.save()
        runCurrent()
        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertEquals("0123456789", vm.state.value.number)
        assertTrue(vm.state.value.canSave)
    }

    @Test
    fun typingAgain_clearsTheMessages() = runTest(dispatcher) {
        api.onSaveBankAccount = { throw apiError(422, "this account is in the name X. Use an account in your own name.", "name_mismatch") }
        val vm = ready()
        vm.save()
        runCurrent()
        vm.setNumber("0123456780")
        assertNull(vm.state.value.numberError)
    }

    @Test
    fun replacingAnAccount_putsTheNewOneIn() = runTest(dispatcher) {
        api.onBankAccount = { BankAccountResponse(saved) }
        val other = BankAccount("044", "Access Bank", "1111", "TUNDE ADEYEMI")
        api.onSaveBankAccount = { BankAccountResponse(other) }
        val vm = BankAccountViewModel(api)
        runCurrent()
        vm.change()
        vm.pickBank(access)
        vm.setNumber("0123451111")
        vm.save()
        runCurrent()
        assertEquals(other, vm.state.value.saved)
        assertFalse(vm.state.value.showForm)
    }
}
