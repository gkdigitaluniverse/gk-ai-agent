package com.gkhackter.aiagent.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.gkhackter.aiagent.GkAiAgentApp
import com.gkhackter.aiagent.agent.RecurrenceCalculator
import com.gkhackter.aiagent.data.RecurrenceType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Receives exact alarm triggers, immediately computes & registers the next recurring alarm
 * (for DAILY/WEEKLY/MONTHLY), and hands the task off to the Non-Preemptive FIFO queue
 * with scheduleId and modeType preserved.
 */
class ScheduleAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val scheduleId = intent.getLongExtra(ScheduleAlarmManager.EXTRA_SCHEDULE_ID, -1L)
        if (scheduleId <= 0L) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dao = GkAiAgentApp.instance.database.agentDao()
                val schedule = dao.getScheduleById(scheduleId) ?: return@launch
                if (!schedule.isEnabled) return@launch

                val recType = runCatching { RecurrenceType.valueOf(schedule.recurrenceType) }
                    .getOrDefault(RecurrenceType.ONCE)

                if (recType == RecurrenceType.ONCE) {
                    dao.updateSchedule(schedule.copy(isEnabled = false))
                } else {
                    val nextEpoch = RecurrenceCalculator.computeNextTriggerEpochMs(
                        recurrenceType = recType,
                        hour = schedule.triggerHour,
                        minute = schedule.triggerMinute,
                        daysOfWeekMask = schedule.daysOfWeekMask,
                        dayOfMonth = schedule.dayOfMonth,
                        fromEpochMs = System.currentTimeMillis() + 60_000L
                    )
                    val updated = schedule.copy(nextTriggerEpochMs = nextEpoch)
                    dao.updateSchedule(updated)
                    ScheduleAlarmManager.scheduleAlarm(context, updated)
                }

                AgentForegroundService.enqueueTask(
                    context = context,
                    title = schedule.title,
                    prompt = schedule.promptText,
                    maxMinutes = schedule.maxDurationMinutes,
                    scheduleId = schedule.scheduleId,
                    modeType = schedule.modeType
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}
