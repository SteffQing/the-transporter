package ng.transporter.rider

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.delay
import ng.transporter.ui.AppIcon
import ng.transporter.ui.Art
import ng.transporter.ui.ArtImage
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.ui.Motion
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.TArt
import ng.transporter.ui.TColor
import ng.transporter.ui.TMotion
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText

private const val HOLD_DELAY_MS = 450L
private const val HOLD_STEP_MS = 110L

/** What each kind of vehicle carries, as the server counts it. */
private const val CAR_SEATS = 4
private const val VAN_SEATS = 7
private const val MINIBUS_SEATS = 18
private const val MAX_DRAWN_SEATS = 8

/** Picks a number of seats by tapping seats or the two round buttons. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SeatsSheet(title: String, seats: Int, max: Int, onSeats: (Int) -> Unit, onDone: () -> Unit, hint: Pair<Art, String> = groupHint(seats)) {
    ModalBottomSheet(
        onDismissRequest = onDone,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = TColor.background,
        shape = RoundedCornerShape(topStart = TRadius.sheet, topEnd = TRadius.sheet),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = TSpace.screen).padding(bottom = TSpace.lg),
            verticalArrangement = Arrangement.spacedBy(TSpace.sm),
        ) {
            Text(title, style = TText.price)
            // Seats that were already there don't pop again when the sheet opens.
            var shown by remember { mutableIntStateOf(seats) }
            FlowRow(
                Modifier.fillMaxWidth().heightIn(min = TSize.seatGridHeight),
                horizontalArrangement = Arrangement.spacedBy(TSpace.xxs, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(TSpace.xxs, Alignment.CenterVertically),
            ) {
                if (seats > MAX_DRAWN_SEATS) {
                    // Past a handful, a picture of every seat would only push the buttons off the screen.
                    ArtImage(Art.Bus, Modifier.width(TSize.sheetArtWidth).height(TSize.seatGridHeight))
                } else {
                    repeat(seats) { i -> key(i) { SeatArt(i + 1, small = seats > CAR_SEATS, pop = i >= shown) { onSeats(i + 1) } } }
                }
            }
            LaunchedEffect(seats) { shown = seats }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                StepButton(AppIcon.Minus, "Remove seat", enabled = seats > 1) { onSeats(seats - 1) }
                Column(
                    Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("$seats", style = TText.title, textAlign = TextAlign.Center)
                    Text(if (seats == 1) "seat" else "seats", style = TText.caption)
                }
                StepButton(AppIcon.Plus, "Add seat", enabled = seats < max) { onSeats(seats + 1) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.sm)) {
                ArtImage(hint.first, Modifier.width(TSize.hintArtWidth).height(TSize.hintArtHeight))
                Text(hint.second, style = TText.caption.copy(color = TColor.text), modifier = Modifier.weight(1f))
            }
            RaisedButton("Done", onDone)
        }
    }
}

private fun groupHint(seats: Int): Pair<Art, String> =
    when {
        seats <= CAR_SEATS -> Art.Car to "Fits in an ordinary car."
        seats <= VAN_SEATS -> Art.Car to "A group of $seats needs an SUV or a minivan."
        seats <= MINIBUS_SEATS -> Art.Bus to "A group of $seats needs a minibus."
        else -> Art.Bus to "A group of $seats needs a big bus."
    }

@Composable
private fun SeatArt(number: Int, small: Boolean, pop: Boolean, onClick: () -> Unit) {
    val reduced = LocalReducedMotion.current
    val scale = remember { Animatable(if (pop && !reduced) TMotion.Scale.popIn else 1f) }
    LaunchedEffect(Unit) { scale.animateTo(1f, Motion.playful()) }
    Box(
        Modifier.width(if (small) TSize.seatSmall else TSize.seatLarge)
            .height(if (small) TSize.seatRatioHeightSmall else TSize.seatRatioHeight)
            .clip(RoundedCornerShape(TRadius.button))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Choose ${seatLabel(number)}" }
            .graphicsLayer { scaleX = scale.value; scaleY = scale.value },
    ) {
        ArtImage(Art.Seat, Modifier.matchParentSize())
    }
}

@Composable
internal fun StepButton(icon: AppIcon, label: String, enabled: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val step by rememberUpdatedState(onClick)
    val canStep by rememberUpdatedState(enabled)
    // Holding it down keeps counting, so a bus isn't sixty taps. Letting go must not add one more.
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(pressed) {
        held = false
        if (!pressed) return@LaunchedEffect
        delay(HOLD_DELAY_MS)
        while (canStep) {
            held = true
            step()
            delay(HOLD_STEP_MS)
        }
    }
    Box(
        Modifier.size(TSize.stepButton).clip(CircleShape).background(TColor.skyTint)
            .clickable(interactionSource = interaction, indication = LocalIndication.current, enabled = enabled, role = Role.Button) {
                if (!held) onClick()
                held = false
            }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(icon, tint = TColor.primary.copy(alpha = if (enabled) 1f else TArt.restingAlpha), modifier = Modifier.size(TSize.navIcon))
    }
}
