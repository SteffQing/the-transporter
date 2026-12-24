package ng.transporter.account

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import ng.transporter.ui.AppIcon
import ng.transporter.ui.Avatar
import ng.transporter.ui.ErrorText
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.SoftButton
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.initialsOf

/** What the photo sheet needs from whoever does the uploading. The defaults do nothing. */
class PhotoActions(
    val busy: Boolean = false,
    val error: String? = null,
    val onPicked: (Uri?) -> Unit = {},
    val onRemove: () -> Unit = {},
    /** The sheet was closed: forget an old error. */
    val onClear: () -> Unit = {},
    /** Changes each time a newly picked photo is ready (its file); the sheet closes then. */
    val ready: String? = null,
)

/** The person's picture as a button, with a small camera on it. [preview] is a picked photo not saved yet. */
@Composable
fun PhotoAvatar(photo: String?, name: String, onClick: () -> Unit, modifier: Modifier = Modifier, preview: ImageBitmap? = null) {
    Box(
        modifier.size(TSize.avatarHero)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Change profile photo" },
    ) {
        if (preview != null) {
            Image(preview, contentDescription = null, modifier = Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
        } else {
            Avatar(photo, initialsOf(name), TColor.primaryTint, TColor.primary, Modifier.fillMaxSize(), initialsStyle = TText.price)
        }
        Box(
            Modifier.align(Alignment.BottomEnd).size(TSize.cameraBadge)
                .background(TColor.primary, CircleShape)
                .border(TSize.outline, TColor.background, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            AppIcon(AppIcon.Camera, tint = TColor.onPrimary, modifier = Modifier.size(TSize.iconSmall))
        }
    }
}

/**
 * Choose a photo, or remove the one there. Nothing is saved here: the page's
 * Save button sends it. Stays open while a picked photo is made ready,
 * then closes by itself; an error keeps it open.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoSheet(hasPhoto: Boolean, photo: PhotoActions, onClose: () -> Unit) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia(), photo.onPicked)
    val close = { photo.onClear(); onClose() }
    // Close once a photo picked here is ready. Watching for "busy" to end
    // missed photos made ready before the sheet looked; this cannot.
    val readyAtOpen = remember { photo.ready }
    LaunchedEffect(photo.ready) {
        if (photo.ready != null && photo.ready != readyAtOpen && photo.error == null) close()
    }
    ModalBottomSheet(
        onDismissRequest = { if (!photo.busy) close() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = TColor.background,
        shape = RoundedCornerShape(topStart = TRadius.sheet, topEnd = TRadius.sheet),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = TSpace.screen).padding(bottom = TSpace.lg),
            verticalArrangement = Arrangement.spacedBy(TSpace.sm),
        ) {
            Text("Profile photo", style = TText.price)
            Text("When you drive, riders see your photo so they know who is picking them up.", style = TText.caption)
            if (photo.busy) {
                Row(
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TSpace.xs),
                ) {
                    CircularProgressIndicator(Modifier.size(TSize.iconMedium), strokeWidth = TSize.outline, color = TColor.primary)
                    Text("Getting your photo ready", style = TText.body)
                }
            }
            ErrorText(photo.error)
            RaisedButton(
                "Choose a photo",
                { runCatching { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } },
                enabled = !photo.busy,
            )
            if (hasPhoto) SoftButton("Remove photo", { photo.onRemove(); close() }, enabled = !photo.busy)
        }
    }
}
