package ng.transporter.rider

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ng.transporter.ui.AppIcon
import ng.transporter.ui.CircleIconButton
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TType
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The months the calendar can page through: those with at least one selectable day. */
fun calendarMonths(today: LocalDate): List<YearMonth> {
    val last = searchWindow(today).endInclusive
    val out = mutableListOf<YearMonth>()
    var m = YearMonth.from(today)
    val end = YearMonth.from(last)
    while (!m.isAfter(end)) {
        out += m
        m = m.plusMonths(1)
    }
    return out
}

/** Day cells of [month], Sunday first: leading nulls, then 1..lengthOfMonth. */
fun monthCells(month: YearMonth): List<Int?> {
    val lead = month.atDay(1).dayOfWeek.value % 7 // Monday=1..Sunday=7 -> Sunday=0
    return List(lead) { null } + (1..month.lengthOfMonth()).toList()
}

private val WEEKDAYS = listOf("Su", "Mo", "Tu", "We", "Th", "Fr", "Sa")

/**
 * shadcn-style calendar attached to the Date field: only the next 30 days are
 * selectable, and the month can be paged when the window crosses into the
 * next month (today the 25th → next month's days up to the 23rd).
 */
@Composable
fun CalendarPanel(
    selected: LocalDate,
    today: LocalDate,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val window = remember(today) { searchWindow(today) }
    val months = remember(today) { calendarMonths(today) }
    var shown by rememberSaveable { mutableStateOf(YearMonth.from(selected)) }
    if (shown.isBefore(months.first())) shown = months.first()
    if (shown.isAfter(months.last())) shown = months.last()
    val title = shown.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH))
    val idx = months.indexOf(shown)
    val cells = remember(shown) { monthCells(shown) }

    Column(
        modifier.fillMaxWidth()
            .background(TColor.surface, RoundedCornerShape(TRadius.card))
            .border(1.dp, TColor.border, RoundedCornerShape(TRadius.card))
            .padding(TSpace.sm),
        verticalArrangement = Arrangement.spacedBy(TSpace.xs),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = TText.bodyStrong, modifier = Modifier.weight(1f))
            CircleIconButton(
                icon = AppIcon.ChevronLeft,
                contentDescription = "Previous month",
                onClick = { shown = months[(idx - 1).coerceAtLeast(0)] },
                enabled = idx > 0,
            )
            Spacer(Modifier.width(TSpace.xs))
            CircleIconButton(
                icon = AppIcon.ChevronRight,
                contentDescription = "Next month",
                onClick = { shown = months[(idx + 1).coerceAtMost(months.lastIndex)] },
                enabled = idx < months.lastIndex,
            )
        }
        Row(Modifier.fillMaxWidth()) {
            WEEKDAYS.forEach { day ->
                Text(day, style = TText.caption, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(TSpace.xs / 2)) {
            cells.chunked(7).forEach { week ->
                Row(Modifier.fillMaxWidth()) {
                    week.forEach { day ->
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            if (day != null) {
                                val date = shown.atDay(day)
                                val enabled = date in window
                                val isSelected = date == selected
                                val isToday = date == today
                                Box(
                                    Modifier.size(TSpace.xl + TSpace.xs)
                                        .clip(CircleShape)
                                        .background(if (isSelected) TColor.primary else Color.Transparent)
                                        .then(
                                            if (isToday && !isSelected) Modifier.border(1.dp, TColor.primary, CircleShape)
                                            else Modifier,
                                        )
                                        .clickable(enabled = enabled) { onSelect(date) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        day.toString(),
                                        style = TText.caption.copy(
                                            color = when {
                                                isSelected -> TColor.onPrimary
                                                !enabled -> TColor.textMuted.copy(alpha = 0.4f)
                                                else -> TColor.text
                                            },
                                            fontWeight = TType.bodyStrong.weight,
                                        ),
                                    )
                                }
                            } else {
                                Spacer(Modifier.size(TSpace.xl + TSpace.xs))
                            }
                        }
                    }
                }
            }
        }
    }
}
