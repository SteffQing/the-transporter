package ng.transporter.onboarding

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.ui.AppTextField
import ng.transporter.ui.ErrorText
import ng.transporter.ui.PrimaryButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.StepProgress
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText

/**
 * Vehicle details, the backend's POST /v1/driver/apply form. Step 4/4 in the
 * signup flow; step 2/2 when an existing rider starts driving from the dashboard.
 */
@Composable
fun YourCarScreen(onDone: () -> Unit, setup: Boolean = false, vm: YourCarViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.done.collect { onDone() } }

    ScreenColumn(Modifier.verticalScroll(rememberScrollState())) {
        StepProgress(current = if (setup) 2 else 4, total = if (setup) 2 else 4)
        Spacer(Modifier.height(TSpace.sm))
        Text("Tell us about your car", style = TText.heading)
        AppTextField("Vehicle make", s.make, vm::onMake, placeholder = "e.g Toyota")
        AppTextField("Model", s.model, vm::onModel, placeholder = "e.g Corolla")
        AppTextField("Colour", s.color, vm::onColor, placeholder = "e.g Silver")
        AppTextField("Plate number", s.plate, vm::onPlate, placeholder = "e.g ABC123")
        AppTextField(
            "Passenger seats", s.seats, vm::onSeats,
            placeholder = "4", keyboardType = KeyboardType.Number,
        )
        ErrorText(s.error)
        PrimaryButton("Continue", vm::submit, loading = s.loading, enabled = s.canContinue)
    }
}
