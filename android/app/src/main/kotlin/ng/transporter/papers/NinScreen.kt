package ng.transporter.papers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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

/** NIN, slip and selfie, then a review by the team. */
@Composable
fun NinScreen(
    onBack: () -> Unit,
    vm: NinViewModel = hiltViewModel(),
    pickers: @Composable (PickerCallbacks) -> PaperPickers = { rememberPaperPickers(it) },
) {
    val s by vm.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onResume() }
    val picker = pickers(PickerCallbacks(vm::onCameraResult, vm::onPicked, vm::onPicked, vm::onPickerProblem))
    val openSheet = rememberPaperSheet(vm, picker)

    ScreenColumn {
        BackButton(onBack)
        when (s.phase) {
            PapersPhase.Loading -> PapersLoading(Modifier.weight(1f))
            PapersPhase.LoadError -> PapersLoadError("Your ID", s.loadError, vm::load, Modifier.weight(1f))
            PapersPhase.Checking -> PaperStatusPanel(
                Art.IdCard, "We're checking your ID", "You can carry on. We'll show the answer here and on your Home.", onBack, Modifier.weight(1f),
            )
            PapersPhase.Approved -> PaperStatusPanel(Art.IdCard, "ID verified", null, onBack, Modifier.weight(1f))
            PapersPhase.Form, PapersPhase.Sending -> {
                val sending = s.sending
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(TSpace.sm),
                ) {
                    Text("Your ID", style = TText.heading, modifier = Modifier.semantics { heading() })
                    Text(
                        "Riders only see that it was checked. Your slip and selfie are deleted after the review.",
                        style = TText.body.copy(color = TColor.textMuted),
                    )
                    s.note?.let { FixingCard(it) }
                    AppTextField(
                        "NIN", s.field(NIN_FIELD), { vm.setField(NIN_FIELD, it) }, Modifier.fillMaxWidth(),
                        placeholder = "11 digits", enabled = !sending, keyboardType = KeyboardType.Number,
                    )
                    PaperTile(
                        slot = PaperSlot.NinSlip, file = s.files[PaperSlot.NinSlip], busy = PaperSlot.NinSlip in s.busy,
                        problem = s.problems[PaperSlot.NinSlip],
                        onChoose = { if (!sending) openSheet(PaperSlot.NinSlip) }, onRemove = { vm.removeFile(PaperSlot.NinSlip) },
                        hint = "Name, photo and number easy to read.",
                    )
                    PaperTile(
                        slot = PaperSlot.Selfie, file = s.files[PaperSlot.Selfie], busy = PaperSlot.Selfie in s.busy,
                        problem = s.problems[PaperSlot.Selfie],
                        onChoose = { if (!sending) openSheet(PaperSlot.Selfie) }, onRemove = { vm.removeFile(PaperSlot.Selfie) },
                        hint = "Your whole face, in good light.",
                    )
                    ErrorText(s.error)
                }
                RaisedButton("Send for checking", vm::send, enabled = vm.canSend(s) || sending, loading = sending)
            }
        }
    }
    s.consent?.let { ConsentDialog(it, s.agreeing, vm::agree, vm::cancelConsent) }
}
