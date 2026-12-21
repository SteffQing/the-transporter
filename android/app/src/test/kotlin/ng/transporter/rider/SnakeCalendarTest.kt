package ng.transporter.rider

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.ui.TransporterTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SnakeCalendarTest {
    @get:Rule
    val compose = createComposeRule()

    private val today = LocalDate.of(2026, 12, 21)

    private fun assertSpot(column: Float, row: Float, spot: DaySpot?) {
        assertNotNull(spot)
        assertEquals(column, spot!!.column, 0.001f)
        assertEquals(row, spot.row, 0.001f)
    }

    @Test
    fun atRest_tenDaysFillTwoRows() {
        for (offset in listOf(0f, 7f, 20f)) {
            val first = offset.toInt()
            for (place in 0..9) {
                val spot = daySpot(first + place, offset)
                assertSpot((place % 5).toFloat(), (place / 5).toFloat(), spot)
                assertEquals(1f, spot!!.scale, 0.001f)
                assertEquals(1f, spot.alpha, 0.001f)
            }
            assertNull(daySpot(first - 1, offset))
            assertNull(daySpot(first + 10, offset))
        }
    }

    @Test
    fun midTravel_theHeadLeads_theTailLags_andOneDayPassesBetweenTheRows() {
        val moved = (0..9).filter { it != 5 }.map { place -> place % 5 - daySpot(place, 0.4f)!!.column }
        assertEquals("each day has moved no further than the one before it", moved.sortedDescending(), moved)
        assertTrue(moved.first() > moved.last())
        val between = daySpot(5, 0.5f)!!
        assertTrue(between.row > 0f && between.row < 1f)
        assertTrue(between.column > 0f && between.column < 4f)
        assertTrue("it shrinks to fit the gap", between.scale < 0.6f)
        assertTrue(daySpot(0, 0.4f)!!.alpha < 1f)
        assertNotNull("the eleventh day is coming in", daySpot(10, 0.9f))
    }

    @Test
    fun endOfAStep_joinsTheNextRestExactly() {
        for (day in 1..10) {
            val before = daySpot(day, 0.9999f)!!
            val rest = daySpot(day, 1f)!!
            assertEquals(rest.column, before.column, 0.01f)
            assertEquals(rest.row, before.row, 0.01f)
            assertEquals(rest.scale, before.scale, 0.01f)
            assertEquals(rest.alpha, before.alpha, 0.01f)
        }
    }

    @Test
    fun reverse_retracesTheSamePath() {
        // Only the offset decides, so going back passes through the same spots.
        val steps = (0..40).map { it / 20f }
        val there = steps.map { offset -> (0..12).map { daySpot(it, offset) } }
        val back = steps.reversed().map { offset -> (0..12).map { daySpot(it, offset) } }.reversed()
        assertEquals(there, back)
        // And no day ever jumps: a small step is a small movement.
        for (day in 1..9) {
            for (i in 0 until 200) {
                val a = daySpot(day, i / 200f)!!
                val b = daySpot(day, (i + 1) / 200f)!!
                assertTrue("day $day at $i", kotlin.math.abs(a.column - b.column) < 0.2f && kotlin.math.abs(a.row - b.row) < 0.2f)
            }
        }
    }

    @Test
    fun reducedMotion_slidesPlainly() {
        for (place in listOf(0, 3, 6, 9)) {
            val spot = daySpot(place, 0.4f, calm = true)!!
            assertEquals(place % 5 - 0.4f, spot.column, 0.001f)
            assertEquals((place / 5).toFloat(), spot.row, 0.001f)
        }
        // The turning day never travels diagonally: it leaves one row and enters the other.
        assertEquals(1f, daySpot(5, 0.3f, calm = true)!!.row, 0.001f)
        assertEquals(0f, daySpot(5, 0.7f, calm = true)!!.row, 0.001f)
    }

    @Test
    fun title_namesBothMonthsWhenTheDaysCrossOver() {
        assertEquals("December 2026", calendarTitle(today, today.plusDays(9)))
        assertEquals("December to January 2027", calendarTitle(today.plusDays(5), today.plusDays(14)))
    }

    private fun spoken(day: Int) = today.plusDays(day.toLong()).format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH))

    private fun render(selected: Int = 1, reduced: Boolean = false, onSelect: (LocalDate) -> Unit = {}) {
        compose.setContent {
            TransporterTheme {
                CompositionLocalProvider(LocalReducedMotion provides reduced) {
                    SnakeCalendar(today.plusDays(selected.toLong()), today, onSelect)
                }
            }
        }
    }

    @Test
    fun everyDayCanBeReachedAndPicked() {
        val picked = mutableListOf<LocalDate>()
        render { picked += it }
        for (day in 0 until 30) {
            if (day >= 10 && day % 5 == 0) {
                compose.onNodeWithContentDescription("Later days").performClick()
                compose.waitForIdle()
            }
            compose.onNodeWithContentDescription(spoken(day)).performClick()
        }
        assertEquals((0L until 30L).map { today.plusDays(it) }, picked)
        compose.onNodeWithContentDescription("Later days").assertIsNotEnabled()
    }

    @Test
    fun swiping_movesTheDays_andBackAgain() {
        render()
        compose.onNodeWithContentDescription("Earlier days").assertIsNotEnabled()
        compose.onNodeWithTag("calendar_days").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onNodeWithContentDescription(spoken(0)).assertDoesNotExist()
        compose.onNodeWithTag("calendar_days").performTouchInput { swipeRight() }
        compose.waitForIdle()
        compose.onNodeWithContentDescription(spoken(0)).assertExists()
    }

    @Test
    fun opensWithTheChosenDayInView_evenWithReducedMotion() {
        render(selected = 25, reduced = true)
        compose.onNodeWithContentDescription(spoken(25)).assertExists()
        compose.onNodeWithContentDescription(spoken(0)).assertDoesNotExist()
        compose.onNodeWithText("Swipe for more days, up to 30 ahead").assertExists()
    }
}
