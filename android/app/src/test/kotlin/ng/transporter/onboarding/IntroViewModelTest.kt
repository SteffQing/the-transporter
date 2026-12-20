package ng.transporter.onboarding

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ng.transporter.testing.FakeIntroStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class IntroViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var intro: FakeIntroStore
    private lateinit var draft: OnboardingDraft

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        intro = FakeIntroStore()
        draft = OnboardingDraft()
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun vm(page: Int? = null) =
        IntroViewModel(SavedStateHandle(page?.let { mapOf("page" to it) } ?: emptyMap()), intro, draft)

    @Test
    fun startsOnShareSlide_andContinueMovesOn() {
        val vm = vm()
        assertEquals(0, vm.state.value.page)
        assertEquals("Continue", vm.state.value.primaryLabel)

        vm.next()
        assertEquals(1, vm.state.value.page)
    }

    @Test
    fun roleSlide_requiresAChoiceBeforeContinue() {
        val vm = vm(page = 1)
        assertFalse(vm.state.value.canContinue)

        vm.next()
        assertEquals(1, vm.state.value.page)

        vm.selectRole("driver")
        assertTrue(vm.state.value.canContinue)
        assertEquals("driver", vm.state.value.role)

        vm.next()
        assertEquals(2, vm.state.value.page)
        assertEquals("Get started", vm.state.value.primaryLabel)
    }

    @Test
    fun onPageChanged_updatesPage_andClamps() {
        val vm = vm()
        vm.onPageChanged(2)
        assertEquals(2, vm.state.value.page)
        assertEquals("Get started", vm.state.value.primaryLabel)
        vm.onPageChanged(99)
        assertEquals(2, vm.state.value.page)
        vm.onPageChanged(-4)
        assertEquals(0, vm.state.value.page)
    }

    @Test
    fun skip_marksIntroSeen_defaultsToRider_andSignsUp() = runTest(dispatcher) {
        val vm = vm()
        vm.skip()
        advanceUntilIdle()

        assertTrue(intro.wasSeen)
        assertEquals("rider", draft.role)
        vm.signup.first()
    }

    @Test
    fun skip_keepsAChosenRole() = runTest(dispatcher) {
        val vm = vm(page = 1)
        vm.selectRole("driver")
        vm.skip()
        advanceUntilIdle()

        assertEquals("driver", draft.role)
        vm.signup.first()
    }

    @Test
    fun trustSlide_getStarted_marksIntroSeen_storesRole_andSignsUp() = runTest(dispatcher) {
        val vm = vm(page = 1)
        vm.selectRole("driver")
        vm.next()
        vm.next()
        advanceUntilIdle()

        assertTrue(intro.wasSeen)
        assertEquals("driver", draft.role)
        vm.signup.first()
    }

    @Test
    fun riderPath_setsRiderRole() = runTest(dispatcher) {
        val vm = vm(page = 1)
        vm.selectRole("rider")
        vm.next()
        vm.next()
        advanceUntilIdle()

        assertEquals("rider", draft.role)
        vm.signup.first()
    }

    @Test
    fun unknownRole_isIgnored() {
        val vm = vm(page = 1)
        vm.selectRole("admin")
        assertNull(vm.state.value.role)
    }

    @Test
    fun back_goesToPreviousSlide_andStopsAtZero() {
        val vm = vm(page = 2)
        vm.back()
        assertEquals(1, vm.state.value.page)
        vm.back()
        assertEquals(0, vm.state.value.page)
        vm.back()
        assertEquals(0, vm.state.value.page)
    }

    @Test
    fun startPage_isClamped() {
        assertEquals(2, vm(page = 99).state.value.page)
        assertEquals(0, vm(page = -3).state.value.page)
    }
}
