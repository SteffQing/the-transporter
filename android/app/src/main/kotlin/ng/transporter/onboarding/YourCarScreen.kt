package ng.transporter.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.rider.StepButton
import ng.transporter.ui.AppIcon
import ng.transporter.ui.AppTextField
import ng.transporter.ui.ArtImage
import ng.transporter.ui.ErrorText
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.RoadScreen
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText

/**
 * What the driver drives. Signing up it is POST /v1/driver/apply, which is also what makes the
 * account a driver's. With [adding], a driver who deleted their vehicle adds the new one.
 */
@Composable
fun YourCarScreen(
    onDone: () -> Unit,
    vm: YourCarViewModel = hiltViewModel(),
    /** A driver who deleted their vehicle adds the new one from Profile. */
    adding: Boolean = false,
    onBack: (() -> Unit)? = null,
) {
    val s by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.done.collect { onDone() } }

    RoadScreen(
        onBack = onBack,
        footer = { RaisedButton(if (adding) "Save vehicle" else "Continue", { vm.submit(adding) }, loading = s.loading, enabled = s.canContinue || s.loading) },
    ) {
        Text(if (adding) "Add your vehicle" else "What do you drive?", style = TText.heading, modifier = Modifier.semantics { heading() })
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
            VehicleType.entries.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                    pair.forEach { type -> TypeCard(type, type == s.type, Modifier.weight(1f)) { vm.onType(type) } }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
            AppTextField("Vehicle make", s.make, vm::onMake, Modifier.weight(1f), placeholder = "Toyota")
            AppTextField("Model", s.model, vm::onModel, Modifier.weight(1f), placeholder = "Camry")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
            AppTextField("Colour", s.color, vm::onColor, Modifier.weight(1f), placeholder = "Blue")
            AppTextField("Plate number", s.plate, vm::onPlate, Modifier.weight(1f), placeholder = "ABC 123 XY")
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            StepButton(AppIcon.Minus, "Fewer seats", enabled = s.seats > 1) { vm.onSeats(vm.state.value.seats - 1) }
            Column(
                Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("${s.seats}", style = TText.heading)
                Text(if (s.seats == 1) "seat for riders" else "seats for riders", style = TText.caption)
            }
            StepButton(AppIcon.Plus, "More seats", enabled = s.seats < s.type.maxSeats) { vm.onSeats(vm.state.value.seats + 1) }
        }
        ErrorText(s.error)
    }
}

@Composable
private fun TypeCard(type: VehicleType, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(TRadius.tile)
    Column(
        modifier.clip(shape).background(if (selected) TColor.skyTint else TColor.surface)
            .border(TSize.outline, if (selected) TColor.primary else Color.Transparent, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick).padding(TSpace.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ArtImage(type.art, Modifier.fillMaxWidth().height(TSize.typeArtHeight))
        Text(type.label, style = TText.bodyStrong, textAlign = TextAlign.Center)
        Text("Up to ${type.maxSeats} riders", style = TText.caption, textAlign = TextAlign.Center)
    }
}
