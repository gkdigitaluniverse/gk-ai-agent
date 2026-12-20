package com.gkhackter.aiagent.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.gkhackter.aiagent.GkAiAgentApp
import com.gkhackter.aiagent.agent.RecurrenceCalculator
import com.gkhackter.aiagent.data.RecurrenceType

class RescheduleWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val dao = GkAiAgentApp.instance.database.agentDao()
        // Recover any orphaned RUNNING tasks left behind by a reboot or unexpected kill
        dao.resetOrphanedRunningTasks()

        val enabled = dao.getEnabledSchedules()
        val now = System.currentTimeMillis()

        for (schedule in enabled) {
            val recType = runCatching { RecurrenceType.valueOf(schedule.recurrenceType) }
                .getOrDefault(RecurrenceType.DAILY)
            val triggerMs = if (schedule.nextTriggerEpochMs > now) {
                schedule.nextTriggerEpochMs
            } else {
                RecurrenceCalculator.computeNextTriggerEpochMs(
                    recurrenceType = recType,
                    hour = schedule.triggerHour,
                    minute = schedule.triggerMinute,
                    daysOfWeekMask = schedule.daysOfWeekMask,
                    dayOfMonth = schedule.dayOfMonth,
                    fromEpochMs = now
                )
            }
            val updated = schedule.copy(nextTriggerEpochMs = triggerMs)
            dao.updateSchedule(updated)
            ScheduleAlarmManager.scheduleAlarm(applicationContext, updated)
        }
        return Result.success()
    }
}
