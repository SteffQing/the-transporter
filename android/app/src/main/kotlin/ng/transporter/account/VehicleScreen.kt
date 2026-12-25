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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.model.DriverProfile
import ng.transporter.rider.SoftPanel
import ng.transporter.rider.VEHICLE_AND_LICENCE
import ng.transporter.rider.words
import ng.transporter.ui.AppIcon
import ng.transporter.ui.Art
import ng.transporter.ui.BackButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.GroupRow
import ng.transporter.ui.ListGroup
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
 * The driver's one vehicle and its papers. It can't be edited: delete it
 * (its papers go with it), then add the new
 * one fresh and send its papers.
 */
@Composable
fun VehicleScreen(
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onPapers: () -> Unit = {},
    onLicence: () -> Unit = {},
    vm: VehicleViewModel = hiltViewModel(),
) {
    val s by vm.state.collectAsStateWithLifecycle()
    var asking by remember { mutableStateOf(false) }
    // Coming back from the papers or the car form: show where things stand now.
    var shown by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (shown) vm.load() else shown = true }
    val vehicle = s.vehicle
    ScreenColumn {
        BackButton(onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            Title(VEHICLE_AND_LICENCE)
            // The licence is the driver's, not the car's: it stays when the vehicle is deleted.
            val licenceRow: @Composable () -> Unit = {
                GroupRow(AppIcon.SteeringWheel, "Driver's licence", line = s.licence?.words("A clear photo") ?: "A clear photo", onClick = onLicence)
            }
            when {
                vehicle != null -> {
                    VehicleCard(vehicle, busy = s.deleting) { asking = true }
                    ListGroup {
                        s.papers?.let { p ->
                            GroupRow(AppIcon.Document, "Vehicle papers", line = p.words("Photos, insurance and ownership"), onClick = onPapers)
                        }
                        licenceRow()
                    }
                    Text("To change the vehicle, delete it and add the new one.", style = TText.caption)
                }
                s.loaded -> {
                    Text(
                        "You have no vehicle. Add the one you drive before you publish a trip.",
                        style = TText.body.copy(color = TColor.textMuted),
                    )
                    ListGroup { licenceRow() }
                }
                s.loadError != null -> SoftPanel(Art.Quiet, "We couldn't open your vehicle", s.loadError.orEmpty(), "Try again", vm::load)
                else -> SkeletonBlock(Modifier.fillMaxWidth().height(TSize.stepButton), RoundedCornerShape(TRadius.tile))
            }
            ErrorText(s.error)
        }
        if (s.loaded && vehicle == null) RaisedButton("Add your vehicle", onAdd, enabled = !s.deleting)
    }
    if (asking && vehicle != null) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Delete your vehicle?", style = TText.bodyStrong) },
            text = { Text("${vehicleName(vehicle)} (${vehicle.plateNumber}) and its papers are removed. You can't publish a trip until you add a vehicle and its papers are checked.", style = TText.body) },
            confirmButton = { TextButton(onClick = { asking = false; vm.delete() }) { Text("Delete it", color = TColor.danger) } },
            dismissButton = { TextButton(onClick = { asking = false }) { Text("Keep it") } },
        )
    }
}

@Composable
private fun VehicleCard(v: DriverProfile, busy: Boolean, onDelete: () -> Unit) {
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
        }
        TextAction("Delete", onDelete, enabled = !busy)
    }
}
