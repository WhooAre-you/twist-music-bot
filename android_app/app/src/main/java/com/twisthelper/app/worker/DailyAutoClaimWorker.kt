package com.twisthelper.app.worker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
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

class AutoClaimAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            DailyAutoClaimWorker.scheduleNext5Am(context, forceReplace = true)
            DailyAutoClaimWorker.catchUpIfMissedToday(context)
        } else {
            DailyAutoClaimWorker.runNow(context)
            DailyAutoClaimWorker.scheduleNext5Am(context, forceReplace = true)
        }
    }
}

class DailyAutoClaimWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        private const val UNIQUE_WORK_NAME = "twist_daily_2am_autoclaim"
        private const val UNIQUE_RUN_NOW_NAME = "twist_daily_2am_autoclaim_now"
        private const val ALARM_ACTION = "com.twisthelper.app.ACTION_DAILY_AUTOCLAIM"
        private val CAIRO_ZONE = ZoneId.of("Africa/Cairo")

        fun scheduleNext5Am(context: Context, forceReplace: Boolean = false) {
            val sm = SessionManager(context)
            if (!sm.getSettings().autoClaimEnabled) {
                WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
                cancelAlarm(context)
                return
            }

            val now = ZonedDateTime.now(CAIRO_ZONE)
            var nextRun = now.withHour(2).withMinute(5).withSecond(0).withNano(0)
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
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                if (forceReplace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                request
            )

            scheduleAlarm(context, nextRun.toInstant().toEpochMilli())
        }

        fun runNow(context: Context) {
            val sm = SessionManager(context)
            if (!sm.getSettings().autoClaimEnabled) return
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<DailyAutoClaimWorker>()
                .setConstraints(constraints)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_RUN_NOW_NAME,
                ExistingWorkPolicy.KEEP,
                request
            )
        }

        fun catchUpIfMissedToday(context: Context) {
            val sm = SessionManager(context)
            val settings = sm.getSettings()
            if (!settings.autoClaimEnabled || sm.getAccounts().isEmpty()) return
            val now = ZonedDateTime.now(CAIRO_ZONE)
            val today = now.toLocalDate().toString()
            val pastScheduledTime = now.hour > 2 || (now.hour == 2 && now.minute >= 5)
            if (pastScheduledTime && settings.lastAutoClaimDate != today) {
                runNow(context)
            }
        }

        private fun scheduleAlarm(context: Context, triggerAtMillis: Long) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = alarmPendingIntent(context)
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
        }

        private fun cancelAlarm(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            am.cancel(alarmPendingIntent(context))
        }

        private fun alarmPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, AutoClaimAlarmReceiver::class.java).apply {
                action = ALARM_ACTION
            }
            return PendingIntent.getBroadcast(
                context,
                2002,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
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
            scheduleNext5Am(applicationContext, forceReplace = true)
            return Result.success()
        }

        TwistApiClient.syncRemoteConfig()

        var totalDone = 0
        var totalCoins = 0
        var anyAccountSucceeded = false

        for (acc in accounts) {
            val startProf = TwistApiClient.withValidSession(acc, sm) { TwistApiClient.getProfileAndBalance(it, lang) }
            val startCoins = startProf.data?.second ?: acc.coins
            val workingAcc = startProf.data?.first ?: acc

            val achRes = TwistApiClient.withValidSession(workingAcc, sm) { TwistApiClient.getAchievements(it, lang) }
            val ach = achRes.data ?: continue
            anyAccountSucceeded = true

            val pending = (ach.dailyMusic + ach.dailyMore + ach.monthly).filter { !it.rewarded && !it.locked }
            var claimedForAcc = 0

            for (q in pending) {
                val isListenQuest = q.title.contains("Listen", ignoreCase = true) ||
                    q.title.contains("استمع") ||
                    q.id.contains("LISTEN", ignoreCase = true) ||
                    q.id.contains("FAN_STREAMING", ignoreCase = true)
                val r = TwistApiClient.withValidSession(workingAcc, sm) {
                    if (isListenQuest) {
                        TwistApiClient.completeListenQuest(q, it, lang)
                    } else {
                        TwistApiClient.completeSingleTask(q.id, it, lang)
                    }
                }
                if (r.data == TaskRunStatus.COMPLETED) {
                    claimedForAcc++
                }
                delay(1000)
            }

            val endProf = TwistApiClient.withValidSession(workingAcc, sm) { TwistApiClient.getProfileAndBalance(it, lang) }
            if (endProf.success && endProf.data != null) {
                sm.saveOrUpdateAccount(endProf.data.first, setActive = false)
                val delta = (endProf.data.second - startCoins).coerceAtLeast(0)
                totalCoins += delta
            }
            totalDone += claimedForAcc
        }

        if (!anyAccountSucceeded) {
            return Result.retry()
        }

        val today = ZonedDateTime.now(CAIRO_ZONE).toLocalDate().toString()
        sm.updateSettings { it.copy(lastAutoClaimDate = today) }

        val title = if (lang == "ar") "✅ اكتملت المهمات التلقائية (2:05 ص)" else "✅ 2:05 AM Auto-Claim Finished"
        val body = if (lang == "ar") {
            "تم تنفيذ $totalDone مهمة وكسب +$totalCoins كوينز"
        } else {
            "Completed $totalDone quests (+$totalCoins coins earned)"
        }
        NotificationHelper.showAlert(applicationContext, NotificationHelper.CHANNEL_AUTOCLAIM, 3001, title, body)

        scheduleNext5Am(applicationContext, forceReplace = true)
        return Result.success()
    }
}
