package ng.transporter.onboarding

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject

data class IntroState(val page: Int = SHARE_PAGE, val role: String? = null) {
    val isLastPage: Boolean get() = page == ROLE_PAGE
    /** The last page needs a pick before Get started works. */
    val canContinue: Boolean get() = page != ROLE_PAGE || role != null
    val primaryLabel: String get() = if (isLastPage) "Get started" else "Continue"

    companion object {
        const val SHARE_PAGE = 0
        const val TRUST_PAGE = 1
        const val ROLE_PAGE = 2
        const val PAGE_COUNT = 3
    }
}

@HiltViewModel
class IntroViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val introStore: IntroStore,
    private val draft: OnboardingDraft,
) : ViewModel() {
    private val _state = MutableStateFlow(
        IntroState(page = (savedState.get<Int>("page") ?: IntroState.SHARE_PAGE).coerceIn(0, IntroState.ROLE_PAGE)),
    )
    val state: StateFlow<IntroState> = _state

    private val _signup = Channel<Unit>(Channel.BUFFERED)
    val signup = _signup.receiveAsFlow()

    fun selectRole(role: String) {
        if (role == OnboardingValidation.ROLE_RIDER || role == OnboardingValidation.ROLE_DRIVER) {
            _state.update { it.copy(role = role) }
        }
    }

    /** Called when the pager settles on a page after the user swipes. */
    fun onPageChanged(page: Int) {
        _state.update { it.copy(page = page.coerceIn(IntroState.SHARE_PAGE, IntroState.ROLE_PAGE)) }
    }

    fun next() {
        val s = _state.value
        if (!s.canContinue) return
        if (s.isLastPage) {
            finish(s.role)
        } else {
            _state.update { it.copy(page = it.page + 1) }
        }
    }

    /** Skip goes to the one question we need answered. */
    fun skip() {
        _state.update { it.copy(page = IntroState.ROLE_PAGE) }
    }

    /** They have an account, so the intro has done its job. */
    fun signIn() = introStore.markSeen()

    private fun finish(role: String?) {
        introStore.markSeen()
        draft.role = role ?: OnboardingValidation.ROLE_RIDER
        _signup.trySend(Unit)
    }

    fun back() {
        _state.update { it.copy(page = (it.page - 1).coerceAtLeast(IntroState.SHARE_PAGE)) }
    }
}
