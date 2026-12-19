package cz.jobscout.app.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import cz.jobscout.app.JobScoutApp
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.NetworkDataMode
import cz.jobscout.app.data.model.NotificationMode
import kotlinx.coroutines.CancellationException
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

class JobCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? JobScoutApp ?: return Result.success()
        val repo = app.repository
        return try {
            val activeProfile = repo.getProfileState().activeProfile
            if (activeProfile != null && !activeProfile.backgroundCheckEnabled) {
                val settings = repo.getAppSettings()
                repo.saveAppSettings(
                    settings.copy(
                        lastBackgroundCheckAt = System.currentTimeMillis(),
                        lastBackgroundCheckStatus = "Pozastaveno — hledání „" + activeProfile.name + "“ má vypnutou kontrolu na pozadí"
                    )
                )
                return Result.success()
            }
            val check = repo.runCheckNow(respectWaitDelay = true)
            val settings = repo.getAppSettings()
            val statusMsg = "OK — zkontrolováno " + check.checkedPortals + " portálů" +
                (if (check.checkedDirectCompanies > 0) " + " + check.checkedDirectCompanies + " firem" else "") +
                ", nových shod: " + check.newMatchingCount
            repo.saveAppSettings(
                settings.copy(
                    lastBackgroundCheckAt = System.currentTimeMillis(),
                    lastBackgroundCheckStatus = statusMsg
                )
            )
            if (settings.notificationMode == NotificationMode.IMMEDIATE && check.newMatchingCount > 0) {
                NotificationHelper.showImmediateMatch(applicationContext, check.newMatchingCount)
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            runCatching {
                val settings = repo.getAppSettings()
                repo.saveAppSettings(
                    settings.copy(
                        lastBackgroundCheckAt = System.currentTimeMillis(),
                        lastBackgroundCheckStatus = "Chyba: " + (t.message ?: t::class.simpleName ?: "neznámá").take(80)
                    )
                )
            }
            Result.retry()
        }
    }
}

class DailySummaryWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? JobScoutApp ?: return Result.success()
        val repo = app.repository
        val settings = repo.getAppSettings()
        if (settings.notificationMode == NotificationMode.DAILY_SUMMARY) {
            val unread = repo.countUnreadMatching()
            NotificationHelper.showDailySummary(applicationContext, unread)
            WorkScheduler.scheduleDailySummary(applicationContext, settings)
        }
        return Result.success()
    }
}

object WorkScheduler {
    const val WORK_PERIODIC_CHECK = "jobscout_periodic_check"
    const val WORK_DAILY_SUMMARY = "jobscout_daily_summary"

    fun applySettings(context: Context, settings: AppSettings) {
        schedulePeriodicCheck(context, settings)
        scheduleDailySummary(context, settings)
    }

    /**
     * Battery-first coalesced periodic batch worker (no per-source wake-ups):
     * enforces RequiresBatteryNotLow(true) and NetworkType.UNMETERED when WIFI_ONLY.
     */
    fun schedulePeriodicCheck(context: Context, settings: AppSettings) {
        val requiredNetwork = when (settings.effectiveNetworkMode) {
            NetworkDataMode.WIFI_ONLY -> NetworkType.UNMETERED
            NetworkDataMode.HYBRID, NetworkDataMode.WIFI_AND_MOBILE -> NetworkType.CONNECTED
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(requiredNetwork)
            .setRequiresBatteryNotLow(true)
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

    fun isPeriodicCheckScheduled(context: Context): Boolean =
        readPeriodicCheckSchedule(context).first

    fun readPeriodicCheckSchedule(context: Context): Pair<Boolean, Long?> = runCatching {
        val infos = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(WORK_PERIODIC_CHECK)
            .get(1500, TimeUnit.MILLISECONDS)
        val active = infos.firstOrNull {
            it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING
        }
        val nextMillis = active
            ?.takeIf { it.state == WorkInfo.State.ENQUEUED }
            ?.nextScheduleTimeMillis
            ?.takeIf { it > 0L && it < Long.MAX_VALUE }
        (active != null) to nextMillis
    }.getOrDefault(false to null)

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
