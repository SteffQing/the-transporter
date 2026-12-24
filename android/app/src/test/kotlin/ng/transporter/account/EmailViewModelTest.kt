package ng.transporter.account

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.model.User
import ng.transporter.network.EmailChanged
import ng.transporter.network.VerifyBody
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
class EmailViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: FakeTransporterApi
    private val requested = mutableListOf<String>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = FakeTransporterApi()
        api.onMe = { User("u1", "ada@example.com", null, "Ada Obi", "rider") }
        api.onRequestEmailChange = { requested += it.email }
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun vm() = EmailViewModel(api)

    /** On the code step, ready to type the code. */
    private fun kotlinx.coroutines.test.TestScope.onCodeStep(vm: EmailViewModel) {
        vm.onEmail("new@example.com")
        vm.sendCode()
        runCurrent()
    }

    @Test
    fun theCurrentEmail_isShownFirst() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        assertEquals("ada@example.com", vm.state.value.current)
        assertEquals(EmailStep.ENTER, vm.state.value.step)
    }

    @Test
    fun anAddressThatIsNotAnEmail_cantBeSent() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        vm.onEmail("ada@")
        assertFalse(vm.state.value.canSend)
        vm.sendCode()
        runCurrent()
        assertTrue(requested.isEmpty())
    }

    @Test
    fun theSameEmail_isRefusedWithoutAskingTheServer() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        vm.onEmail(" ADA@example.com ")
        vm.sendCode()
        runCurrent()
        assertEquals("That is the email you already use.", vm.state.value.problem)
        assertTrue(requested.isEmpty())
        assertEquals(EmailStep.ENTER, vm.state.value.step)
        vm.onEmail("ada2@example.com")
        assertNull(vm.state.value.problem)
    }

    @Test
    fun sendingTheCode_movesToTheCodeStep_andStartsTheWait() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        vm.onEmail(" new@example.com ")
        vm.sendCode()
        assertTrue(vm.state.value.sending)
        runCurrent()
        val s = vm.state.value
        assertEquals(listOf("new@example.com"), requested)
        assertEquals(EmailStep.CODE, s.step)
        assertEquals("new@example.com", s.sentTo)
        assertEquals(EmailState.RESEND_SECONDS, s.secondsLeft)
        assertFalse(s.sending)
        assertFalse(s.canResend)
    }

    @Test
    fun anEmailAlreadyTaken_isShownUnderTheField_andStaysOnTheFirstStep() = runTest(dispatcher) {
        api.onRequestEmailChange = { throw apiError(409, "That email is already used by another account.") }
        val vm = vm()
        runCurrent()
        vm.onEmail("taken@example.com")
        vm.sendCode()
        runCurrent()
        assertEquals("That email is already used by another account.", vm.state.value.problem)
        assertEquals(EmailStep.ENTER, vm.state.value.step)
        assertFalse(vm.state.value.sending)
    }

    @Test
    fun noConnection_whileSending_isSaidPlainly() = runTest(dispatcher) {
        api.onRequestEmailChange = { throw IOException("offline") }
        val vm = vm()
        runCurrent()
        vm.onEmail("new@example.com")
        vm.sendCode()
        runCurrent()
        assertEquals("No connection. Check your internet and try again.", vm.state.value.problem)
    }

    @Test
    fun theCode_keepsOnlySixDigits_andConfirmNeedsAllSix() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        onCodeStep(vm)
        vm.onCode("12 34-56789")
        assertEquals("123456", vm.state.value.code)
        vm.onCode("123")
        assertFalse(vm.state.value.canConfirm)
        var confirmed = 0
        api.onConfirmEmailChange = { confirmed++; EmailChanged(it.email) }
        vm.confirm()
        runCurrent()
        assertEquals(0, confirmed)
    }

    @Test
    fun aRightCode_changesTheEmail() = runTest(dispatcher) {
        var body: VerifyBody? = null
        api.onConfirmEmailChange = { body = it; EmailChanged(it.email) }
        val vm = vm()
        runCurrent()
        onCodeStep(vm)
        vm.onCode("482913")
        vm.confirm()
        assertTrue(vm.state.value.confirming)
        runCurrent()
        assertEquals(VerifyBody("new@example.com", "482913"), body)
        val s = vm.state.value
        assertEquals("new@example.com", s.changedTo)
        assertEquals("new@example.com", s.current)
        assertFalse(s.confirming)
        assertNull(s.error)
    }

    @Test
    fun aWrongCode_isSaidSo_andTheyCanTryAgain() = runTest(dispatcher) {
        api.onConfirmEmailChange = { throw apiError(400, "wrong or expired code") }
        val vm = vm()
        runCurrent()
        onCodeStep(vm)
        vm.onCode("000000")
        vm.confirm()
        runCurrent()
        val s = vm.state.value
        assertEquals("That code didn't work. Check it, or send a new one.", s.error)
        assertTrue(s.wrongCode)
        assertEquals("", s.code)
        assertNull(s.changedTo)
        assertEquals(EmailStep.CODE, s.step)
        vm.onCode("1")
        assertFalse(vm.state.value.wrongCode)
        assertNull(vm.state.value.error)
    }

    @Test
    fun noConnection_whileConfirming_keepsTheCode() = runTest(dispatcher) {
        api.onConfirmEmailChange = { throw IOException("offline") }
        val vm = vm()
        runCurrent()
        onCodeStep(vm)
        vm.onCode("482913")
        vm.confirm()
        runCurrent()
        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertEquals("482913", vm.state.value.code)
        assertFalse(vm.state.value.wrongCode)
    }

    @Test
    fun sendingAgain_waitsForTheCountdown_thenAsksAtTheSameAddress() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        onCodeStep(vm)
        vm.resend()
        runCurrent()
        assertEquals(1, requested.size) // too soon
        advanceTimeBy(30_000)
        runCurrent()
        assertEquals(EmailState.RESEND_SECONDS - 30, vm.state.value.secondsLeft)
        advanceTimeBy(30_000)
        runCurrent()
        assertEquals(0, vm.state.value.secondsLeft)
        assertTrue(vm.state.value.canResend)
        vm.onCode("123")
        vm.resend()
        runCurrent()
        assertEquals(listOf("new@example.com", "new@example.com"), requested)
        assertEquals("", vm.state.value.code)
        assertEquals(EmailState.RESEND_SECONDS, vm.state.value.secondsLeft)
    }

    @Test
    fun aDifferentEmail_goesBackToTheFirstStep_cleanly() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        onCodeStep(vm)
        vm.onCode("123456")
        vm.useDifferentEmail()
        val s = vm.state.value
        assertEquals(EmailStep.ENTER, s.step)
        assertEquals("", s.newEmail)
        assertEquals("", s.code)
        assertNull(s.error)
        assertEquals("ada@example.com", s.current)
    }

}
