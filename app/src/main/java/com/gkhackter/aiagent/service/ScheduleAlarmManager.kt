package com.gkhackter.aiagent.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.gkhackter.aiagent.data.ScheduleEntity

/**
 * Exact clock scheduler using AlarmManager.setExactAndAllowWhileIdle() for Doze-proof triggers.
 */
object ScheduleAlarmManager {

    fun canScheduleExactAlarms(context: Context): Boolean {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun scheduleAlarm(context: Context, schedule: ScheduleEntity): Boolean {
        if (!schedule.isEnabled) return false
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ScheduleAlarmReceiver::class.java).apply {
            putExtra(EXTRA_SCHEDULE_ID, schedule.scheduleId)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            schedule.scheduleId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return try {
            if (canScheduleExactAlarms(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, schedule.nextTriggerEpochMs, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, schedule.nextTriggerEpochMs, pi)
            }
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun cancelAlarm(context: Context, scheduleId: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ScheduleAlarmReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            scheduleId.toInt(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            am.cancel(pi)
        }
    }

    const val EXTRA_SCHEDULE_ID = "extra_schedule_id"
}
