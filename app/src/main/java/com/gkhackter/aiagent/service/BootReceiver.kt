package com.gkhackter.aiagent.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager

/**
 * Complies with Android 15+ BOOT_COMPLETED FGS restrictions by delegating alarm re-registration
 * to WorkManager (RescheduleWorker) instead of launching a restricted Foreground Service at boot.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED
        ) {
            val work = OneTimeWorkRequestBuilder<RescheduleWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "gk_reschedule_alarms",
                ExistingWorkPolicy.REPLACE,
                work
            )
        }
    }
}
