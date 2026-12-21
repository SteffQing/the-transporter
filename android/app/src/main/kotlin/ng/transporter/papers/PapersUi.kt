package ng.transporter.papers

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import ng.transporter.network.LegalDocument
import ng.transporter.ui.Art
import ng.transporter.ui.ArtImage
import ng.transporter.ui.ErrorText
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.SecondaryButton
import ng.transporter.ui.SkeletonBlock
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TTouch

/** The reviewer's words when a check was turned down, or a plain nudge when they left none. */
@Composable
internal fun FixingCard(note: String) {
    Column(
        Modifier.fillMaxWidth().background(TColor.coralTint, RoundedCornerShape(TRadius.tile)).padding(TSpace.md),
        verticalArrangement = Arrangement.spacedBy(TSpace.xxs),
    ) {
        Text("This needs fixing", style = TText.bodyStrong.copy(color = TColor.coralInk))
        Text(note.ifBlank { "Send a clearer photo." }, style = TText.body.copy(color = TColor.coralInk))
    }
}

/** "Being checked" and "approved": a picture, a line, and Done. */
@Composable
internal fun PaperStatusPanel(art: Art, title: String, message: String?, onDone: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        ArtImage(art, Modifier.width(TSize.sheetArtWidth).height(TSize.sheetArtHeight))
        Text(title, style = TText.heading, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        if (message != null) Text(message, style = TText.body.copy(color = TColor.textMuted), textAlign = TextAlign.Center)
        RaisedButton("Done", onDone)
    }
}

/** Blocks the shape of the form while the last check is fetched. */
@Composable
internal fun PapersLoading(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().testTag("papers:loading"), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
        SkeletonBlock(Modifier.fillMaxWidth(0.6f).height(TSize.avatarLarge))
        SkeletonBlock(Modifier.fillMaxWidth().height(TSize.avatarLarge))
        SkeletonBlock(Modifier.fillMaxWidth().height(TSize.paperTileHeight), RoundedCornerShape(TRadius.tile))
    }
}

@Composable
internal fun PapersLoadError(title: String, message: String?, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
        Text(title, style = TText.heading, modifier = Modifier.semantics { heading() })
        ErrorText(message)
        SecondaryButton("Try again", onRetry)
    }
}

/** The legal text, in a scrolling dialog: agree to go on, or cancel. */
@Composable
internal fun ConsentDialog(doc: LegalDocument, agreeing: Boolean, onAgree: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = TColor.background,
        shape = RoundedCornerShape(TRadius.panel),
        title = { Text(doc.title, style = TText.price) },
        text = {
            Column(Modifier.heightIn(max = TSize.consentTextMaxHeight).verticalScroll(rememberScrollState())) {
                Text(doc.text, style = TText.body)
            }
        },
        confirmButton = {
            TextButton(onClick = onAgree, enabled = !agreeing, modifier = Modifier.heightIn(min = TTouch.min)) {
                Text("Agree and continue", style = TText.bodyStrong.copy(color = TColor.primary))
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = TTouch.min)) {
                Text("Cancel", style = TText.bodyStrong.copy(color = TColor.textMuted))
            }
        },
    )
}

/**
 * Shows the "Take a photo / Choose from phone" sheet for the tile that was tapped, and
 * hands the choice to the pickers. Returns what a tile calls to open it.
 */
@Composable
internal fun rememberPaperSheet(vm: PapersViewModel, picker: PaperPickers): (PaperSlot) -> Unit {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val slot = PaperSlot.entries.firstOrNull { it.name == open }
    if (slot != null) {
        PaperSourceSheet(
            slot = slot,
            onCamera = {
                open = null
                vm.beginCamera(slot)?.let(picker.takePhoto)
            },
            onGallery = {
                open = null
                vm.beginPick(slot)
                picker.chooseImage()
            },
            onPdf = {
                open = null
                vm.beginPick(slot)
                picker.choosePdf()
            },
            onDismiss = { open = null },
        )
    }
    return { open = it.name }
}
