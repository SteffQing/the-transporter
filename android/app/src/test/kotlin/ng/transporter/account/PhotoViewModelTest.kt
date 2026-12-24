package ng.transporter.account

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.papers.FakePaperFiles
import ng.transporter.papers.PaperImport
import ng.transporter.testing.FakeTransporterApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PhotoViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: FakeTransporterApi
    private lateinit var files: FakePaperFiles

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        api = FakeTransporterApi()
        files = FakePaperFiles(File(System.getProperty("java.io.tmpdir"), "photo-vm").apply { mkdirs() })
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun vm() = PhotoViewModel(api, files)

    private val picked: Uri get() = Uri.parse("content://photos/1")

    @Test
    fun aPickedPhoto_isSent_andTheNewPersonIsReported() = runTest(dispatcher) {
        val vm = vm()
        vm.setPhoto(picked)
        assertTrue(vm.state.value.busy)
        runCurrent()
        assertFalse(vm.state.value.busy)
        assertNull(vm.state.value.error)
        assertEquals("p1", vm.changed.first().photo)
        assertEquals(listOf("face"), files.cleared)
    }

    @Test
    fun closingThePicker_doesNothing() = runTest(dispatcher) {
        val vm = vm()
        vm.setPhoto(null)
        assertFalse(vm.state.value.busy)
    }

    @Test
    fun aFileWeCantUse_isRefusedInOurWords_andNothingIsSent() = runTest(dispatcher) {
        var sent = 0
        api.onMe = { sent++; ng.transporter.testing.testUser() }
        files.next = PaperImport.Refused("That file is over 5 MB. Choose a smaller one.")
        val vm = vm()
        vm.setPhoto(picked)
        runCurrent()
        assertEquals("That file is over 5 MB. Choose a smaller one.", vm.state.value.error)
        assertFalse(vm.state.value.busy)
        assertEquals(0, sent)
    }

    @Test
    fun aFailedUpload_showsTheMessage_andCanBeCleared() = runTest(dispatcher) {
        api.onMe = { throw IOException("offline") }
        val vm = vm()
        vm.setPhoto(picked)
        runCurrent()
        assertEquals("No connection. Check your internet and try again.", vm.state.value.error)
        assertFalse(vm.state.value.busy)
        vm.clearError()
        assertNull(vm.state.value.error)
    }

    @Test
    fun removingThePhoto_reportsAPersonWithoutOne() = runTest(dispatcher) {
        val vm = vm()
        vm.removePhoto()
        runCurrent()
        assertNull(vm.changed.first().photo)
        assertFalse(vm.state.value.busy)
    }

    @Test
    fun whileOneIsUploading_anotherIsIgnored() = runTest(dispatcher) {
        var sent = 0
        api.onMe = { sent++; ng.transporter.testing.testUser() }
        val vm = vm()
        vm.setPhoto(picked)
        vm.setPhoto(picked)
        vm.removePhoto()
        runCurrent()
        assertEquals(1, sent)
    }
}
