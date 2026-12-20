package com.gkhackter.aiagent.agent

import com.gkhackter.aiagent.data.RecurrenceType
import java.util.Calendar
import java.util.TimeZone

/**
 * Pure Kotlin recurrence calculator supporting ONCE, DAILY, WEEKLY (bitmask), and MONTHLY (clamped to month end).
 */
object RecurrenceCalculator {

    fun computeNextTriggerEpochMs(
        recurrenceType: RecurrenceType,
        hour: Int,
        minute: Int,
        daysOfWeekMask: Int = 0b1111111,
        dayOfMonth: Int = 1,
        fromEpochMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        val base = Calendar.getInstance(timeZone).apply {
            timeInMillis = fromEpochMs
        }
        val candidate = Calendar.getInstance(timeZone).apply {
            timeInMillis = fromEpochMs
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        return when (recurrenceType) {
            RecurrenceType.ONCE, RecurrenceType.DAILY -> {
                if (candidate.timeInMillis <= base.timeInMillis) {
                    candidate.add(Calendar.DAY_OF_YEAR, 1)
                }
                candidate.timeInMillis
            }

            RecurrenceType.WEEKLY -> {
                val safeMask = if (daysOfWeekMask and 0b1111111 == 0) 0b1111111 else daysOfWeekMask
                for (offsetDays in 0..7) {
                    val probe = (candidate.clone() as Calendar).apply {
                        add(Calendar.DAY_OF_YEAR, offsetDays)
                    }
                    // Calendar.SUNDAY == 1 -> bit 0
                    val bit = 1 shl (probe.get(Calendar.DAY_OF_WEEK) - 1)
                    if ((safeMask and bit) != 0 && probe.timeInMillis > base.timeInMillis) {
                        return probe.timeInMillis
                    }
                }
                candidate.add(Calendar.DAY_OF_YEAR, 7)
                candidate.timeInMillis
            }

            RecurrenceType.MONTHLY -> {
                val desiredDay = dayOfMonth.coerceIn(1, 31)
                val probe = (candidate.clone() as Calendar)
                val maxThisMonth = probe.getActualMaximum(Calendar.DAY_OF_MONTH)
                probe.set(Calendar.DAY_OF_MONTH, desiredDay.coerceAtMost(maxThisMonth))
                if (probe.timeInMillis <= base.timeInMillis) {
                    probe.set(Calendar.DAY_OF_MONTH, 1)
                    probe.add(Calendar.MONTH, 1)
                    val maxNextMonth = probe.getActualMaximum(Calendar.DAY_OF_MONTH)
                    probe.set(Calendar.DAY_OF_MONTH, desiredDay.coerceAtMost(maxNextMonth))
                }
                probe.timeInMillis
            }
        }
    }
}
