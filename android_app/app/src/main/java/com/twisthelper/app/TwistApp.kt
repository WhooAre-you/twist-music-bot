package com.twisthelper.app

import android.app.Application
import com.twisthelper.app.util.NotificationHelper
import com.twisthelper.app.worker.DailyAutoClaimWorker

class TwistApp : Application() {
    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)
        DailyAutoClaimWorker.scheduleNext5Am(this)
        DailyAutoClaimWorker.catchUpIfMissedToday(this)
    }
}
