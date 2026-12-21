package ng.transporter.rider

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import ng.transporter.model.DriverBookingRequest
import ng.transporter.model.DriverPublishedTrip
import ng.transporter.model.START_WINDOW_MINUTES
import ng.transporter.model.formatDeparture
import ng.transporter.model.minutesUntil
import ng.transporter.ui.AppIcon
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.ui.Motion
import ng.transporter.ui.TArt
import ng.transporter.ui.TColor
import ng.transporter.ui.TGradient
import ng.transporter.ui.TMotion
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TTouch
import ng.transporter.ui.TType
import ng.transporter.ui.verticalGradientBrush
import java.time.Instant
import kotlin.math.abs

/**
 * The driver's next trip as a sticky note. [stuck], it lies over the form until
 * it is swiped sideways or peeled off; then it rests in its own place below,
 * where the pin sticks it back. Riders get a ticket; drivers never do.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun UpcomingNote(
    trip: DriverPublishedTrip,
    riders: List<DriverBookingRequest>,
    now: Instant,
    stuck: Boolean,
    movedFrom: Offset?,
    starting: Boolean,
    error: String?,
    onMove: (Offset) -> Unit,
    onManage: () -> Unit,
    onStart: () -> Unit,
    onContinue: () -> Unit,
) {
    val reduced = LocalReducedMotion.current
    val density = LocalDensity.current
    var drag by remember { mutableFloatStateOf(0f) }
    var place by remember { mutableStateOf<Offset?>(null) }
    // 0 where it was peeled from, 1 in its new place.
    val flight = remember { Animatable(if (movedFrom == null || reduced) 1f else 0f) }
    val inView = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) {
        if (movedFrom == null) return@LaunchedEffect
        if (!stuck) launch { inView.bringIntoView() }
        flight.animateTo(1f, tween(TMotion.Duration.deliberate, easing = Motion.emphasized))
    }
    val move = { onMove((place ?: Offset.Zero) + Offset(drag, 0f)) }
    val peelPx = with(density) { TMotion.Distance.peel.toPx() }
    val shape = RoundedCornerShape(TRadius.note, TRadius.note, TRadius.sheet, TRadius.note)

    Box(
        Modifier.fillMaxWidth()
            .zIndex(1f)
            .bringIntoViewRequester(inView)
            .onGloballyPositioned { place = it.positionInRoot() }
            .offset(y = if (stuck) -TSize.noteLift else 0.dp)
            // Before the layer: inside it, the finger would be measured from the moving note.
            .draggable(
                rememberDraggableState { delta -> drag += delta },
                Orientation.Horizontal,
                enabled = stuck,
                onDragStopped = {
                    when {
                        abs(drag) > peelPx -> move()
                        reduced -> drag = 0f
                        else -> animate(drag, 0f, animationSpec = Motion.playful()) { value, _ -> drag = value }
                    }
                },
            )
            .graphicsLayer {
                val from = movedFrom
                val to = place
                val left = 1f - flight.value
                if (from != null && to != null && left > 0f) {
                    translationX = (from.x - to.x) * left
                    translationY = (from.y - to.y) * left
                }
                translationX += drag
                rotationZ = if (stuck) TArt.noteTilt + drag / size.width.coerceAtLeast(1f) * MAX_SWING else 0f
            }
            .testTag(if (stuck) "note_stuck" else "note_below"),
    ) {
        Column(
            Modifier.fillMaxWidth()
                .shadow(if (stuck) TSize.shadowLarge else TSize.shadowSmall, shape)
                .background(verticalGradientBrush(TGradient.note), shape)
                .then(if (stuck) Modifier.heightIn(min = TSize.noteHeight) else Modifier)
                .padding(horizontal = TSpace.md, vertical = TSpace.sm),
            verticalArrangement = Arrangement.spacedBy(TSpace.xxs),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Upcoming Trip",
                    style = TText.caption.copy(color = TColor.noteTitle, fontWeight = TType.price.weight),
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                Row(
                    Modifier.clip(CircleShape).clickable(role = Role.Button) { move() }
                        .heightIn(min = TTouch.min).padding(horizontal = TSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TSpace.xxs),
                ) {
                    AppIcon(if (stuck) AppIcon.Swipe else AppIcon.PushPin, tint = TColor.noteTitle, modifier = Modifier.size(TSize.iconMedium))
                    Text(if (stuck) "Peel off" else "Stick on top", style = TText.bodyStrong.copy(color = TColor.noteTitle))
                }
            }
            Text(trip.title, style = TText.price.copy(color = TColor.noteInk), maxLines = 2, overflow = TextOverflow.Ellipsis)
            val live = trip.status == "in_progress"
            Text(if (live) "You're on the road" else formatDeparture(trip.departureAt, now), style = TText.body.copy(color = TColor.noteText))
            if (error != null) Text(error, style = TText.caption.copy(color = TColor.danger, fontWeight = TType.bodyStrong.weight))
            Row(
                Modifier.fillMaxWidth().padding(top = TSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TSpace.xs),
            ) {
                Seats(trip, riders, Modifier.weight(1f))
                val soon = (minutesUntil(trip.departureAt, now) ?: Long.MAX_VALUE) <= START_WINDOW_MINUTES
                when {
                    live -> NoteButton("Continue trip", AppIcon.SteeringWheel, onContinue)
                    soon -> NoteButton("Start trip", AppIcon.SteeringWheel, onStart, busy = starting)
                    else -> NoteButton("Manage", null, onManage)
                }
            }
        }
        if (stuck) {
            Box(
                Modifier.align(Alignment.TopCenter).offset(y = -TSize.noteTapeHeight / 2)
                    .size(TSize.noteTapeWidth, TSize.noteTapeHeight)
                    .background(TColor.noteTape.copy(alpha = TAPE_ALPHA)),
            )
        }
    }
}

// Degrees of swing when the note has been dragged its whole width.
private const val MAX_SWING = 18f
private const val TAPE_ALPHA = 0.72f

/** Initials for the riders whose seats are held, then the empty seats. */
@Composable
private fun Seats(trip: DriverPublishedTrip, riders: List<DriverBookingRequest>, modifier: Modifier) {
    val taken = riders.filter { it.status == "confirmed" || it.status == "approved" }.flatMap { r -> List(r.seats) { r.initials } }
    val total = maxOf(trip.seatsTotal, taken.size)
    val shown = minOf(total, SEATS_SHOWN)
    Row(
        modifier.clearAndSetSemantics { contentDescription = "${taken.size} of $total seats taken" },
        horizontalArrangement = Arrangement.spacedBy(TSpace.hair),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (i in 0 until shown) {
            if (i < taken.size) {
                Initials(taken[i], TColor.background, TColor.noteInk, Modifier.size(TSize.swapIcon + TSpace.xs))
            } else {
                Box(Modifier.size(TSize.swapIcon + TSpace.xs).border(TSize.outline, TColor.noteLine, CircleShape))
            }
        }
        if (total > shown) Text("+${total - shown}", style = TText.caption.copy(color = TColor.noteText))
    }
}

private const val SEATS_SHOWN = 4

@Composable
private fun NoteButton(text: String, icon: AppIcon?, onClick: () -> Unit, busy: Boolean = false) {
    Row(
        Modifier.clip(RoundedCornerShape(TRadius.button)).background(TColor.noteInk)
            .clickable(enabled = !busy, role = Role.Button, onClick = onClick)
            .heightIn(min = TTouch.min).padding(horizontal = TSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.xs),
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(TSize.iconMedium), color = TColor.onPrimary, strokeWidth = TSize.outline)
        } else if (icon != null) {
            AppIcon(icon, tint = TColor.onPrimary, modifier = Modifier.size(TSize.iconMedium))
        }
        Text(text, style = TText.bodyStrong.copy(color = TColor.onPrimary), maxLines = 1)
    }
}
