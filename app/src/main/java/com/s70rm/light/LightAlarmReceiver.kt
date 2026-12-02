package com.s70rm.light

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

class LightAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val ctx = context.applicationContext
        Thread {
            try {
                handle(ctx, intent)
            } catch (e: Exception) {
                Log.e("Light", "alarm failed", e)
            } finally {
                pending.finish()
            }
        }.start()
    }

    private fun handle(ctx: Context, intent: Intent) {
        val ir = IrController(ctx)
        val full = IrController.FULL_SWING
        when (intent.action) {
            Scheduler.ACTION_SLEEP_OFF -> {
                Prefs(ctx).sleepAtMillis = 0L
                ir.send(LightButton.OFF)
            }

            Scheduler.ACTION_WAKE_START -> {
                // 夜明けの再現: いちばん暗い暖色から始める
                ir.sendSequence(
                    LightButton.ON to 1,
                    LightButton.DIMMER to full,
                    LightButton.WARMER to full,
                )
                Scheduler.scheduleWakeStep(ctx, 1)
                // 次回分（翌日以降）を予約
                Scheduler.rescheduleWake(ctx)
            }

            Scheduler.ACTION_WAKE_STEP -> {
                val step = intent.getIntExtra(Scheduler.EXTRA_STEP, 1)
                if (step >= Scheduler.WAKE_STEPS) {
                    // 起床時刻: 全灯＋昼光色で覚醒を後押し
                    ir.sendSequence(*ir.fullBrightSteps(), LightButton.COOLER to full)
                } else {
                    ir.sendSequence(LightButton.BRIGHTER to 1, LightButton.COOLER to 1)
                    Scheduler.scheduleWakeStep(ctx, step + 1)
                }
            }
        }
    }
}
