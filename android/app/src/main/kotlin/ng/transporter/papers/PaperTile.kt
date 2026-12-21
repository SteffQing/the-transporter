package ng.transporter.papers

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ng.transporter.rider.SoftBadge
import ng.transporter.ui.AppIcon
import ng.transporter.ui.ErrorText
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TTouch

/** Pixels, not a layout size: the longest edge a tile thumbnail is decoded at. */
private const val THUMB_EDGE_PX = 360

/**
 * One file to add. Empty it is a tile with its name and a plus; filled it shows the
 * photo (or the PDF's name) with "Change" and "Remove". The whole tile is the tap target.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PaperTile(
    slot: PaperSlot,
    file: PaperFile?,
    busy: Boolean,
    problem: String?,
    onChoose: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
) {
    val label = slot.label
    val shape = RoundedCornerShape(TRadius.tile)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(TSpace.xxs)) {
        Box(
            Modifier.fillMaxWidth().heightIn(min = TSize.paperTileHeight)
                .clip(shape)
                .background(if (file == null) TColor.surface else TColor.leafSurface)
                .border(if (problem != null) TSize.outline else TSize.hairline, if (problem != null) TColor.danger else TColor.border, shape)
                .clickable(enabled = !busy, role = Role.Button, onClick = onChoose)
                .semantics { contentDescription = if (file == null) "$label, not added" else "$label, added" },
            contentAlignment = Alignment.Center,
        ) {
            when {
                busy -> CircularProgressIndicator(Modifier.size(TSize.iconMedium), color = TColor.primary, strokeWidth = TSize.outline)
                file == null -> Column(
                    Modifier.padding(TSpace.xs),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(TSpace.xxs),
                ) {
                    AppIcon(AppIcon.Plus, tint = TColor.primary, modifier = Modifier.size(TSize.navIcon))
                    Text(label, style = TText.bodyStrong, textAlign = TextAlign.Center)
                }
                file.isPdf -> Row(
                    Modifier.fillMaxWidth().padding(TSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TSpace.xs),
                ) {
                    SoftBadge("PDF", null, TColor.skyTint, TColor.primaryDeep)
                    Text(file.name, style = TText.body, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
                else -> {
                    val thumb = rememberThumbnail(file.path)
                    if (thumb != null) {
                        Image(thumb, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(TSize.paperTileHeight))
                    }
                    AppIcon(
                        AppIcon.CheckCircle, tint = TColor.success,
                        modifier = Modifier.align(Alignment.TopEnd).padding(TSpace.xs).size(TSize.navIcon)
                            .background(TColor.background, RoundedCornerShape(TRadius.pill)),
                    )
                }
            }
        }
        if (file != null) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(TSpace.xs),
            ) {
                Text(label, style = TText.bodyStrong)
                TileAction("Change", "Change $label", onChoose)
                TileAction("Remove", "Remove $label", onRemove)
            }
        }
        if (hint != null && problem == null) Text(hint, style = TText.caption)
        ErrorText(problem)
    }
}

@Composable
private fun TileAction(text: String, description: String, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = TTouch.min).clip(RoundedCornerShape(TRadius.pill))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(horizontal = TSpace.xs),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = TText.bodyStrong.copy(color = TColor.primary)) }
}

/** Decodes a small copy off the main thread, so a big photo never stalls the form. */
@Composable
private fun rememberThumbnail(path: String): ImageBitmap? {
    val thumb by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { PaperImages.thumbnail(path, THUMB_EDGE_PX)?.asImageBitmap() }
    }
    return thumb
}

/** "Take a photo", "Choose from phone", and for papers "Choose a PDF". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaperSourceSheet(
    slot: PaperSlot,
    onCamera: () -> Unit,
    onGallery: () -> Unit,
    onPdf: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = TColor.background,
        shape = RoundedCornerShape(topStart = TRadius.sheet, topEnd = TRadius.sheet),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = TSpace.screen).padding(bottom = TSpace.lg),
            verticalArrangement = Arrangement.spacedBy(TSpace.xs),
        ) {
            Text(slot.label, style = TText.price)
            SourceOption("Take a photo", onCamera)
            SourceOption("Choose from phone", onGallery)
            if (slot.allowsPdf) SourceOption("Choose a PDF", onPdf)
        }
    }
}

@Composable
private fun SourceOption(text: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = TSize.avatarLarge + TSpace.sm).clip(RoundedCornerShape(TRadius.tile))
            .background(TColor.surface).clickable(role = Role.Button, onClick = onClick).padding(horizontal = TSpace.md),
        contentAlignment = Alignment.CenterStart,
    ) { Text(text, style = TText.bodyStrong) }
}
