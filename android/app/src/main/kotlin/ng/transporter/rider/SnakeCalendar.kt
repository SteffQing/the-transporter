package ng.transporter.rider

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import ng.transporter.ui.AppIcon
import ng.transporter.ui.CircleIconButton
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.ui.Motion
import ng.transporter.ui.TColor
import ng.transporter.ui.TMotion
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TType
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Days in one row; two rows show ten days at a time. */
const val DAYS_PER_ROW = 5
private const val DAYS_SHOWN = DAYS_PER_ROW * 2

/** Where a day is drawn: columns and rows from the top left, its size and how visible it is. */
data class DaySpot(val column: Float, val row: Float, val scale: Float, val alpha: Float)

// How far the tail of the snake trails its head.
private const val LAG = 1.6f

private fun ease(t: Float) = t * t * (3 - 2 * t)
private fun unit(t: Float) = t.coerceIn(0f, 1f)

/**
 * Where [day] sits when the calendar has travelled [offset] days. The days form
 * one line, top row then bottom row; as it moves, each follows the one before,
 * and the bottom-left day slips between the rows to the top right. It depends
 * on the offset alone, so dragging back plays the same movement backwards.
 * [calm] (reduced motion) slides both rows sideways instead. Null when the day
 * is out of sight.
 */
fun daySpot(day: Int, offset: Float, calm: Boolean = false): DaySpot? {
    val first = floor(offset + 1e-4f).toInt()
    val travelled = (offset - first).coerceAtLeast(0f)
    val place = day - first
    if (place < 0 || place > DAYS_SHOWN || (place == DAYS_SHOWN && travelled == 0f)) return null
    val t = if (calm) travelled else ease(unit(travelled * (1 + LAG) - LAG * place / DAYS_SHOWN))
    if (place == DAYS_PER_ROW) {
        if (calm) {
            // Leaves at the bottom left, then arrives at the top right.
            return if (t < 0.5f) DaySpot(-t, 1f, 1f, 1 - 2 * t) else DaySpot(DAYS_PER_ROW - t, 0f, 1f, 2 * t - 1)
        }
        val row = 1 - 0.5f * ease(unit(t / 0.28f)) - 0.5f * ease(unit((t - 0.72f) / 0.28f))
        val squeeze = min(1f, sin(PI.toFloat() * t) * 1.8f)
        return DaySpot((DAYS_PER_ROW - 1) * ease(unit((t - 0.06f) / 0.88f)), row, 1 - 0.52f * squeeze, 1f)
    }
    val onTop = place < DAYS_PER_ROW
    val column = (if (onTop) place else place - DAYS_PER_ROW).toFloat()
    val row = if (onTop) 0f else 1f
    val sway = if (calm) 0f else sin(PI.toFloat() * t) * (if (onTop) -0.07f else 0.07f)
    val seen = when (place) { 0 -> 1 - t; DAYS_SHOWN -> t; else -> 1f }
    return DaySpot(column - t, row + sway, 0.5f + 0.5f * seen, seen)
}

/** "December 2026", or "December to January 2027" when the days shown cross a month. */
fun calendarTitle(first: LocalDate, last: LocalDate): String {
    val full = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
    return if (YearMonth.from(first) == YearMonth.from(last)) first.format(full)
    else first.format(DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH)) + " to " + last.format(full)
}

/** The Date sheet: thirty days on two rows that crawl along like a snake. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarSheet(selected: LocalDate, today: LocalDate, onSelect: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = TColor.background,
        shape = RoundedCornerShape(topStart = TRadius.sheet, topEnd = TRadius.sheet),
    ) {
        SnakeCalendar(selected, today, onSelect, Modifier.padding(horizontal = TSpace.md).padding(bottom = TSpace.xl))
    }
}

@Composable
fun SnakeCalendar(selected: LocalDate, today: LocalDate, onSelect: (LocalDate) -> Unit, modifier: Modifier = Modifier) {
    val calm = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val end = (SEARCH_WINDOW_DAYS.toInt() - DAYS_SHOWN).toFloat()
    val offset = remember {
        Animatable((ChronoUnit.DAYS.between(today, selected) - 7).toFloat().coerceIn(0f, end)).apply { updateBounds(0f, end) }
    }
    fun travelTo(target: Float) = scope.launch {
        val to = target.roundToInt().toFloat().coerceIn(0f, end)
        val days = abs(to - offset.value)
        offset.animateTo(
            to,
            tween(
                if (calm) TMotion.Duration.reduced else TMotion.Duration.base + (TMotion.Duration.dayStep * days).roundToInt(),
                easing = Motion.standard,
            ),
        )
    }
    val nearest by remember { derivedStateOf { offset.value.roundToInt() } }
    val first by remember { derivedStateOf { floor(offset.value + 1e-4f).toInt() } }
    // While moving there is an eleventh day: the one coming in.
    val last by remember {
        derivedStateOf { min(first + if (offset.value - first > 1e-4f) DAYS_SHOWN else DAYS_SHOWN - 1, SEARCH_WINDOW_DAYS.toInt() - 1) }
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CircleIconButton(AppIcon.ChevronLeft, "Earlier days", onClick = { travelTo(offset.targetValue - DAYS_PER_ROW) }, enabled = nearest > 0)
            Text(
                calendarTitle(today.plusDays(nearest.toLong()), today.plusDays(nearest + DAYS_SHOWN - 1L)),
                style = TText.bodyStrong,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            CircleIconButton(AppIcon.ChevronRight, "Later days", onClick = { travelTo(offset.targetValue + DAYS_PER_ROW) }, enabled = nearest < end.toInt())
        }
        BoxWithConstraints(
            Modifier.fillMaxWidth().height(TSize.dayRowPitch + TSize.dayHeight).clipToBounds().testTag("calendar_days"),
        ) {
            val cell = maxWidth / DAYS_PER_ROW
            val cellPx = with(LocalDensity.current) { cell.toPx() }
            val pitchPx = with(LocalDensity.current) { TSize.dayRowPitch.toPx() }
            val drag = rememberDraggableState { delta -> scope.launch { offset.snapTo((offset.value - delta / cellPx).coerceIn(0f, end)) } }
            Box(
                Modifier.fillMaxSize()
                    .draggable(
                        drag, Orientation.Horizontal,
                        onDragStopped = { velocity -> travelTo(offset.value - velocity / cellPx * FLING_SECONDS) },
                    )
                    .semantics {
                        isTraversalGroup = true
                        horizontalScrollAxisRange = ScrollAxisRange(value = { offset.value }, maxValue = { end })
                        // TalkBack's scroll gesture moves a row at a time.
                        scrollBy { x, _ -> travelTo(offset.targetValue + if (x > 0) DAYS_PER_ROW else -DAYS_PER_ROW); true }
                    },
            ) {
                for (day in first..last) {
                    key(day) {
                        DayCell(
                            date = today.plusDays(day.toLong()),
                            isToday = day == 0,
                            selected = today.plusDays(day.toLong()) == selected,
                            // The one still sliding in from the edge isn't there yet for TalkBack or a tap.
                            reachable = day < first + DAYS_SHOWN,
                            order = day.toFloat(),
                            onPick = { onSelect(today.plusDays(day.toLong())) },
                            modifier = Modifier.width(cell).height(TSize.dayHeight)
                                .zIndex(if (day == first + DAYS_PER_ROW) 1f else 0f)
                                .graphicsLayer {
                                    val spot = daySpot(day, offset.value, calm)
                                    alpha = spot?.alpha ?: 0f
                                    if (spot != null) {
                                        translationX = spot.column * cellPx
                                        translationY = spot.row * pitchPx
                                        scaleX = spot.scale
                                        scaleY = spot.scale
                                    }
                                },
                        )
                    }
                }
            }
        }
        Text(
            "Swipe for more days, up to $SEARCH_WINDOW_DAYS ahead",
            style = TText.caption,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// How far a flick carries: the distance it would cover in this long.
private const val FLING_SECONDS = 0.18f

private val spoken = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)
private val weekday = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)
private val month = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)

@Composable
private fun DayCell(
    date: LocalDate,
    isToday: Boolean,
    selected: Boolean,
    reachable: Boolean,
    order: Float,
    onPick: () -> Unit,
    modifier: Modifier,
) {
    val ink = if (selected) TColor.onPrimary else TColor.text
    Column(
        modifier.padding(horizontal = TSpace.xxs)
            .clip(RoundedCornerShape(TRadius.raised))
            .background(if (selected) TColor.primary else TColor.primaryTint)
            .clickable(enabled = reachable, onClick = onPick)
            .clearAndSetSemantics {
                if (reachable) {
                    contentDescription = date.format(spoken)
                    this.selected = selected
                    traversalIndex = order
                    onClick { onPick(); true }
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            when { isToday -> "Today"; date.dayOfMonth == 1 -> date.format(month); else -> date.format(weekday) },
            style = TText.caption.copy(color = ink),
            maxLines = 1,
        )
        Text("${date.dayOfMonth}", style = TText.lead.copy(color = ink, fontWeight = TType.price.weight), maxLines = 1)
    }
}
