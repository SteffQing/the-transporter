package ng.transporter.account

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.model.Vehicle
import ng.transporter.rider.SoftPanel
import ng.transporter.ui.AppIcon
import ng.transporter.ui.Art
import ng.transporter.ui.BackButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.SkeletonBlock
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TextAction

/**
 * Every vehicle a driver has. The first is the one their trips use. A vehicle
 * can't be edited: delete it and add it again.
 */
@Composable
fun VehiclesScreen(onBack: () -> Unit, onAdd: () -> Unit, vm: VehiclesViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    var asking by remember { mutableStateOf<Vehicle?>(null) }
    ScreenColumn {
        BackButton(onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            Title("Your vehicles")
            val list = s.vehicles
            when {
                list != null && list.isEmpty() -> Text(
                    "You have no vehicle. Add the one you drive before you publish a trip.",
                    style = TText.body.copy(color = TColor.textMuted),
                )
                list != null -> {
                    list.forEachIndexed { index, v ->
                        VehicleRow(v, first = index == 0, busy = s.deleting != null) { asking = v }
                    }
                }
                s.loadError != null -> SoftPanel(Art.Quiet, "We couldn't open your vehicles", s.loadError.orEmpty(), "Try again", vm::load)
                else -> repeat(2) { SkeletonBlock(Modifier.fillMaxWidth().height(TSize.stepButton), RoundedCornerShape(TRadius.tile)) }
            }
            ErrorText(s.error)
        }
        if (s.vehicles != null) RaisedButton("Add a vehicle", onAdd, enabled = s.deleting == null)
    }
    asking?.let { v ->
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text("Delete this vehicle?", style = TText.bodyStrong) },
            text = { Text("${vehicleName(v)} (${v.plateNumber}) comes off your list. To change its details, add it again.", style = TText.body) },
            confirmButton = { TextButton(onClick = { asking = null; vm.delete(v.id) }) { Text("Delete it", color = TColor.danger) } },
            dismissButton = { TextButton(onClick = { asking = null }) { Text("Keep it") } },
        )
    }
}

@Composable
private fun VehicleRow(v: Vehicle, first: Boolean, busy: Boolean, onDelete: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(TColor.surface, RoundedCornerShape(TRadius.tile))
            .padding(start = TSpace.md, top = TSpace.sm, bottom = TSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        Box(Modifier.size(TSize.groupIcon).background(TColor.skyTint, RoundedCornerShape(TRadius.button)), contentAlignment = Alignment.Center) {
            AppIcon(AppIcon.Car, tint = TColor.primary, modifier = Modifier.size(TSize.iconMedium))
        }
        Column(Modifier.weight(1f)) {
            Text(vehicleName(v), style = TText.bodyStrong)
            Text(vehicleFacts(v), style = TText.caption)
            if (first) Text("Used for your trips", style = TText.caption.copy(color = TColor.leafInk))
        }
        TextAction("Delete", onDelete, enabled = !busy)
    }
}
