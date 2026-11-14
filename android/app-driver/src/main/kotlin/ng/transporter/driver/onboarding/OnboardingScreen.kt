package ng.transporter.driver.onboarding

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.core.designsystem.ErrorText
import ng.transporter.core.designsystem.PrimaryButton
import ng.transporter.core.designsystem.ScreenColumn

@Composable
fun OnboardingScreen(onApproved: () -> Unit, vm: OnboardingViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(s.step) { if (s.step == OnboardingStep.APPROVED) onApproved() }

    ScreenColumn(Modifier.verticalScroll(rememberScrollState())) {
        when (s.step) {
            OnboardingStep.CHECKING, OnboardingStep.APPROVED -> Text("Checking your account...")
            OnboardingStep.PENDING -> {
                Text("Application received", style = MaterialTheme.typography.headlineSmall)
                Text("We'll review your details and approve your account. Check back soon.")
                PrimaryButton("Check status", vm::check, loading = s.loading)
            }
            OnboardingStep.SUSPENDED -> Text("Your driver account is suspended. Contact support.")
            OnboardingStep.APPLY -> {
                Text("Become a driver", style = MaterialTheme.typography.headlineSmall)
                Field("Full name", s.fullName) { v -> vm.update { it.copy(fullName = v) } }
                Field("Phone (+234...)", s.phone, KeyboardType.Phone) { v -> vm.update { it.copy(phone = v) } }
                Field("Vehicle make (e.g. Toyota)", s.make) { v -> vm.update { it.copy(make = v) } }
                Field("Model (e.g. Corolla)", s.model) { v -> vm.update { it.copy(model = v) } }
                Field("Colour", s.color) { v -> vm.update { it.copy(color = v) } }
                Field("Plate number", s.plate) { v -> vm.update { it.copy(plate = v.uppercase()) } }
                Field("Passenger seats", s.seats.toString(), KeyboardType.Number) { v ->
                    vm.update { it.copy(seats = v.toIntOrNull() ?: it.seats) }
                }
                ErrorText(s.error)
                PrimaryButton("Submit", vm::submit, loading = s.loading,
                    enabled = listOf(s.fullName, s.make, s.model, s.plate).all { it.isNotBlank() })
            }
        }
        if (s.step != OnboardingStep.APPLY) ErrorText(s.error)
    }
}

@Composable
private fun Field(label: String, value: String, type: KeyboardType = KeyboardType.Text, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type), modifier = Modifier.fillMaxWidth(),
    )
}
