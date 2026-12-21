package ng.transporter.booking

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import ng.transporter.model.PassengerBooking
import ng.transporter.model.formatNaira
import ng.transporter.model.formatPayBy
import ng.transporter.model.formatStopTime
import ng.transporter.model.formatTripWhen
import ng.transporter.rider.SoftBadge
import ng.transporter.rider.seatLabel
import ng.transporter.ui.AppIcon
import ng.transporter.ui.Art
import ng.transporter.ui.ArtImage
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.ui.Motion
import ng.transporter.ui.SkeletonBlock
import ng.transporter.ui.TArt
import ng.transporter.ui.TColor
import ng.transporter.ui.TMotion
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TTouch
import ng.transporter.ui.TType
import ng.transporter.ui.TextAction
import java.util.Locale

/** The seat as a paper ticket. Its stub holds what matters now: the bank details, then the boarding code. */
@Composable
internal fun Ticket(b: PassengerBooking, stamped: Boolean = false, stub: (@Composable () -> Unit)? = null) {
    val shape = RoundedCornerShape(TRadius.panel)
    Column(Modifier.fillMaxWidth().clip(shape).border(TSize.outline, TColor.skyTint, shape)) {
        Box(Modifier.fillMaxWidth().background(TColor.skyTint)) {
            Column(Modifier.fillMaxWidth().padding(TSpace.md), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.xxs)) {
                    End(b.board.place, formatStopTime(b.board.at), TextAlign.Start, Modifier.weight(1f))
                    ArtImage(Art.vehicle(b.driver.vehicleType), Modifier.width(TSize.rideArtWidth).height(TSize.rideArtHeight))
                    End(b.alight.place, formatStopTime(b.alight.at), TextAlign.End, Modifier.weight(1f))
                }
                Text(
                    listOf(formatTripWhen(b.board.at), seatLabel(b.seats), b.driver.name).filter { it.isNotBlank() }.joinToString("  \u2022  "),
                    style = TText.caption.copy(color = TColor.text), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                )
            }
            if (stamped) Stamp(Modifier.align(Alignment.Center))
        }
        if (stub != null) {
            Tear()
            Column(
                Modifier.fillMaxWidth().background(TColor.background).padding(horizontal = TSpace.md).padding(bottom = TSpace.md),
                verticalArrangement = Arrangement.spacedBy(TSpace.xs),
            ) { stub() }
        }
    }
}

@Composable
private fun End(place: String, time: String, align: TextAlign, modifier: Modifier) {
    Column(modifier) {
        Text(place, style = TText.lead.copy(fontWeight = TType.price.weight), textAlign = align, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
        Text(time, style = TText.caption.copy(color = TColor.text), textAlign = align, modifier = Modifier.fillMaxWidth())
    }
}

/** Sky above, white below, a notch out of each side and dashes between them. */
@Composable
private fun Tear() {
    Box(
        Modifier.fillMaxWidth().height(TSize.ticketNotch).drawBehind {
            val r = size.height / 2
            drawRect(TColor.skyTint, size = Size(size.width, r))
            drawRect(TColor.background, topLeft = Offset(0f, r), size = Size(size.width, r))
            drawCircle(TColor.background, r, Offset(0f, r))
            drawCircle(TColor.background, r, Offset(size.width, r))
            val dash = TSpace.xs.toPx()
            drawLine(
                TColor.disabledEdge, Offset(r + dash, r), Offset(size.width - r - dash, r),
                strokeWidth = TSize.outline.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)),
            )
        },
    )
}

@Composable
private fun Stamp(modifier: Modifier) {
    val reduced = LocalReducedMotion.current
    val down = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) { if (!reduced) down.animateTo(1f, Motion.playful()) }
    val shape = RoundedCornerShape(TRadius.button)
    Text(
        "Paid", style = TText.heading.copy(color = TColor.success),
        modifier = modifier.graphicsLayer {
            val size = TArt.stampFrom + (1f - TArt.stampFrom) * down.value
            scaleX = size
            scaleY = size
            alpha = down.value.coerceIn(0f, 1f)
            rotationZ = TArt.stampTilt
        }.background(TColor.background, shape).border(TSize.stampBorder, TColor.success, shape).padding(horizontal = TSpace.sm),
    )
}

@Composable
internal fun PayStub(s: BookingState, secondsLeft: Long?, outOfTime: Boolean, onRetry: () -> Unit) {
    val payTo = s.payTo
    when {
        outOfTime || s.step == BookingStep.CHECKING -> {
            Looking(outOfTime)
            if (!outOfTime && secondsLeft != null) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Clock(secondsLeft) }
            }
        }
        payTo == null && s.payError != null -> {
            Text(s.payError, style = TText.body.copy(color = TColor.danger))
            TextAction("Try again", onRetry)
        }
        payTo == null -> repeat(2) { SkeletonBlock(Modifier.fillMaxWidth().height(TSize.stepButton), RoundedCornerShape(TRadius.raised)) }
        else -> {
            if (s.step == BookingStep.PART_PAID) {
                Column(
                    Modifier.fillMaxWidth().background(TColor.sunTint, RoundedCornerShape(TRadius.raised)).padding(TSpace.sm)
                        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                ) {
                    Text(
                        "We received ${nairaExact(payTo.receivedKobo)}. ${nairaExact(payTo.missingKobo)} is missing.",
                        style = TText.bodyStrong.copy(color = TColor.noteInk),
                    )
                    Text(
                        "Send the rest before the time runs out, or you get your ${nairaExact(payTo.receivedKobo)} back.",
                        style = TText.caption.copy(color = TColor.noteText),
                    )
                }
            }
            CopyRow("Send exactly", nairaExact(payTo.missingKobo), plainNaira(payTo.missingKobo), "amount")
            CopyRow(
                listOf(payTo.bankName, payTo.accountName).filter { it.isNotBlank() }.joinToString(", "),
                payTo.accountNumber.chunkedAccount(), payTo.accountNumber, "account number",
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(formatPayBy(s.payBy), style = TText.caption, modifier = Modifier.weight(1f))
                if (secondsLeft != null) Clock(secondsLeft)
            }
        }
    }
}

/** Tapping anywhere on the row copies it, ready to paste in a bank app. */
@Composable
private fun CopyRow(label: String, shown: String, copied: String, what: String) {
    val clipboard = LocalClipboardManager.current
    var done by remember(copied) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(TRadius.raised)).background(TColor.surface)
            .clickable(role = Role.Button, onClickLabel = "Copy $what") {
                clipboard.setText(AnnotatedString(copied))
                done = true
            }
            .heightIn(min = TTouch.min).padding(TSpace.sm),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.xs),
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = TText.caption)
            Text(shown, style = TText.price)
        }
        Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            if (done) SoftBadge("Copied", AppIcon.Check, TColor.leafTint, TColor.leafInk)
            else SoftBadge("Copy", null, TColor.skyTint, TColor.primaryDeep)
        }
    }
}

private const val HURRY_SECONDS = 300L

@Composable
private fun Clock(secondsLeft: Long) {
    val hurry = secondsLeft < HURRY_SECONDS
    val minutes = secondsLeft / 60
    // Read out once in whole minutes, not every second.
    val spoken = if (minutes == 0L) "Less than a minute left" else if (minutes == 1L) "1 minute left" else "$minutes minutes left"
    Box(Modifier.clearAndSetSemantics { contentDescription = spoken }) {
        SoftBadge(
            "${clockText(secondsLeft)} left", AppIcon.Clock,
            if (hurry) TColor.dangerTint else TColor.sunTint, if (hurry) TColor.danger else TColor.noteTitle,
        )
    }
}

internal fun clockText(seconds: Long): String {
    val h = seconds / 3600
    val m = seconds % 3600 / 60
    val s = seconds % 60
    return if (h > 0) String.format(Locale.ENGLISH, "%d:%02d:%02d", h, m, s) else String.format(Locale.ENGLISH, "%d:%02d", m, s)
}

/** "0123 456 789": how Nigerian account numbers are easiest to check by eye. */
internal fun String.chunkedAccount(): String =
    if (length == 10) "${substring(0, 4)} ${substring(4, 7)} ${substring(7)}" else this

/** Shows kobo when there are any: a bank transfer has to match to the last one. */
internal fun nairaExact(kobo: Long): String =
    formatNaira(kobo) + if (kobo % 100 == 0L) "" else String.format(Locale.ENGLISH, ".%02d", kobo % 100)

internal fun plainNaira(kobo: Long): String =
    (kobo / 100).toString() + if (kobo % 100 == 0L) "" else String.format(Locale.ENGLISH, ".%02d", kobo % 100)

@Composable
private fun Looking(outOfTime: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = TSpace.sm).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.md),
    ) {
        WaitDots()
        Column(Modifier.weight(1f)) {
            Text("Looking for your transfer", style = TText.bodyStrong)
            Text(
                if (outOfTime) "This takes a moment." else "Most banks take a minute or two. You can leave this screen.",
                style = TText.caption,
            )
        }
    }
}

@Composable
private fun WaitDots() {
    val reduced = LocalReducedMotion.current
    Row(horizontalArrangement = Arrangement.spacedBy(TSpace.xxs)) {
        repeat(3) { i -> if (reduced) Dot { 1f } else BobbingDot(i) }
    }
}

@Composable
private fun BobbingDot(index: Int) {
    val up by rememberInfiniteTransition(label = "waiting").animateFloat(
        0f, 1f,
        infiniteRepeatable(
            tween(TMotion.Duration.leave, easing = Motion.inOutCubic), RepeatMode.Reverse,
            StartOffset(index * TMotion.Duration.fast),
        ),
        label = "dot",
    )
    Dot { up }
}

@Composable
private fun Dot(up: () -> Float) {
    Box(
        Modifier.size(TSize.waitDot).graphicsLayer {
            translationY = (0.5f - up()) * TSpace.xs.toPx()
            alpha = TArt.restingAlpha + (1f - TArt.restingAlpha) * up()
        }.background(TColor.primary, CircleShape),
    )
}

@Composable
internal fun CodeStub(b: PassengerBooking) {
    val code = b.boardingCode.orEmpty()
    Column(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when {
            b.boardedAt != null -> Text("You're on board. Have a good trip.", style = TText.bodyStrong)
            code.isNotBlank() -> {
                Text("Show this when you board", style = TText.caption)
                Text(code.toList().joinToString(" "), style = TText.title.copy(color = TColor.primaryDeep))
            }
            else -> Text("Your boarding code will show here.", style = TText.body)
        }
    }
}

@Composable
internal fun MeetAt(b: PassengerBooking) {
    Row(
        Modifier.fillMaxWidth().background(TColor.surface, RoundedCornerShape(TRadius.panel)).padding(TSpace.sm)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        ArtImage(Art.Station, Modifier.width(TSize.hintArtWidth).height(TSize.hintArtHeight))
        Column(Modifier.weight(1f)) {
            Text("Meet at", style = TText.caption)
            Text(listOf(b.board.name, formatStopTime(b.board.at)).filter { it.isNotBlank() }.joinToString(", "), style = TText.bodyStrong)
            val car = listOf(b.driver.vehicle, b.driver.plateNumber).filter { it.isNotBlank() }.joinToString(", ")
            if (car.isNotBlank()) Text("Look for a $car", style = TText.caption)
        }
    }
}

/** Where the refund really is, from the server's own record. Nothing is sent until they withdraw it. */
@Composable
internal fun RefundNote(b: PassengerBooking, onOpenMoney: () -> Unit) {
    val words = refundWords(b) ?: return
    Column(
        Modifier.fillMaxWidth().background(TColor.leafSurface, RoundedCornerShape(TRadius.tile)).padding(TSpace.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(words, style = TText.bodyStrong.copy(color = TColor.leafInk), textAlign = TextAlign.Center)
        TextAction("Open Refunds and payouts", onOpenMoney)
    }
}

fun refundWords(b: PassengerBooking): String? {
    val kobo = b.refundKobo?.takeIf { it > 0 } ?: return null
    val amount = nairaExact(kobo)
    return when (b.refundStatus) {
        "ready" -> "$amount is yours again. You can withdraw it."
        "requested" -> "We're checking your $amount withdrawal. Then we send it to your bank."
        "queued" -> "$amount is on its way to your bank."
        "sent" -> "$amount was sent to your bank."
        "failed" -> "Your bank hasn't taken the $amount yet. We'll keep trying."
        else -> "$amount is coming back to you."
    }
}

/** Asked, Approved, Paid: a short road with the car parked at the stop it has reached. */
@Composable
internal fun LittleRoad(at: Int) {
    val stops = listOf("Asked" to "Sent", "Approved" to "By the driver", "Paid" to "Seat is yours")
    val reduced = LocalReducedMotion.current
    val arrived = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) { if (!reduced) arrived.animateTo(1f, tween(TMotion.Duration.leave, easing = Motion.outExpo)) }
    Column(
        Modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = "Step ${at + 1} of ${stops.size}: ${stops[at].first}. " +
                stops.drop(at + 1).firstOrNull()?.let { "Next: ${it.first.lowercase()} ${it.second.lowercase()}." }.orEmpty()
        },
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(TSize.roadCarHeight + TSize.roadBarHeight / 2).clipToBounds()) {
            val step = maxWidth / stops.size
            val parked = step * at + (step - TSize.roadCarWidth) / 2
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(TSize.roadBarHeight).background(TColor.road, CircleShape)
                    .drawBehind {
                        val dash = TSpace.sm.toPx()
                        drawLine(
                            TColor.background, Offset(dash, size.height / 2), Offset(size.width - dash, size.height / 2),
                            strokeWidth = TSize.roadLine.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)),
                        )
                    },
            )
            ArtImage(
                Art.SideCar,
                Modifier.offset(x = parked).size(TSize.roadCarWidth, TSize.roadCarHeight)
                    .graphicsLayer { translationX = (arrived.value - 1f) * (parked + TSize.roadCarWidth).toPx() },
            )
        }
        Spacer(Modifier.height(TSpace.xs))
        Row(Modifier.fillMaxWidth()) {
            stops.forEachIndexed { i, (name, note) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(name, style = TText.bodyStrong.copy(color = if (i == at) TColor.primary else TColor.textMuted))
                    Text(note, style = TText.caption, textAlign = TextAlign.Center)
                }
            }
        }
    }
}
