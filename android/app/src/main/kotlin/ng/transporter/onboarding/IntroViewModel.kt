package ng.transporter.onboarding

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class IntroState(val page: Int = SHARE_PAGE, val role: String? = null) {
    val isLastPage: Boolean get() = page == TRUST_PAGE
    /** Slide 2 (role choice) needs a pick before Continue works. */
    val canContinue: Boolean get() = page != ROLE_PAGE || role != null
    val primaryLabel: String get() = if (isLastPage) "Get Started" else "Continue"

    companion object {
        const val SHARE_PAGE = 0
        const val ROLE_PAGE = 1
        const val TRUST_PAGE = 2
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
        IntroState(page = (savedState.get<Int>("page") ?: IntroState.SHARE_PAGE).coerceIn(0, IntroState.TRUST_PAGE)),
    )
    val state: StateFlow<IntroState> = _state

    private val _signup = Channel<Unit>(Channel.BUFFERED)
    val signup = _signup.receiveAsFlow()

    fun selectRole(role: String) {
        if (role == OnboardingValidation.ROLE_RIDER || role == OnboardingValidation.ROLE_DRIVER) {
            _state.update { it.copy(role = role) }
        }
    }

    fun next() {
        val s = _state.value
        if (!s.canContinue) return
        if (s.isLastPage) {
            introStore.markSeen()
            draft.role = s.role ?: OnboardingValidation.ROLE_RIDER
            _signup.trySend(Unit)
        } else {
            _state.update { it.copy(page = it.page + 1) }
        }
    }

    fun back() {
        _state.update { it.copy(page = (it.page - 1).coerceAtLeast(IntroState.SHARE_PAGE)) }
    }
}
