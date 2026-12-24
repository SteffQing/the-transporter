package ng.transporter.account

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.network.PasskeyInfo
import ng.transporter.ui.AppIcon
import ng.transporter.ui.BackButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.SkeletonBlock
import ng.transporter.ui.SoftButton
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TextAction

/** Sign in with the phone's fingerprint, face or screen lock instead of a code. */
@Composable
fun PasskeysScreen(onBack: () -> Unit, vm: PasskeysViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val activity = LocalContext.current as Activity
    var removing by remember { mutableStateOf<PasskeyInfo?>(null) }
    ScreenColumn {
        BackButton(onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            Title("Passkeys")
            val keys = s.passkeys
            if (keys != null) {
                if (keys.isEmpty()) {
                    Text("Sign in with your fingerprint, face or screen lock instead of a code.", style = TText.body.copy(color = TColor.textMuted))
                }
                keys.forEach { key ->
                    Row(
                        Modifier.fillMaxWidth().background(TColor.surface, RoundedCornerShape(TRadius.tile)).padding(start = TSpace.md, top = TSpace.xs, bottom = TSpace.xs),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
                    ) {
                        AppIcon(AppIcon.Fingerprint, tint = TColor.primary, modifier = Modifier.size(TSize.iconMedium))
                        Text(key.name, style = TText.bodyStrong, modifier = Modifier.weight(1f))
                        TextAction("Remove", { removing = key }, enabled = !s.busy)
                    }
                }
                SoftButton("Add a passkey", { vm.add(activity) }, enabled = !s.busy, loading = s.busy)
            } else if (s.busy) {
                SkeletonBlock(Modifier.fillMaxWidth().height(TSize.stepButton), RoundedCornerShape(TRadius.tile))
            }
            ErrorText(s.error)
        }
    }
    removing?.let { key ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove this passkey?", style = TText.bodyStrong) },
            text = { Text("${key.name} won't sign you in any more. You can still use a code by email.", style = TText.body) },
            confirmButton = { TextButton(onClick = { removing = null; vm.remove(key.id) }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Keep it") } },
        )
    }
}
