package ng.transporter.onboarding

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.testing.FakeIntroStore
import ng.transporter.testing.InMemorySessionStore
import ng.transporter.testing.testSession
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SplashViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun vm(sessions: InMemorySessionStore, intro: FakeIntroStore) = SplashViewModel(sessions, intro)

    @Test
    fun signedOut_andIntroNotSeen_goesToIntro() = runTest(dispatcher) {
        val vm = vm(InMemorySessionStore(), FakeIntroStore(wasSeen = false))
        advanceUntilIdle()
        assertEquals(Routes.intro(0), vm.destination.first())
    }

    @Test
    fun signedOut_andIntroSeen_goesToLogin() = runTest(dispatcher) {
        val vm = vm(InMemorySessionStore(), FakeIntroStore(wasSeen = true))
        advanceUntilIdle()
        assertEquals(Routes.LOGIN, vm.destination.first())
    }

    @Test
    fun signedInRider_goesToRiderHome() = runTest(dispatcher) {
        val vm = vm(InMemorySessionStore(testSession(role = "rider")), FakeIntroStore())
        advanceUntilIdle()
        assertEquals(Routes.RIDER_HOME, vm.destination.first())
    }

    @Test
    fun signedInDriver_goesToDriverHome() = runTest(dispatcher) {
        val vm = vm(InMemorySessionStore(testSession(role = "driver")), FakeIntroStore())
        advanceUntilIdle()
        assertEquals(Routes.DRIVER_HOME, vm.destination.first())
    }

    @Test
    fun staysOnSplash_forTheMinimumShowTime() = runTest(dispatcher) {
        val vm = vm(InMemorySessionStore(), FakeIntroStore())
        val destination = async { vm.destination.first() }

        advanceTimeBy(SplashViewModel.MIN_SHOW_MS - 1)
        runCurrent()
        assertFalse(destination.isCompleted)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(Routes.intro(0), destination.await())
    }
}
