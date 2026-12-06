package com.twisthelper.app.worker

import android.content.Context
import androidx.work.*
import com.twisthelper.app.data.api.TwistApiClient
import com.twisthelper.app.data.local.SessionManager
import com.twisthelper.app.data.model.TaskRunStatus
import com.twisthelper.app.util.NotificationHelper
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

class DailyAutoClaimWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        private const val UNIQUE_WORK_NAME = "twist_daily_5am_autoclaim"

        fun scheduleNext5Am(context: Context) {
            val sm = SessionManager(context)
            if (!sm.getSettings().autoClaimEnabled) {
                WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
                return
            }

            val cairoZone = ZoneId.of("Africa/Cairo")
            val now = ZonedDateTime.now(cairoZone)
            var nextRun = now.withHour(5).withMinute(0).withSecond(0).withNano(0)
            if (!nextRun.isAfter(now)) {
                nextRun = nextRun.plusDays(1)
            }
            val delayMillis = Duration.between(now, nextRun).toMillis().coerceAtLeast(1000L)

            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<DailyAutoClaimWorker>()
                .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }

    override suspend fun doWork(): Result {
        val sm = SessionManager(applicationContext)
        val settings = sm.getSettings()
        if (!settings.autoClaimEnabled) return Result.success()

        val lang = settings.language
        val accounts = sm.getAccounts()
        if (accounts.isEmpty()) {
            scheduleNext5Am(applicationContext)
            return Result.success()
        }

        var totalDone = 0
        var totalCoins = 0

        for (acc in accounts) {
            val achRes = TwistApiClient.withValidSession(acc, sm) { TwistApiClient.getAchievements(it, lang) }
            val ach = achRes.data ?: continue
            val pending = (ach.dailyMusic + ach.dailyMore).filter { !it.rewarded && !it.locked }

            for (q in pending) {
                val r = TwistApiClient.withValidSession(acc, sm) {
                    TwistApiClient.completeSingleTask(q.id, it, lang)
                }
                if (r.data == TaskRunStatus.COMPLETED) {
                    totalDone++
                    totalCoins += q.coins
                }
                delay(1200)
            }
        }

        val today = ZonedDateTime.now(ZoneId.of("Africa/Cairo")).toLocalDate().toString()
        sm.updateSettings { it.copy(lastAutoClaimDate = today) }

        val title = if (lang == "ar") "✅ اكتملت المهمات التلقائية (5:00 ص)" else "✅ 5:00 AM Auto-Claim Finished"
        val body = if (lang == "ar") {
            "تم تنفيذ $totalDone مهمة وكسب +$totalCoins كوينز"
        } else {
            "Completed $totalDone daily quests (+$totalCoins coins earned)"
        }
        NotificationHelper.showAlert(applicationContext, NotificationHelper.CHANNEL_AUTOCLAIM, 3001, title, body)

        scheduleNext5Am(applicationContext)
        return Result.success()
    }
}
