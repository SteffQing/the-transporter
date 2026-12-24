package ng.transporter.onboarding

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.network.LegalDocument
import ng.transporter.network.TransporterApi
import ng.transporter.network.userMessage
import ng.transporter.ui.BackButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.MarkdownText
import ng.transporter.ui.PrimaryButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.TColor
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import javax.inject.Inject

data class PrivacyState(
    val document: LegalDocument? = null,
    val loading: Boolean = true,
    val error: String? = null,
)

@HiltViewModel
class PrivacyViewModel @Inject constructor(private val api: TransporterApi) : ViewModel() {
    private val _state = MutableStateFlow(PrivacyState())
    val state: StateFlow<PrivacyState> = _state

    init { load() }

    fun load() = viewModelScope.launch {
        _state.update { it.copy(loading = true, error = null) }
        runCatching { api.legalDocument(OnboardingValidation.PRIVACY_DOCUMENT) }
            .onSuccess { doc -> _state.update { it.copy(document = doc, loading = false) } }
            .onFailure { e -> _state.update { it.copy(error = e.userMessage(), loading = false) } }
    }
}

/** The privacy notice text from the backend, opened from the signup form. */
@Composable
fun PrivacyScreen(onBack: () -> Unit, vm: PrivacyViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    ScreenColumn {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onBack)
        }
        Text(s.document?.title ?: "Privacy Policy", style = TText.heading)
        Spacer(Modifier.height(TSpace.xs))
        if (s.document == null) {
            ErrorText(s.error)
            if (!s.loading && s.error != null) PrimaryButton("Try again", vm::load)
        } else {
            MarkdownText(
                s.document?.text.orEmpty(),
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = TSpace.lg),
            )
        }
    }
}
