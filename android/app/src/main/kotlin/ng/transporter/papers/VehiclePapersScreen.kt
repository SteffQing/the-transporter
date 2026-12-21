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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.rider.SectionTitle
import ng.transporter.ui.AppTextField
import ng.transporter.ui.Art
import ng.transporter.ui.BackButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.TColor
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText

/** Vehicle papers: plate, four photos of the car, insurance and proof of ownership. */
@Composable
fun VehiclePapersScreen(
    onBack: () -> Unit,
    vm: VehiclePapersViewModel = hiltViewModel(),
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
            PapersPhase.LoadError -> PapersLoadError("Vehicle papers", s.loadError, vm::load, Modifier.weight(1f))
            PapersPhase.Checking -> PaperStatusPanel(
                Art.Car, "We're checking your vehicle papers",
                "This usually doesn't need anything more from you. We'll show the answer here.",
                onBack, Modifier.weight(1f),
            )
            PapersPhase.Approved -> PaperStatusPanel(Art.Car, "Vehicle approved", null, onBack, Modifier.weight(1f))
            PapersPhase.Form, PapersPhase.Sending -> {
                val sending = s.sending
                @Composable
                fun tile(slot: PaperSlot, modifier: Modifier = Modifier, hint: String? = null) = PaperTile(
                    slot = slot,
                    file = s.files[slot],
                    busy = slot in s.busy,
                    problem = s.problems[slot],
                    onChoose = { if (!sending) openSheet(slot) },
                    onRemove = { vm.removeFile(slot) },
                    modifier = modifier,
                    hint = hint,
                )
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(TSpace.sm),
                ) {
                    Text("Vehicle papers", style = TText.heading, modifier = Modifier.semantics { heading() })
                    Text(
                        "Riders only see that they were checked. Your papers are deleted after the review. We keep the four photos of your car.",
                        style = TText.body.copy(color = TColor.textMuted),
                    )
                    s.note?.let { FixingCard(it) }
                    AppTextField(
                        "Plate number", s.field(VehicleRules.PLATE), { vm.setField(VehicleRules.PLATE, it) },
                        Modifier.fillMaxWidth(), enabled = !sending,
                    )
                    SectionTitle("Photos of your car")
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TSpace.sm)) {
                        tile(PaperSlot.Front, Modifier.weight(1f))
                        tile(PaperSlot.Back, Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TSpace.sm)) {
                        tile(PaperSlot.Side, Modifier.weight(1f))
                        tile(PaperSlot.Inside, Modifier.weight(1f))
                    }
                    SectionTitle("Papers")
                    tile(PaperSlot.Insurance, hint = "A photo or a PDF.")
                    tile(PaperSlot.Ownership, hint = "Or a signed letter from the owner")
                    AppTextField(
                        "Insurance policy number", s.field(VehicleRules.POLICY), { vm.setField(VehicleRules.POLICY, it) },
                        Modifier.fillMaxWidth(), placeholder = "Optional", enabled = !sending,
                    )
                    ErrorText(s.error)
                }
                Text("${VehicleRules.added(s)} of ${VehicleRules.all.size} added", style = TText.caption)
                RaisedButton("Send for checking", vm::send, enabled = vm.canSend(s) || sending, loading = sending)
            }
        }
    }
    s.consent?.let { ConsentDialog(it, s.agreeing, vm::agree, vm::cancelConsent) }
}
