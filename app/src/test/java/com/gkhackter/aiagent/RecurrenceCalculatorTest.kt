package com.gkhackter.aiagent

import com.gkhackter.aiagent.agent.RecurrenceCalculator
import com.gkhackter.aiagent.data.RecurrenceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class RecurrenceCalculatorTest {

    @Test
    fun dailyMovesToNextDayWhenTimePassed() {
        val tz = TimeZone.getTimeZone("Asia/Kolkata")
        val now = Calendar.getInstance(tz).apply {
            set(2026, Calendar.DECEMBER, 20, 9, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val next = RecurrenceCalculator.computeNextTriggerEpochMs(
            recurrenceType = RecurrenceType.DAILY,
            hour = 7,
            minute = 0,
            fromEpochMs = now,
            timeZone = tz
        )
        val cal = Calendar.getInstance(tz).apply { timeInMillis = next }
        assertEquals(21, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(7, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(Calendar.MINUTE))
    }

    @Test
    fun monthlyClampsDay31ToFeb28InNonLeapYear() {
        val tz = TimeZone.getTimeZone("Asia/Kolkata")
        val now = Calendar.getInstance(tz).apply {
            set(2027, Calendar.JANUARY, 31, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val next = RecurrenceCalculator.computeNextTriggerEpochMs(
            recurrenceType = RecurrenceType.MONTHLY,
            hour = 8,
            minute = 15,
            dayOfMonth = 31,
            fromEpochMs = now,
            timeZone = tz
        )
        val cal = Calendar.getInstance(tz).apply { timeInMillis = next }
        assertEquals(Calendar.FEBRUARY, cal.get(Calendar.MONTH))
        assertEquals(28, cal.get(Calendar.DAY_OF_MONTH))
        assertTrue(next > now)
    }

    @Test
    fun weeklyPicksNextTuesdayBitmask() {
        val tz = TimeZone.getTimeZone("Asia/Kolkata")
        // Dec 20, 2026 is Sunday
        val sunday = Calendar.getInstance(tz).apply {
            set(2026, Calendar.DECEMBER, 20, 9, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        // Tuesday = bit 2 (1 shl (Calendar.TUESDAY - 1)) = 4
        val next = RecurrenceCalculator.computeNextTriggerEpochMs(
            recurrenceType = RecurrenceType.WEEKLY,
            hour = 14,
            minute = 30,
            daysOfWeekMask = 4,
            fromEpochMs = sunday,
            timeZone = tz
        )
        val cal = Calendar.getInstance(tz).apply { timeInMillis = next }
        assertEquals(Calendar.TUESDAY, cal.get(Calendar.DAY_OF_WEEK))
        assertEquals(22, cal.get(Calendar.DAY_OF_MONTH))
    }
}
