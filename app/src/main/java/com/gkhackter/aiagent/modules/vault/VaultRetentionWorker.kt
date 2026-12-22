package com.gkhackter.aiagent.modules.vault

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.gkhackter.aiagent.core.database.AgentOsDatabase
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Periodic WorkManager sweep that removes expired files from `filesDir/vault/`
 * and their matching `os_vault_media` rows.
 */
class VaultRetentionWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = runCatching {
        val vaultDir = File(applicationContext.filesDir, VaultConstants.VAULT_DIR_NAME)
        val storage = InternalVaultFileStorage(vaultDir)
        val db = AgentOsDatabase.getInstance(applicationContext)
        val repo = RoomVaultMediaRepository(db.vaultDao())
        val vault = PrivateMediaVault(storage, repo)
        vault.sweepExpired()
        Result.success()
    }.getOrElse {
        Result.retry()
    }

    companion object {
        const val UNIQUE_WORK_NAME = "gk_vault_retention_sweep"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<VaultRetentionWorker>(
                repeatInterval = 6L,
                repeatIntervalTimeUnit = TimeUnit.HOURS
            ).build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
