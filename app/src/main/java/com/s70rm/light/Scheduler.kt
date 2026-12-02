package com.s70rm.light

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Calendar

object Scheduler {
    const val ACTION_SLEEP_OFF = "com.s70rm.light.SLEEP_OFF"
    const val ACTION_WAKE_START = "com.s70rm.light.WAKE_START"
    const val ACTION_WAKE_STEP = "com.s70rm.light.WAKE_STEP"
    const val EXTRA_STEP = "step"

    /** 起床時に何段階で明るくするか（= 明るさの段数） */
    const val WAKE_STEPS = IrController.FULL_SWING

    private const val RC_SLEEP = 1
    private const val RC_WAKE_START = 2
    private const val RC_WAKE_STEP = 3

    private fun am(ctx: Context) = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun canExact(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am(ctx).canScheduleExactAlarms()

    private fun pi(ctx: Context, rc: Int, action: String, step: Int = 0): PendingIntent {
        val i = Intent(ctx, LightAlarmReceiver::class.java).setAction(action).putExtra(EXTRA_STEP, step)
        return PendingIntent.getBroadcast(
            ctx, rc, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun showIntent(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
    )

    private fun setExact(ctx: Context, at: Long, op: PendingIntent) {
        val am = am(ctx)
        if (canExact(ctx)) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, op)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, op)
        }
    }

    // ---------------- おやすみタイマー ----------------

    fun startSleepTimer(ctx: Context, minutes: Int) {
        val at = System.currentTimeMillis() + minutes * 60_000L
        Prefs(ctx).sleepAtMillis = at
        setExact(ctx, at, pi(ctx, RC_SLEEP, ACTION_SLEEP_OFF))
    }

    fun cancelSleepTimer(ctx: Context) {
        Prefs(ctx).sleepAtMillis = 0L
        am(ctx).cancel(pi(ctx, RC_SLEEP, ACTION_SLEEP_OFF))
    }

    // ---------------- 起床（光目覚まし） ----------------

    /** 次に起床させる時刻（ミリ秒）。曜日指定がすべてOFFなら null */
    fun nextWakeMillis(p: Prefs, now: Long = System.currentTimeMillis()): Long? {
        if (p.wakeDays == 0) return null
        val rampMs = p.wakeRampMinutes * 60_000L
        val c = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, p.wakeHour)
            set(Calendar.MINUTE, p.wakeMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        repeat(8) {
            val dow = c.get(Calendar.DAY_OF_WEEK) - 1 // 0=日
            if (p.wakeDays and (1 shl dow) != 0 && c.timeInMillis - rampMs > now) return c.timeInMillis
            c.add(Calendar.DAY_OF_MONTH, 1)
        }
        return null
    }

    fun rescheduleWake(ctx: Context) {
        val p = Prefs(ctx)
        val am = am(ctx)
        val start = pi(ctx, RC_WAKE_START, ACTION_WAKE_START)
        am.cancel(start)
        if (!p.wakeEnabled) {
            am.cancel(pi(ctx, RC_WAKE_STEP, ACTION_WAKE_STEP))
            return
        }
        val wakeAt = nextWakeMillis(p) ?: return
        val startAt = wakeAt - p.wakeRampMinutes * 60_000L
        if (canExact(ctx)) {
            // ステータスバーに目覚ましアイコンが出る＝Dozeでも確実に起きる
            am.setAlarmClock(AlarmManager.AlarmClockInfo(startAt, showIntent(ctx)), start)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, startAt, start)
        }
    }

    fun scheduleWakeStep(ctx: Context, step: Int) {
        val p = Prefs(ctx)
        val interval = p.wakeRampMinutes * 60_000L / WAKE_STEPS
        setExact(ctx, System.currentTimeMillis() + interval, pi(ctx, RC_WAKE_STEP, ACTION_WAKE_STEP, step))
    }
}
