package cz.jobscout.app.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import cz.jobscout.app.data.JobScoutRepository
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.NotificationMode
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

class JobCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repo = JobScoutRepository(applicationContext)
        return try {
            val settings = repo.getAppSettings()
            val result = repo.runCheckNow(respectWaitDelay = true)
            if (settings.notificationMode == NotificationMode.IMMEDIATE && result.newMatchingCount > 0) {
                NotificationHelper.showImmediateMatch(applicationContext, result.newMatchingCount)
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

class DailySummaryWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repo = JobScoutRepository(applicationContext)
        val settings = repo.getAppSettings()
        if (settings.notificationMode == NotificationMode.DAILY_SUMMARY) {
            val unread = repo.countUnreadMatching()
            if (unread > 0) {
                NotificationHelper.showDailySummary(applicationContext, unread)
            }
            WorkScheduler.scheduleDailySummary(applicationContext, settings)
        }
        return Result.success()
    }
}

object WorkScheduler {
    private const val WORK_PERIODIC_CHECK = "jobscout_periodic_check"
    private const val WORK_DAILY_SUMMARY = "jobscout_daily_summary"

    fun applySettings(context: Context, settings: AppSettings) {
        schedulePeriodicCheck(context, settings)
        scheduleDailySummary(context, settings)
    }

    fun schedulePeriodicCheck(context: Context, settings: AppSettings) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(
                if (settings.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
            )
            .build()

        val intervalHours = settings.checkIntervalHours.toLong().coerceAtLeast(1L)
        val request = PeriodicWorkRequestBuilder<JobCheckWorker>(intervalHours, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_PERIODIC_CHECK,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun scheduleDailySummary(context: Context, settings: AppSettings) {
        val wm = WorkManager.getInstance(context)
        if (settings.notificationMode != NotificationMode.DAILY_SUMMARY) {
            wm.cancelUniqueWork(WORK_DAILY_SUMMARY)
            return
        }

        val now = LocalDateTime.now()
        var target = now.withHour(settings.dailySummaryHour)
            .withMinute(settings.dailySummaryMinute)
            .withSecond(0)
            .withNano(0)
        if (!target.isAfter(now)) {
            target = target.plusDays(1)
        }
        val delayMs = Duration.between(now, target).toMillis().coerceAtLeast(60_000L)

        val request = OneTimeWorkRequestBuilder<DailySummaryWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .build()

        wm.enqueueUniqueWork(
            WORK_DAILY_SUMMARY,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }
}
