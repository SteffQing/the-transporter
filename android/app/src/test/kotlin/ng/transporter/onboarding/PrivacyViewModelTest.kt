package ng.transporter.onboarding

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.testLegalDocument
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class PrivacyViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: FakeTransporterApi

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = FakeTransporterApi()
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun loadsThePrivacyNotice() = runTest(dispatcher) {
        api.onLegalDocument = { testLegalDocument(title = "Privacy notice", text = "Your data, explained.") }
        val vm = PrivacyViewModel(api)
        runCurrent()

        assertEquals("Privacy notice", vm.state.value.document?.title)
        assertEquals("Your data, explained.", vm.state.value.document?.text)
        assertFalse(vm.state.value.loading)
        assertNull(vm.state.value.error)
    }

    @Test
    fun failure_showsMessage_andRetryLoadsIt() = runTest(dispatcher) {
        api.onLegalDocument = { throw IOException("offline") }
        val vm = PrivacyViewModel(api)
        runCurrent()
        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertNull(vm.state.value.document)

        api.onLegalDocument = { testLegalDocument() }
        vm.load()
        runCurrent()

        assertNotNull(vm.state.value.document)
        assertNull(vm.state.value.error)
        assertFalse(vm.state.value.loading)
    }
}
