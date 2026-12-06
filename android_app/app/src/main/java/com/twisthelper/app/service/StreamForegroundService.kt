package com.twisthelper.app.service

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.twisthelper.app.MainActivity
import com.twisthelper.app.data.api.TwistApiClient
import com.twisthelper.app.data.local.SessionManager
import com.twisthelper.app.data.model.TaskRunStatus
import com.twisthelper.app.util.NotificationHelper
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class StreamServiceState(
    val isRunning: Boolean = false,
    val current: Int = 0,
    val target: Int = 250,
    val addedSession: Int = 0,
    val intervalSec: Int = 45,
    val statusText: String = ""
)

class StreamForegroundService : Service() {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var streamJob: Job? = null

    companion object {
        const val ACTION_START = "com.twisthelper.app.STREAM_START"
        const val ACTION_STOP = "com.twisthelper.app.STREAM_STOP"
        const val EXTRA_TARGET = "target"
        const val EXTRA_INTERVAL = "interval"
        private const val NOTIF_ID = 1001

        private val _state = MutableStateFlow(StreamServiceState())
        val state = _state.asStateFlow()

        fun start(context: Context, target: Int = 250, intervalSec: Int = 45) {
            val intent = Intent(context, StreamForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TARGET, target)
                putExtra(EXTRA_INTERVAL, intervalSec)
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, StreamForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopStreaming()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val target = intent.getIntExtra(EXTRA_TARGET, 250)
                val interval = intent.getIntExtra(EXTRA_INTERVAL, 45).coerceIn(30, 60)
                startStreaming(target, interval)
            }
        }
        return START_STICKY
    }

    private fun buildNotification(text: String): android.app.Notification {
        NotificationHelper.ensureChannels(this)
        val openIntent = Intent(this, MainActivity::class.java)
        val openPi = PendingIntent.getActivity(
            this, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, StreamForegroundService::class.java).apply { action = ACTION_STOP }
        val stopPi = PendingIntent.getService(
            this, 1, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, NotificationHelper.CHANNEL_STREAM)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Twist Quests • Auto Streamer")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopPi)
            .build()
    }

    private fun startStreaming(target: Int, intervalSec: Int) {
        streamJob?.cancel()
        startForeground(NOTIF_ID, buildNotification("Starting stream session..."))

        streamJob = scope.launch {
            val sm = SessionManager(applicationContext)
            val lang = sm.getSettings().language
            val acc = sm.getActiveAccount()
            if (acc == null) {
                stopStreaming()
                return@launch
            }

            val achRes = TwistApiClient.withValidSession(acc, sm) { TwistApiClient.getAchievements(it, lang) }
            var current = achRes.data?.stream?.current ?: 0
            var added = 0
            val milestones = listOf(50, 100, 150, 200, 250)
            val milestoneRewards = mapOf(50 to 100, 100 to 200, 150 to 300, 200 to 400, 250 to 500)

            _state.value = StreamServiceState(
                isRunning = true,
                current = current,
                target = target,
                addedSession = 0,
                intervalSec = intervalSec,
                statusText = if (lang == "ar") "جاري الاستماع..." else "Streaming..."
            )

            while (isActive && current < target) {
                val active = sm.getActiveAccount() ?: break
                val res = TwistApiClient.withValidSession(active, sm) {
                    TwistApiClient.completeSingleTask("STREAM_SONG", it, lang)
                }
                if (res.data == TaskRunStatus.COMPLETED) {
                    current++
                    added++
                    _state.value = _state.value.copy(
                        current = current,
                        addedSession = added,
                        statusText = if (lang == "ar") "تم إرسال تراك ($current/$target)" else "Streamed ($current/$target)"
                    )
                    updateNotification("Track $current / $target (+$added) • ${intervalSec}s")

                    if (current in milestones) {
                        val bonus = milestoneRewards[current] ?: 100
                        val title = if (lang == "ar") "🎉 إنجاز استماع: $current أغنية!" else "🎉 Stream Milestone: $current tracks!"
                        val body = if (lang == "ar") "تم الوصول إلى $current تراك (+$bonus كوينز)" else "Reached $current tracks (+$bonus coins)"
                        NotificationHelper.showAlert(applicationContext, NotificationHelper.CHANNEL_MILESTONE, 2000 + current, title, body)
                    }
                } else {
                    _state.value = _state.value.copy(
                        statusText = res.error ?: "Retrying..."
                    )
                }

                if (current >= target) break
                delay(intervalSec * 1000L)
            }

            _state.value = _state.value.copy(
                isRunning = false,
                statusText = if (lang == "ar") "اكتملت الجلسة ($current/$target)" else "Session complete ($current/$target)"
            )
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        nm.notify(NOTIF_ID, buildNotification(text))
    }

    private fun stopStreaming() {
        streamJob?.cancel()
        _state.value = _state.value.copy(isRunning = false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        streamJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }
}
