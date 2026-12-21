package ng.transporter.papers

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.testing.FakeTransporterApi
import ng.transporter.testing.testCheck
import okhttp3.MultipartBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class NinViewModelTest {
    @get:Rule val tmp = TemporaryFolder()
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: FakeTransporterApi
    private lateinit var files: FakePaperFiles
    private lateinit var handle: SavedStateHandle

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = FakeTransporterApi()
        files = FakePaperFiles(tmp.newFolder())
        handle = SavedStateHandle()
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val photo = Uri.parse("content://test/photo")

    @Test
    fun needsAllThree_andSendsThemUnderTheServersNames() = runTest(dispatcher) {
        var sent = emptyList<MultipartBody.Part>()
        api.onSubmitNin = { sent = it; testCheck(kind = "nin", status = "submitted") }
        val vm = NinViewModel(api, files, handle)
        runCurrent()
        vm.setField(NIN_FIELD, "123 4567 8901 99")
        assertEquals("12345678901", vm.state.value.field(NIN_FIELD))
        assertFalse(vm.canSend(vm.state.value))
        for (slot in listOf(PaperSlot.NinSlip, PaperSlot.Selfie)) {
            vm.beginPick(slot)
            vm.onPicked(photo)
            runCurrent()
        }
        assertTrue(vm.canSend(vm.state.value))
        vm.send()
        runCurrent()
        val names = sent.map { Regex("name=\"([^\"]+)\"").find(it.headers?.get("Content-Disposition").orEmpty())?.groupValues?.get(1) }
        assertEquals(listOf("nin", "nin_slip", "selfie"), names)
        assertEquals(PapersPhase.Checking, vm.state.value.phase)
        assertEquals("the number is not kept on the phone", "", vm.state.value.field(NIN_FIELD))
    }
}
