package com.s70rm.light

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 再起動・アップデート・権限変更後にアラームを張り直す */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Scheduler.rescheduleWake(context)
        val p = Prefs(context)
        val remain = p.sleepAtMillis - System.currentTimeMillis()
        if (p.sleepAtMillis != 0L) {
            if (remain > 0) Scheduler.startSleepTimer(context, ((remain + 59_999) / 60_000).toInt())
            else p.sleepAtMillis = 0L
        }
    }
}
