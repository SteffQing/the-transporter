package ng.transporter.rider

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import ng.transporter.ui.AppIcon
import ng.transporter.ui.Art
import ng.transporter.ui.ArtImage
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.ui.Motion
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.TColor
import ng.transporter.ui.TMotion
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.pressFeedback
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

private enum class FormSheet { NONE, DATE, SEATS }

/** Everything the form changes, so the rider and driver homes share one form. */
class RideFormActions(
    val onPickLocation: (LocationField) -> Unit,
    val onSwap: () -> Unit,
    val onDate: (LocalDate) -> Unit,
    val onSeats: (Int) -> Unit,
    val onSubmit: () -> Unit,
    val onHopped: () -> Unit = {},
)

/** Where from, where to, when and how many. The button is ready once both places are picked. */
@Composable
fun RideForm(
    s: DashboardState,
    toPlaceholder: String,
    seatsTitle: String,
    seatsLabel: String,
    seats: Int,
    maxSeats: Int,
    submit: String,
    submitIcon: AppIcon,
    actions: RideFormActions,
    seatsHint: Pair<Art, String>? = null,
    /** Lies on top of the fields (the driver's note) and hides them from touch and TalkBack. */
    cover: (@Composable () -> Unit)? = null,
    onUncover: () -> Unit = {},
) {
    val today = remember { LocalDate.now() }
    val dateHop = remember { Animatable(0f) }
    val seatsHop = remember { Animatable(0f) }
    val reduced = LocalReducedMotion.current
    LaunchedEffect(s.hop) {
        if (!s.hop) return@LaunchedEffect
        if (!reduced) {
            delay(TMotion.Duration.base.toLong())
            listOf(dateHop, seatsHop).forEach { launch { it.hop() }; delay(TMotion.Duration.fast.toLong()) }
        }
        actions.onHopped()
    }
    var sheet by rememberSaveable { mutableStateOf(FormSheet.NONE) }
    Column(verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
        Box {
            Column(
                if (cover != null) Modifier.clearAndSetSemantics {} else Modifier,
                verticalArrangement = Arrangement.spacedBy(TSpace.sm),
            ) {
                PlacesPanel(s, toPlaceholder, actions)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TSpace.sm)) {
                    FieldTile(Art.Calendar, "Date", dateLabel(s.date, today), "date_field", Modifier.weight(1f).hop(dateHop)) { sheet = FormSheet.DATE }
                    FieldTile(Art.Seat, seatsLabel, seatLabel(seats), "seats_field", Modifier.weight(1f).hop(seatsHop)) { sheet = FormSheet.SEATS }
                }
            }
            cover?.invoke()
        }
        // Covered and not filled in yet: the button's job is to uncover the fields.
        RaisedButton(
            submit,
            onClick = { if (s.canSearch) actions.onSubmit() else onUncover() },
            icon = submitIcon,
            enabled = s.canSearch || cover != null,
        )
    }
    when (sheet) {
        FormSheet.DATE -> CalendarSheet(
            selected = s.date,
            today = today,
            onSelect = { actions.onDate(it); sheet = FormSheet.NONE },
            onDismiss = { sheet = FormSheet.NONE },
        )
        FormSheet.SEATS -> {
            val done = { sheet = FormSheet.NONE }
            if (seatsHint == null) SeatsSheet(seatsTitle, seats, maxSeats, actions.onSeats, done)
            else SeatsSheet(seatsTitle, seats, maxSeats, actions.onSeats, done, seatsHint)
        }
        FormSheet.NONE -> Unit
    }
}

private suspend fun Animatable<Float, AnimationVector1D>.hop() {
    animateTo(1f, tween(TMotion.Duration.fast, easing = Motion.outQuad))
    animateTo(0f, Motion.playful())
}

private fun Modifier.hop(up: Animatable<Float, AnimationVector1D>): Modifier =
    graphicsLayer { translationY = -up.value * TMotion.Distance.hop.toPx() }

@Composable
private fun PlacesPanel(s: DashboardState, toPlaceholder: String, actions: RideFormActions) {
    Row(
        Modifier.fillMaxWidth().background(TColor.surface, RoundedCornerShape(TRadius.panel)).padding(end = TSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = TSpace.xxs)) {
            PlaceRow(Art.Pin, "From", s.from, "Where from?", enterFromBelow = true, tag = "search_from") {
                actions.onPickLocation(LocationField.FROM)
            }
            Box(Modifier.fillMaxWidth().padding(start = TSpace.md).height(TSize.hairline).background(TColor.border))
            PlaceRow(Art.PinGo, "To", s.to, toPlaceholder, enterFromBelow = false, tag = "search_to") {
                actions.onPickLocation(LocationField.TO)
            }
        }
        SwapButton(s.canSwap, actions.onSwap)
    }
}

@Composable
private fun PlaceRow(
    art: Art,
    label: String,
    value: String,
    placeholder: String,
    enterFromBelow: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(TRadius.tile))
            .clickable(onClick = onClick)
            .heightIn(min = TSize.fieldRow)
            .padding(horizontal = TSpace.xs, vertical = TSpace.xxs)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.xs),
    ) {
        ArtImage(art, Modifier.size(TSize.fieldArt).padding(TSpace.xxs))
        Column(Modifier.weight(1f)) {
            Text(label, style = TText.caption)
            AnimatedPlaceValue(value.ifEmpty { placeholder }, isPlaceholder = value.isEmpty(), enterFromBelow = enterFromBelow)
        }
    }
}

@Composable
private fun SwapButton(enabled: Boolean, onSwap: () -> Unit) {
    val reduced = LocalReducedMotion.current
    var turns by remember { mutableIntStateOf(0) }
    val rotation by animateFloatAsState(
        targetValue = if (reduced) 0f else turns * 180f,
        animationSpec = if (reduced) snap() else Motion.playful(),
        label = "swapRotation",
    )
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier.size(TSize.swapButton)
            .shadow(if (enabled) TSize.shadowSmall else TSpace.hair, CircleShape)
            .background(TColor.background, CircleShape)
            .clickable(interactionSource = interaction, indication = LocalIndication.current, enabled = enabled, role = Role.Button) {
                turns += 1
                onSwap()
            }
            .pressFeedback(interaction, enabled = enabled)
            .semantics { contentDescription = "Swap from and to" },
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(
            AppIcon.Swap,
            tint = if (enabled) TColor.primary else TColor.textMuted,
            modifier = Modifier.size(TSize.swapIcon).graphicsLayer { rotationZ = rotation },
        )
    }
}

@Composable
private fun FieldTile(art: Art, label: String, value: String, tag: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(TRadius.tile)).background(TColor.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = TSize.fieldRow)
            .padding(horizontal = TSpace.sm, vertical = TSpace.xs)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.xs),
    ) {
        ArtImage(art, Modifier.size(TSize.fieldArt))
        Column(Modifier.weight(1f)) {
            Text(label, style = TText.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = TText.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A place that slides and fades when it changes (swapping, picking). */
@Composable
private fun AnimatedPlaceValue(text: String, isPlaceholder: Boolean, enterFromBelow: Boolean) {
    val reduced = LocalReducedMotion.current
    val enterMs = if (reduced) TMotion.Duration.fast else TMotion.Duration.base
    val exitMs = if (reduced) TMotion.Duration.fast else (TMotion.Duration.base * 0.7f).roundToInt()
    AnimatedContent(
        targetState = text,
        transitionSpec = {
            val fade = fadeIn(tween(enterMs, easing = Motion.standard))
            val out = fadeOut(tween(exitMs, easing = Motion.exit))
            if (reduced) {
                fade togetherWith out
            } else {
                val direction = if (enterFromBelow) 1 else -1
                (slideInVertically(tween(enterMs, easing = Motion.outExpo)) { it * direction } + fade) togetherWith
                    (slideOutVertically(tween(exitMs, easing = Motion.exit)) { -it * direction } + out)
            }
        },
        label = "placeValue",
        modifier = Modifier.fillMaxWidth(),
    ) { value ->
        Text(
            value,
            style = TText.bodyStrong.copy(color = if (isPlaceholder) TColor.textMuted else TColor.text),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
