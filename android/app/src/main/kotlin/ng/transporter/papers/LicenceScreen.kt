package ng.transporter.papers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.ui.AppTextField
import ng.transporter.ui.Art
import ng.transporter.ui.BackButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.TColor
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText

private const val DATE_ERROR = "Enter your date of birth like 14 03 1992."

/** Driver's licence: number, date of birth and one photo, then a review by the team. */
@Composable
fun LicenceScreen(
    onBack: () -> Unit,
    vm: LicenceViewModel = hiltViewModel(),
    pickers: @Composable (PickerCallbacks) -> PaperPickers = { rememberPaperPickers(it) },
) {
    val s by vm.state.collectAsStateWithLifecycle()
    // Only a check that is being reviewed reloads here; coming back from the camera never touches the form.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onResume() }
    val picker = pickers(PickerCallbacks(vm::onCameraResult, vm::onPicked, vm::onPicked, vm::onPickerProblem))
    val openSheet = rememberPaperSheet(vm, picker)

    ScreenColumn {
        BackButton(onBack)
        when (s.phase) {
            PapersPhase.Loading -> PapersLoading(Modifier.weight(1f))
            PapersPhase.LoadError -> PapersLoadError("Driver's licence", s.loadError, vm::load, Modifier.weight(1f))
            PapersPhase.Checking -> PaperStatusPanel(
                Art.IdCard, "We're checking your licence",
                "This usually doesn't need anything more from you. We'll show the answer here.",
                onBack, Modifier.weight(1f),
            )
            PapersPhase.Approved -> PaperStatusPanel(Art.IdCard, "Licence approved", null, onBack, Modifier.weight(1f))
            PapersPhase.Form, PapersPhase.Sending -> {
                val sending = s.sending
                val dateError = LicenceRules.showDateError(s)
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(TSpace.sm),
                ) {
                    Text("Driver's licence", style = TText.heading, modifier = Modifier.semantics { heading() })
                    Text(
                        "Riders only see that it was checked. Your photo is deleted after the review.",
                        style = TText.body.copy(color = TColor.textMuted),
                    )
                    s.note?.let { FixingCard(it) }
                    AppTextField(
                        "Licence number", s.field(LicenceRules.NUMBER), { vm.setField(LicenceRules.NUMBER, it) },
                        Modifier.fillMaxWidth(), enabled = !sending,
                    )
                    Text("Date of birth", style = TText.bodyStrong)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                        AppTextField(
                            "Day", s.field(LicenceRules.DAY), { vm.setField(LicenceRules.DAY, it) }, Modifier.weight(1f),
                            placeholder = "DD", error = dateError, enabled = !sending, keyboardType = KeyboardType.Number,
                        )
                        AppTextField(
                            "Month", s.field(LicenceRules.MONTH), { vm.setField(LicenceRules.MONTH, it) }, Modifier.weight(1f),
                            placeholder = "MM", error = dateError, enabled = !sending, keyboardType = KeyboardType.Number,
                        )
                        AppTextField(
                            "Year", s.field(LicenceRules.YEAR), { vm.setField(LicenceRules.YEAR, it) }, Modifier.weight(1.4f),
                            placeholder = "YYYY", error = dateError, enabled = !sending, keyboardType = KeyboardType.Number,
                        )
                    }
                    ErrorText(if (dateError) DATE_ERROR else null)
                    PaperTile(
                        slot = PaperSlot.Licence,
                        file = s.files[PaperSlot.Licence],
                        busy = PaperSlot.Licence in s.busy,
                        problem = s.problems[PaperSlot.Licence],
                        onChoose = { if (!sending) openSheet(PaperSlot.Licence) },
                        onRemove = { vm.removeFile(PaperSlot.Licence) },
                        hint = "All four corners in view, no glare.",
                    )
                    ErrorText(s.error)
                }
                RaisedButton("Send for checking", vm::send, enabled = vm.canSend(s) || sending, loading = sending)
            }
        }
    }
    s.consent?.let { ConsentDialog(it, s.agreeing, vm::agree, vm::cancelConsent) }
}
