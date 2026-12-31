package com.jlees.mibudget.cloud

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.jlees.mibudget.MiApp
import com.jlees.mibudget.data.AutoBackupFrequency
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Periodic automatic cloud backup to connected Google Drive and/or OneDrive accounts.
 * Uses Android's built-in JobScheduler (zero extra dependencies) and follows MoneyMap's
 * convention of NOT setting a network-type constraint (since ACCESS_NETWORK_STATE is removed).
 */
class CloudAutoBackupJob : JobService() {
    private val works = ConcurrentHashMap<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        val container = (application as MiApp).container
        works[params.jobId] = container.appScope.launch {
            try {
                val freq = container.settings.current().autoCloudBackup
                if (freq == AutoBackupFrequency.OFF) return@launch
                if (container.cloudBackup.isGoogleConnected()) {
                    runCatching { container.cloudBackup.backupNow(CloudProvider.GOOGLE_DRIVE) }
                }
                if (container.cloudBackup.isOneDriveConnected()) {
                    runCatching { container.cloudBackup.backupNow(CloudProvider.ONE_DRIVE) }
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                works.remove(params.jobId)
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        works.remove(params.jobId)?.cancel()
        return true
    }

    companion object {
        private const val JOB_ID = 4201

        fun schedule(context: Context, frequency: AutoBackupFrequency) {
            runCatching {
                val js = context.getSystemService(JobScheduler::class.java) ?: return
                if (frequency == AutoBackupFrequency.OFF) {
                    js.cancel(JOB_ID)
                    return
                }
                val intervalMs = when (frequency) {
                    AutoBackupFrequency.DAILY -> TimeUnit.HOURS.toMillis(24)
                    AutoBackupFrequency.WEEKLY -> TimeUnit.DAYS.toMillis(7)
                    AutoBackupFrequency.OFF -> return
                }
                val flexMs = when (frequency) {
                    AutoBackupFrequency.DAILY -> TimeUnit.HOURS.toMillis(2)
                    AutoBackupFrequency.WEEKLY -> TimeUnit.HOURS.toMillis(6)
                    AutoBackupFrequency.OFF -> return
                }
                js.schedule(
                    JobInfo.Builder(JOB_ID, ComponentName(context, CloudAutoBackupJob::class.java))
                        .setPeriodic(intervalMs, flexMs)
                        .build()
                )
            }
        }
    }
}
