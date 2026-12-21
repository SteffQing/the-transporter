package ng.transporter.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import ng.transporter.network.SessionStore
import javax.inject.Inject

/**
 * Reads the session from disk, never waiting longer than that takes, then sends the app to:
 * signed in -> home by role; signed out -> intro (first launch) or login.
 */
@HiltViewModel
class SplashViewModel @Inject constructor(
    private val sessions: SessionStore,
    private val introStore: IntroStore,
) : ViewModel() {
    private val _destination = Channel<String>(Channel.BUFFERED)
    val destination = _destination.receiveAsFlow()

    init {
        viewModelScope.launch {
            val session = sessions.session.first()
            val route = when {
                session == null -> if (introStore.seen()) Routes.LOGIN else Routes.intro(0)
                session.role == OnboardingValidation.ROLE_DRIVER -> Routes.DRIVER_HOME
                else -> Routes.RIDER_HOME
            }
            _destination.trySend(route)
        }
    }
}
