package ng.transporter.rider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class CalendarTest {
    @Test
    fun monthCells_sundayFirstWithLeadingBlanks() {
        // 1 December 2026 is a Tuesday: two blanks (Sunday, Monday) then 1..31.
        val cells = monthCells(YearMonth.of(2026, 12))
        assertEquals(2, cells.indexOf(1))
        assertNull(cells[0])
        assertNull(cells[1])
        assertEquals(31, cells.last())
        assertEquals(33, cells.size)
    }

    @Test
    fun calendarMonths_listsOnlyMonthsWithASelectableDay() {
        // 25 December 2026: the window runs to 23 January 2027.
        assertEquals(
            listOf(YearMonth.of(2026, 12), YearMonth.of(2027, 1)),
            calendarMonths(LocalDate.of(2026, 12, 25)),
        )
        // Early in the month the window fits in one month.
        assertEquals(listOf(YearMonth.of(2026, 12)), calendarMonths(LocalDate.of(2026, 12, 1)))
        // Month end can spill into two more months (Jan 31 + 29 days = Mar 1).
        assertEquals(
            listOf(YearMonth.of(2027, 1), YearMonth.of(2027, 2), YearMonth.of(2027, 3)),
            calendarMonths(LocalDate.of(2027, 1, 31)),
        )
    }

    @Test
    fun searchWindow_isThirtyInclusiveDays() {
        val today = LocalDate.of(2026, 12, 25)
        val window = searchWindow(today)
        assertEquals(today, window.start)
        assertEquals(LocalDate.of(2027, 1, 23), window.endInclusive)
        assertEquals(30L, searchWindow(today).endInclusive.toEpochDay() - window.start.toEpochDay() + 1)
    }
}
